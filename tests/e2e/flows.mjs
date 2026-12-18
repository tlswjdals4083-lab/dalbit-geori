// 핵심 흐름 확인(배포 전·CI). 메모리 DB + 시연 링크를 켠 백엔드에 대고 돈다.
//   API=http://127.0.0.1:8080/api/v1 ADMIN_ID=... ADMIN_PW=... node tests/e2e/flows.mjs
// 확인하는 것: 다른 가게 자리를 맡으면 이전 자리 취소, 꽉 찬 가게도 목록에 남고 줄 서기, 기기당 요청 제한,
// 실시간 행사 시간 설정과 종료, 분산 혜택 효과 비교·정산·운영 상태 API.
import { randomUUID } from 'node:crypto'
import assert from 'node:assert/strict'

const API = process.env.API ?? 'http://127.0.0.1:8080/api/v1'
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
function client(headers) {
  return async (m, p, b) => {
    const r = await fetch(API + p, { method: m, headers: { 'Content-Type': 'application/json', ...headers }, body: b && JSON.stringify(b) })
    const t = await r.text()
    const body = t ? JSON.parse(t) : null
    if (r.status >= 300) { const e = new Error(`${m} ${p} ${r.status} ${t}`); e.status = r.status; e.body = body; throw e }
    return body
  }
}
const fails = async (fn) => { try { await fn(); return null } catch (e) { return e } }
const step = (name) => console.log('✓', name)

// 서버가 켜진 뒤에도 시연 행사·가게는 조금 늦게 만들어진다. 예정 행사와 종로포차까지 생기면 시작한다
async function ready() {
  const boot = client({ 'X-Device-Id': randomUUID() })
  try {
    return (await boot('GET', '/events')).registered.some((e) => e.phase === 'upcoming')
      && (await boot('GET', '/merchant/demo-stores')).some((s) => s.name === '종로포차')
  } catch { return false }
}
for (let i = 0; !(await ready()); i++) { if (i > 120) throw new Error('server not ready'); await sleep(2000) }

async function guest() {
  const c = client({ 'X-Device-Id': randomUUID() })
  const pol = await c('GET', '/policies/current')
  await c('POST', '/consents', { items: Object.keys(pol.citizen).map((k) => ({ docType: k, agreed: true })) })
  return c
}
async function trip(c, eid) {
  const sts = await c('GET', `/events/${eid}/stations`)
  const dest = sts.find((s) => s.name === '신길') ?? sts.find((s) => s.lastTrain)
  await c('POST', `/events/${eid}/trips`, { destinationStationId: dest.id, routeKind: 'subway' })
}

const g1 = await guest(), g2 = await guest(), g3 = await guest()
const ev = await g1('GET', '/events/current')
const eid = ev.eventId
for (const g of [g1, g2, g3]) await trip(g, eid)
let cards = await g1('GET', `/events/${eid}/stores`)
const free = cards.filter((c) => c.status === 'open' && c.availableTables > 0 && c.storeId)
assert.ok(free.length >= 2, '빈자리 있는 가게가 2곳 이상 필요')
const [A, B] = free

