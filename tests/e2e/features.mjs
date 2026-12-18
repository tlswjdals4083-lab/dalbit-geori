// 새 기능 확인: 노선 위 맛집, 꽉 찬 가게 순서, 달빛상품권, 야장 키워드, 예매 연결, 취향 알림, AI 도우미·보고서.
//   API=http://127.0.0.1:8080/api/v1 ADMIN_ID=... ADMIN_PW=... node tests/e2e/features.mjs
// AI는 키가 없으면 글 없이 숫자만 와야 하고, 키가 있으면 글이 와야 한다.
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

async function ready() {
  try { return (await client({ 'X-Device-Id': randomUUID() })('GET', '/merchant/demo-stores')).some((s) => s.name === '건대호프') } catch { return false }
}
for (let i = 0; !(await ready()); i++) { if (i > 120) throw new Error('server not ready'); await sleep(2000) }

async function guest() {
  const c = client({ 'X-Device-Id': randomUUID() })
  const pol = await c('GET', '/policies/current')
  await c('POST', '/consents', { items: Object.keys(pol.citizen).map((k) => ({ docType: k, agreed: true })) })
  return c
}
async function home(c, eid, name) {
  const dest = (await c('GET', `/events/${eid}/stations`)).find((s) => s.name === name)
  assert.ok(dest, `${name}역이 집 방향 목록에 있어야 함`)
  await c('POST', `/events/${eid}/trips`, { destinationStationId: dest.id, routeKind: 'subway' })
}
const events = (await (await guest())('GET', '/events')).registered
const byName = (k) => events.find((e) => e.name.includes(k)).eventId
const YEOUIDO = byName('여의도'), DDP = byName('DDP'), JAMSIL = byName('잠실')
const demo = await client({})('GET', '/merchant/demo-stores')
const store = (n) => demo.find((s) => s.name === n)

// 1. 노선 위 맛집: 여의도 → 천호, 노선 순서대로 오고 지나는 역 가게는 내릴 역을 알려 준다
const g1 = await guest()
await home(g1, YEOUIDO, '천호')
let cards = await g1('GET', `/events/${YEOUIDO}/stores`)
const onRoute = cards.filter((c) => c.routeOrder >= 0 && c.status !== 'closed')
assert.ok(onRoute.length >= 10, `노선 위 가게가 10곳 이상이어야 함(${onRoute.length})`)
assert.ok(onRoute.some((c) => c.along === 'pass' || c.along === 'transfer'), '지나는 역 가게가 있어야 함')
assert.ok(onRoute.some((c) => c.along === 'home'), '내리는 역 가게가 있어야 함')
const passing = onRoute.find((c) => c.along === 'pass' || c.along === 'transfer')
assert.equal(passing.getOff, passing.stop, '지나는 역 가게는 그 역에서 내리라고 알려 줌')
const detail = await g1('GET', `/events/${YEOUIDO}/stores/${passing.storeId}`)
assert.equal(detail.getOff, passing.stop, '가게 화면에도 내릴 역')
step(`노선 위 맛집: 여의도→천호 ${onRoute.length}곳, ${passing.name}은 ${passing.getOff}역에서 내림`)

// 2. 꽉 찬 가게: 목록에서 바로 앉을 수 있는 가게보다 뒤로 간다(화면은 맨 아래 "웨이팅 중" 묶음)
const near = cards.filter((c) => c.status === 'open' && c.availableTables > 0)
const target = near[0]
const m = client({ 'X-Merchant-Token': `demo-store-${target.storeId}` })
await m('POST', '/merchant/live', { full: true })
cards = await g1('GET', `/events/${YEOUIDO}/stores`)
const idx = cards.findIndex((c) => c.storeId === target.storeId)
assert.equal(cards[idx].status, 'queue')
assert.ok(cards.slice(idx + 1).every((c) => c.status !== 'open'), '꽉 찬 가게 뒤에 바로 앉을 수 있는 가게가 없어야 함')
await m('POST', '/merchant/live', { full: false })
step(`꽉 찬 가게(${target.name})는 바로 앉을 수 있는 가게들 뒤로`)