// 1. 자리 바꿔 맡기
await g1('POST', `/events/${eid}/holds`, { storeId: A.storeId, partySize: 2 })
assert.equal((await fails(() => g1('POST', `/events/${eid}/holds`, { storeId: B.storeId, partySize: 2 })))?.body?.code, 'HOLD_ELSEWHERE')
await g1('POST', `/events/${eid}/holds`, { storeId: B.storeId, partySize: 2, replace: true })
assert.equal((await g1('GET', `/events/${eid}/holds/me`)).storeId, B.storeId)
const crowd = await g1('GET', '/places/crowd') // 인증키가 없는 CI에서는 빈 목록
assert.ok(Array.isArray(crowd) && crowd.every((c) => c.rank >= 1 && c.lat > 37))
assert.match((await g1('GET', '/events')).registered.find((e) => e.phase === 'upcoming').ticketUrl, /^https:/)
// 미리 예약 받는 시연 가게(종로포차)의 사장님 화면에 손님 예약이 보인다
const pocha = (await g1('GET', '/merchant/demo-stores')).find((s) => s.name === '종로포차')
assert.ok(pocha?.preBookTeams > 0)
const up = (await g1('GET', '/events')).registered.find((e) => e.phase === 'upcoming').eventId
await g1('PUT', `/events/${up}/prebook/${pocha.storeId}`, { bookAt: '22:00', partySize: 2 })
assert.equal((await client({ 'X-Merchant-Token': `demo-store-${pocha.storeId}` })('GET', '/merchant/prebook')).length, 1)
await g1('DELETE', `/events/${up}/prebook/${pocha.storeId}`)
// 사장님이 미리 예약 받을 시간대를 정하면 손님은 그 안에서만 고른다
const pm0 = client({ 'X-Merchant-Token': `demo-store-${pocha.storeId}` })
assert.equal((await fails(() => pm0('PUT', '/merchant/store', { preBookFrom: '23:00', preBookUntil: '22:30' })))?.body?.code, 'BAD_PREBOOK_TIME')
assert.equal((await pm0('PUT', '/merchant/store', { preBookFrom: '22:30', preBookUntil: '' })).preBookFrom, '22:30')
const pochaCard = (await g1('GET', `/events/${up}/stores`)).find((c) => c.storeId === pocha.storeId)
assert.ok(pochaCard.bookSlots.length && pochaCard.bookSlots.every((x) => x >= '22:30'), pochaCard.bookSlots.join(','))
assert.equal((await fails(() => g1('PUT', `/events/${up}/prebook/${pocha.storeId}`, { bookAt: '22:00', partySize: 2 })))?.body?.code, 'BAD_BOOK_TIME')
await pm0('PUT', '/merchant/store', { preBookFrom: '', preBookUntil: '' })
step('사장님이 정한 미리 예약 시간대 밖은 손님이 고를 수 없음')
// 행사 없는 날도 가게 화면에서 날짜를 골라 예약하고, 사장님 예약 관리에 보인다
{
  const cal = await g1('GET', `/stores/${pocha.storeId}/daybook`)
  assert.ok(cal.open && cal.days.length === 14)
  const free = cal.days.find((d, i) => i > 0 && d.left > 0 && d.slots.length)
  assert.ok(free, '예약할 날이 있어야 함')
  const made = await g1('PUT', `/stores/${pocha.storeId}/daybook`, { date: free.date, bookAt: free.slots[0], partySize: 3 })
  assert.equal((await g1('GET', `/stores/${pocha.storeId}/daybook`)).days.find((d) => d.date === free.date).left, free.left - 1)
  assert.equal((await g1('GET', '/daybook/me')).length, 1)
  assert.equal((await fails(() => g1('PUT', `/stores/${pocha.storeId}/daybook`, { date: free.date, bookAt: '03:00', partySize: 2 })))?.body?.code, 'BAD_BOOK_TIME')
  const mine = (await pm0('GET', '/merchant/daybook')).filter((b) => b.bookingId === made.bookingId)
  assert.equal(mine.length, 1)
  assert.equal(mine[0].partySize, 3)
  await pm0('DELETE', `/merchant/daybook/${made.bookingId}`)
  assert.ok((await g1('GET', '/daybook/me'))[0].cancelled)
  // 다가오는 행사의 가게 상세도 열린다(응답 전이라도)
  assert.ok((await g1('GET', `/events/${up}/stores/${pocha.storeId}`)).upcoming)
}
step('행사 없는 날 날짜 예약, 사장님 취소, 다가오는 행사 가게 상세')
step('종로포차 예약이 사장님 예약 관리에 보임')
step('행사 고르기 전 주변 인파, 예정 행사 예매 페이지')
step('다른 가게 자리를 맡으면 확인 뒤 이전 자리 취소')

// 2. 꽉 참: 목록에 남고 자리 맡기는 막히고 줄 서기는 된다
const m = client({ 'X-Merchant-Token': `demo-store-${A.storeId}` })
await m('POST', '/merchant/live', { full: true })
cards = await g2('GET', `/events/${eid}/stores`)
const a = cards.find((c) => c.storeId === A.storeId)
assert.equal(a?.status, 'queue')
assert.equal((await fails(() => g2('POST', `/events/${eid}/holds`, { storeId: A.storeId, partySize: 2 })))?.body?.code, 'NO_TABLE')
await g2('POST', `/events/${eid}/queue`, { storeId: A.storeId, partySize: 2 })
const live = await m('GET', '/merchant/live')
assert.equal(live.queue.length, 1)
assert.ok(live.settlement && typeof live.settlement.visits === 'number', '사장님 화면에 정산 요약')
await m('POST', '/merchant/live', { full: false })
step('꽉 찬 가게도 목록에 남아 줄을 받고, 사장님 화면에 정산 요약')

// QR이 잇달아 두 번 들어와도(카메라가 두 장을 읽음) 빈 테이블은 하나만 줄고, 다른 가게 QR은 막힌다
const mine = await g1('GET', `/events/${eid}/holds/me`)
assert.equal((await fails(() => g1('POST', `/holds/${mine.holdId}/visit`, { qrCode: 'S0-wrong-code' })))?.body?.code, 'QR_MISMATCH')
const freeOf = async () => (await client({ 'X-Merchant-Token': `demo-store-${B.storeId}` })('GET', '/merchant/live')).freeTables
const freeBefore = await freeOf()
const twice = await Promise.all([1, 2, 3].map(() => g1('POST', `/holds/${mine.holdId}/visit`, { qrCode: mine.qrCodeForDemo })))
assert.ok(twice.every((h) => h.status === 'visited'))
assert.equal(await freeOf(), freeBefore - 1)
step('가게 QR: 다른 가게 QR은 막고, 여러 번 찍어도 방문은 한 번')

// 손님이 나가면 사장님이 "나갔어요"를 눌러 빈 테이블을 돌려받는다(두 번 눌러도 하나만)
const mB = client({ 'X-Merchant-Token': `demo-store-${B.storeId}` })
const leftGuest = (await mB('GET', '/merchant/live')).guests.find((g) => g.id === 'h' + mine.holdId)
assert.equal(leftGuest?.coming, false)
await Promise.all([1, 2].map(() => mB('POST', `/merchant/guests/${leftGuest.id}/left`, {})))
const afterLeft = await mB('GET', '/merchant/live')
assert.equal(afterLeft.freeTables, freeBefore)
assert.ok(!afterLeft.guests.some((g) => g.id === leftGuest.id))
assert.equal((await fails(() => client({ 'X-Merchant-Token': `demo-store-${A.storeId}` })('POST', `/merchant/guests/${leftGuest.id}/left`, {})))?.status, 404)
step('손님이 나가면 나갔어요로 빈 테이블이 다시 늘고, 다른 가게는 못 누름')

// 3. 기기당 자리 맡기 요청 제한(1분에 6번)
let limited = null
for (let i = 0; i < 8 && !limited; i++) {
  const e = await fails(() => g3('POST', `/events/${eid}/holds`, { storeId: 999999, partySize: 2 }))
  if (e?.status === 429) limited = e
}
assert.equal(limited?.body?.code, 'RATE_LIMITED')
step('기기 하나가 자리 맡기를 1분에 7번 넘게 보내면 막힘')