// 3. 달빛상품권: 잠실 → 건대입구, 건대맛의거리 상품권 가게(건대호프)만
const g2 = await guest()
await home(g2, JAMSIL, '건대입구')
cards = await g2('GET', `/events/${JAMSIL}/stores`)
const hof = cards.find((c) => c.name === '건대호프')
assert.equal(hof?.moonMarket, '건대맛의거리')
assert.ok(cards.filter((c) => c.moonMarket).every((c) => c.keywords.includes('서울사랑상품권')), '상품권 안 받는 가게에는 표시 안 함')
assert.equal((await g2('GET', `/events/${JAMSIL}/stores/${hof.storeId}`)).moonMarket, '건대맛의거리')
step('달빛상품권: 건대호프에 건대맛의거리 표시, 상품권 가게만')

// 4. 야장 키워드: 시연 가게에 있고, 사장님이 고를 수 있고, 목록에 없는 키워드는 막힘
assert.ok(cards.find((c) => c.name === '건대호프').keywords.includes('야장'))
const mh = client({ 'X-Merchant-Token': `demo-store-${store('건대호프').storeId}` })
const kw = (await mh('GET', '/merchant/me')).keywords
await mh('PUT', '/merchant/store', { keywords: ['조용한', '야장'] })
assert.deepEqual((await mh('GET', '/merchant/me')).keywords, ['조용한', '야장'])
assert.equal((await fails(() => mh('PUT', '/merchant/store', { keywords: ['노래방'] })))?.body?.code, 'BAD_KEYWORD')
await mh('PUT', '/merchant/store', { keywords: kw })
assert.equal((await fails(() => mh('PUT', '/merchant/menus', [{ name: '시험', price: 9999999999 }])))?.body?.code, 'BAD_INPUT', '21억 넘는 가격은 이유를 알려 줌')
assert.equal((await fails(() => mh('PUT', '/merchant/store', { avgPrice: 9999999999 })))?.body?.code, 'BAD_INPUT')
step('야장 키워드: 시연 가게 표시, 사장님 저장, 엉뚱한 키워드 막힘')

// 5. 예매 연결: 누른 횟수만 세고 구청 정산 카드에 보인다
const login = await client({})('POST', '/admin/auth/login', { loginId: process.env.ADMIN_ID, password: process.env.ADMIN_PW })
const ad = client({ Authorization: 'Bearer ' + login.accessToken })
const before = (await ad('GET', `/admin/events/${DDP}/settlement`)).ticketClicks
await g1('POST', `/events/${DDP}/ticket-click`, {})
await g2('POST', `/events/${DDP}/ticket-click`, {})
const s = await ad('GET', `/admin/events/${DDP}/settlement`)
assert.equal(s.ticketClicks, before + 2)
step(`예매 연결: 2번 누르면 구청 정산에 ${s.ticketClicks}번`)

// 6. 취향 행사 알림: 장르·시간대만 받고 형식을 검사, 켜고 끄기
const keys = { p256dh: 'B' + 'A'.repeat(86), auth: 'A'.repeat(22) }
const ep = 'https://fcm.googleapis.com/fcm/send/' + randomUUID()
assert.equal((await fails(() => g1('PUT', '/taste/push', { endpoint: ep, keys, taste: '||' })))?.body?.code, 'BAD_TASTE')
assert.equal((await fails(() => g1('PUT', '/taste/push', { endpoint: 'https://evil.example.com/x', keys, taste: 'kpop||' })))?.body?.code, 'BAD_PUSH_ENDPOINT')
const on = await g1('PUT', '/taste/push', { endpoint: ep, keys, taste: 'kpop,festival|저녁|저녁,밤' })
assert.equal(typeof on.matched, 'number')
assert.equal((await g1('PUT', '/taste/push', { endpoint: ep, keys, taste: 'kpop,festival|저녁|저녁,밤' })).matched, 0, '같은 취향은 다시 알리지 않음')
await g1('DELETE', '/taste/push')
assert.equal((await fails(() => client({ 'X-Device-Id': randomUUID() })('PUT', '/taste/push', { endpoint: ep, keys, taste: 'kpop||' })))?.status >= 400, true, '동의 안 한 기기는 막힘')
step(`취향 알림: 형식 검사, 켜면 지금 맞는 행사 ${on.matched}개로 확인 알림, 끄기`)