// 4. 행정: 실시간 행사 시간 설정, 종료, 효과 비교·정산·운영 상태
if (process.env.ADMIN_ID && process.env.ADMIN_PW) {
  const login = await client({})('POST', '/admin/auth/login', { loginId: process.env.ADMIN_ID, password: process.env.ADMIN_PW })
  const ad = client({ Authorization: 'Bearer ' + login.accessToken })
  const pad = (n) => String(n).padStart(2, '0')
  // 서버는 서울 시각으로 본다
  const seoul = (d) => { const s = new Date(d.getTime() + 9 * 3600e3); return `${s.getUTCFullYear()}-${pad(s.getUTCMonth() + 1)}-${pad(s.getUTCDate())}T${pad(s.getUTCHours())}:${pad(s.getUTCMinutes())}` }
  const now = new Date()
  let st = await ad('PUT', `/admin/events/${eid}/schedule`, { mode: 'live', startAt: seoul(new Date(now - 10 * 60e3)), endAt: seoul(new Date(+now + 50 * 60e3)) })
  assert.equal(st.mode, 'live')
  assert.equal(st.started, true)
  assert.equal(st.ended, false)
  st = await ad('PUT', `/admin/events/${eid}/perk-test`, { on: true })
  assert.equal(st.perkTest, true)
  const x = await ad('GET', `/admin/events/${eid}/experiment`)
  assert.equal(x.groups.length, 2)
  st = await ad('POST', `/admin/events/${eid}/end`)
  assert.equal(st.ended, true)
  const bill = await ad('GET', `/admin/events/${eid}/settlement`)
  assert.ok(Array.isArray(bill.lines))
  const ops = await ad('GET', '/admin/ops')
  assert.ok(ops.requests > 0)
  const chk = await ad('GET', `/admin/events/${eid}/end-check`)
  assert.equal(chk.endSource, 'manual')
  // 시연으로 되돌리기(기록이 비워진다)
  st = await ad('PUT', `/admin/events/${eid}/schedule`, { mode: 'simulation', startAt: '2026-09-05T19:00', endAt: '2026-09-05T21:30' })
  assert.equal(st.mode, 'simulation')
  step('실시간 행사 시간 설정·종료, 효과 비교·정산·운영 상태·종료 감지 API')

  // 5. 행사 전 미리 예약: 앱에서 바로 확정, 한 행사에 한 곳, 팀 수 한도, 사장님 취소
  // 예정 행사는 서버가 켜진 뒤 역 정보를 읽고 나서 만들어진다
  let up = null
  for (let i = 0; i < 60 && !up; i++) {
    up = (await g1('GET', '/events')).registered.find((e) => e.phase === 'upcoming')
    if (!up) await sleep(1000)
  }
  assert.ok(up, '예정 행사 필요')
  const pre = (await g1('GET', `/events/${up.eventId}/stores`)).filter((c) => c.preBook && c.bookSlots.length)
  assert.ok(pre.length >= 2, '미리 예약 받는 가게가 2곳 이상 필요')
  const [P, Q] = pre
  const owner = async (id) => {
    const c = client({ 'X-Merchant-Token': (await ad('POST', `/admin/stores/${id}/merchant-link`, { reason: '자동 검사' })).token })
    await c('POST', '/merchant/consents', { items: ['merchant_terms', 'merchant_info'].map((docType) => ({ docType, agreed: true })) })
    return c
  }
  const pm = await owner(P.storeId), qm = await owner(Q.storeId)
  await pm('PUT', '/merchant/store', { preBookTeams: 1 })
  const url = `/events/${up.eventId}/prebook/`
  const hm = (t) => { const [h, mm] = t.split(':'); return `${String(h % 24).padStart(2, '0')}:${mm}` }
  const want = { bookAt: hm(P.bookAt), partySize: 2 }
  assert.equal((await fails(() => g1('PUT', url + P.storeId, { bookAt: '18:00', partySize: 2 })))?.body?.code, 'BAD_BOOK_TIME')
  // 마지막 한 자리를 동시에 예약해도 한 팀만
  const race = await Promise.all([g1, g2].map((g) => fails(() => g('PUT', url + P.storeId, want))))
  assert.equal(race.filter((e) => e === null).length, 1)
  assert.equal(race.find((e) => e)?.body?.code, 'PREBOOK_FULL')
  const [won, lost] = race[0] === null ? [g1, g2] : [g2, g1]
  assert.equal((await fails(() => won('PUT', url + Q.storeId, { bookAt: hm(Q.bookAt), partySize: 2 })))?.body?.code, 'BOOKING_ELSEWHERE')
  await won('PUT', url + P.storeId, { ...want, partySize: 4 })
  await won('DELETE', url + P.storeId)
  await lost('PUT', url + P.storeId, want)
  const booked = await pm('GET', '/merchant/prebook')
  assert.equal(booked.length, 1)
  assert.equal((await fails(() => qm('DELETE', `/merchant/prebook/${booked[0].bookingId}`)))?.status, 404)
  await pm('DELETE', `/merchant/prebook/${booked[0].bookingId}`)
  assert.equal((await lost('GET', url + 'me'))[0].cancelled, true)
  await pm('PUT', '/merchant/store', { preBookTeams: 3 })
  step('행사 전 미리 예약: 바로 확정, 한도·동시 예약, 바꾸기·취소, 사장님 취소')

  // 6. 시연판은 로그인 없이 모든 행정 기능을 쓴다(심사에서 가게 등록→승인을 해 보게). 잘못된 토큰은 여전히 막는다
  const look = client({})
  assert.ok((await look('GET', `/admin/events/${eid}/summary`)).kpis.length > 0)
  await look('GET', `/admin/events/${up.eventId}/prebook`)
  const shops = await look('GET', '/admin/stores')
  assert.ok(shops.length > 0)
  assert.ok('bizRegNo' in shops[0], '승인하려면 사업자 정보가 보여야 함')
  await look('GET', '/admin/action-logs')
  await look('GET', '/admin/ops')
  await look('PATCH', `/admin/stores/${P.storeId}`, { benefitHidden: false, reason: '시연 확인' })
  assert.ok((await look('GET', '/admin/action-logs')).some((l) => l.adminName === '시연(로그인 없음)'), '작업 기록에 시연으로 남아야 함')
  const bill2 = await look('GET', `/admin/events/${eid}/settlement`)
  assert.equal(bill2.districtPerTeam, 2000)
  assert.equal(bill2.total.districtFee ?? 0, (bill2.total.visits ?? 0) * 2000)
  assert.equal((await fails(() => client({ Authorization: 'Bearer x' })('GET', '/admin/stores')))?.status, 401)
  // 구청이 리뷰를 이유와 함께 지운다
  const revStore = shops.find((s) => s.verifyStatus === 'verified')
  const revs = await look('GET', `/admin/stores/${revStore.storeId}/reviews`)
  if (revs.length) {
    assert.equal((await fails(() => look('DELETE', `/admin/reviews/${revs[0].reviewId}`)))?.body?.code, 'REASON_REQUIRED')
    await look('DELETE', `/admin/reviews/${revs[0].reviewId}?reason=${encodeURIComponent('시험 글')}`)
    assert.equal((await look('GET', `/admin/stores/${revStore.storeId}/reviews`)).length, revs.length - 1)
    assert.ok((await look('GET', '/admin/action-logs')).some((l) => l.action === 'review_deleted'))
  }
  step('로그인 없이 모든 행정 기능, 작업 기록은 시연으로, 자치구 성과 계약 1팀 2,000원')
} else {
  console.log('- 행정 확인은 ADMIN_ID, ADMIN_PW가 없어 건너뜀')
}
console.log('ALL OK')