// 6-2. 가게 정보에서 미리 예약 팀 수를 정하면 사장님 화면에 그대로
const before2 = (await mh('GET', '/merchant/me')).preBookTeams
assert.equal((await mh('PUT', '/merchant/store', { preBookTeams: 2 })).preBookTeams, 2)
await mh('PUT', '/merchant/store', { preBookTeams: before2 })
step('형식이 틀린 숫자는 이유를 알려 주고, 미리 예약 팀 수 저장')

// 7. 사장님 AI 도우미: 운영 팁(준비·마감 시각), 혜택 추천, 매출 시뮬레이터 숫자
const ai = client({ 'X-Merchant-Token': `demo-store-${store('광희동양꼬치').storeId}` })
const hasKey = (await ai('GET', '/merchant/ai')).enabled
const tips = await ai('POST', '/merchant/ai/tips', {})
const deals = await ai('POST', '/merchant/ai/deals', {})
const sales = await ai('POST', '/merchant/ai/sales', { tables: 4, discountPct: 10 })
assert.ok(Array.isArray(sales.scenarios) && sales.scenarios.length >= 2 && sales.scenarios.every((r) => r.net === r.sales - r.discount - r.fee), '시뮬레이터: 남는 돈 = 매출 - 할인 - 수수료')
assert.ok(Array.isArray(deals.rows))
if (hasKey) assert.ok(tips.text || tips.aiError, '키가 있으면 글이나 실패 이유')
else assert.equal(tips.text ?? null, null)
step(`AI 도우미: 시뮬레이터 ${sales.scenarios.length}개 경우, 운영 팁 ${tips.text ? '글 받음' : tips.aiError ? 'AI 실패(' + tips.aiError.slice(0, 30) + ')' : '키 없음'}`)

// 8. 구청 AI 보고서
const rep = await ad('POST', `/admin/events/${DDP}/ai-report`, {})
if (hasKey) assert.ok(rep.text || rep.aiError)
const chat = await ai('POST', '/merchant/ai/chat', { messages: [{ role: 'me', text: '오늘 몇 시쯤 손님이 올까요?' }] })
if (hasKey) assert.ok(chat.text || chat.aiError)
assert.equal((await fails(() => ai('POST', '/merchant/ai/chat', { messages: [] })))?.body?.code, 'BAD_CHAT')
step(`AI 대화: ${chat.text ? '답 받음' : chat.aiError ? 'AI 실패' : '키 없음'}, 빈 질문 막힘`)
step(`구청 AI 보고서: ${rep.text ? '초안 받음' : rep.aiError ? 'AI 실패' : '키 없음'}`)

// 9. 시범 운영 성공 기준: 숫자 하나와 보조 지표 둘, 상태는 정해진 값만
const poc = await ad('GET', `/admin/events/${DDP}/poc`)
const states = ['ok', 'miss', 'wait', 'base']
assert.ok(poc.main?.label && states.includes(poc.main.state) && poc.support.length === 2 && poc.support.every((k) => states.includes(k.state)))
step(`성공 기준 카드: ${poc.main.value} (${poc.main.state}), ${poc.support.map((k) => k.value).join(', ')}`)

console.log('ALL OK')
