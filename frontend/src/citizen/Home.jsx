import { useEffect, useState } from 'react'
import { storeFits, tasteStore } from './taste.js'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import { citizen, role, usePoll } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconAlert, IconBack, IconSun, IconTicket, IconTrain } from '../icons.jsx'
import { StoreRow, clock } from './parts.jsx'
import { KEYWORDS } from '../merchant/StoreInfo.jsx'
import { AreaMap, LeaveCard, groupByStop, hopLabel, useHomeLine } from './Area.jsx'
import { useMyLocation } from './location.js'
import { useInstall } from '../install.js'
import PushOptIn from './PushOptIn.jsx'

// 첫 화면: 참가 중인 행사 → 행사장 주변(0~2정거장) 인파와 식당 → 집 가는 길 식당.
// 행사장 바로 앞이 붐비면 1~2정거장 떨어진 가게로 나눠 가도록 역마다 인파를 함께 보여 준다.
function left(now, last) {
  if (!now || !last) return null
  const [nh, nm] = now.split(':').map(Number)
  const [lh, lm] = last.split(':').map(Number)
  const m = lh * 60 + lm - (nh * 60 + nm)
  if (m <= 0) return null
  return m >= 60 ? `${Math.floor(m / 60)}시간 ${m % 60}분` : `${m}분`
}

export default function Home() {
  const { joined } = useEvent()
  if (!joined) return <Navigate to="/events" replace />
  return joined.type === 'seoul' ? <SeoulHome joined={joined} /> : <EventHome />
}

/** 행사장 주변 식당: 행사장 앞 → 1정거장 → 2정거장, 역마다 지금 인파 */
function NearList({ list, area, pre }) {
  const groups = groupByStop([...list].sort((a, b) => a.hop - b.hop))
  const spot = (name) => area?.spots?.find((s) => s.name === name)
  return groups.map((g) => (
    <div key={g.stop}>
      <p className="listsub">
        {g.stop}역, {hopLabel(g.hop)}{spot(g.stop)?.level ? <span>, 지금 <b>{spot(g.stop).level}</b></span> : null}
        {spot(g.stop)?.waitMin > 0 ? <span>, 역 대기 약 {spot(g.stop).waitMin}분</span> : null}
      </p>
      {g.items.map((s) => <StoreRow key={s.storeId} s={s} pre={pre} />)}
    </div>
  ))
}

const ALONG = { venue: '행사장 앞', walk: '걸어서 가는 역', pass: '지나는 역', transfer: '갈아타는 역', home: '내리는 역' }

/** 노선 위 역 하나: 역 이름, 노선에서의 자리, 행사장 근처 역이면 지금 인파 */
function RouteStop({ g, area, children }) {
  const spot = g.hop >= 0 ? area?.spots?.find((s) => s.name === g.stop) : null
  return (
    <div>
      <p className="listsub">
        {g.stop}역 근처, {ALONG[g.along] ?? '지나는 역'}{spot?.level ? <span>, 지금 <b>{spot.level}</b></span> : null}
      </p>
      {children}
    </div>
  )
}

function EventHome() {
  const { ev, joined } = useEvent()
  const [trip, setTrip] = useState(undefined)
  const [showClosed, setShowClosed] = useState(false)
  const [pick, setPick] = useState(null) // null(전체) | 'deal'(오늘만 혜택) | 취향 키워드
  const nav = useNavigate()
  const [canInstall, install] = useInstall()
  const [list] = usePoll(() => (ev && trip !== undefined ? citizen.get(`/events/${ev.eventId}/stores`) : Promise.resolve(null)), 8000, [ev?.eventId, trip?.tripId, trip === undefined])
  const [area] = usePoll(() => (ev ? citizen.get(`/events/${ev.eventId}/area`) : Promise.resolve(null)), 10000, [ev?.eventId])
  const loc = useMyLocation(null)
  const me = loc.pos
  // 행사 전: 자리 대신 앱에서 바로 미리 예약
  const upcoming = ev?.phase === 'upcoming'
  const [tick, setTick] = useState(0)
  const [bookings] = usePoll(() => (ev ? citizen.get(`/events/${ev.eventId}/prebook/me`) : Promise.resolve(null)), 30000, [ev?.eventId, tick])
  const pre = ev && { eventId: ev.eventId, bookings, reload: () => setTick((t) => t + 1) }

  useEffect(() => {
    if (ev) citizen.get(`/events/${ev.eventId}/trips/me`).then(setTrip, () => setTrip(null))
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps

  // 집 방향을 정하면 행사장 → 집 노선 위 역 근처 가게만, 노선 순서대로
  const onRoute = trip ? list?.filter((s) => s.routeOrder >= 0) : list
  const all = onRoute?.filter((s) => s.status !== 'closed') ?? []
  const dealCount = all.filter((s) => s.benefit).length
  // 취향 칩: 지금 손님 받는 가게에 있는 키워드만, 가게 수와 함께
  const tastes = KEYWORDS.map((k) => [k, all.filter((s) => s.keywords?.includes(k)).length]).filter(([, n]) => n > 0)
  const taste = tasteStore.get()
  const mineCount = all.filter((s) => storeFits(s, taste)).length
  const open = pick === 'deal' ? all.filter((s) => s.benefit) : pick === 'mine' ? all.filter((s) => storeFits(s, taste)) : pick ? all.filter((s) => s.keywords?.includes(pick)) : all
  const closed = onRoute?.filter((s) => s.status === 'closed') ?? []
  // 꽉 차서 웨이팅 중인 가게는 역 묶음에서 빼 맨 아래로(앉을 수 있는 가게부터 보여 손님을 나눈다)
  const seat = open.filter((s) => s.status !== 'queue')
  const near = seat.filter((s) => !s.nearHome)
  const waiting = open.filter((s) => s.status === 'queue' && (trip || !s.nearHome))
  // 노선 순서(행사장 앞 → 타는 역 → 지나는 역·갈아타는 역 → 내리는 역). 같은 역 안에서는 목록 순서(바로 입장 먼저) 유지
  const stops = groupByStop([...seat].sort((a, b) => a.routeOrder - b.routeOrder))
  const midway = stops.some((g) => g.along === 'pass' || g.along === 'transfer')
  const homeLine = useHomeLine(ev, trip)

  return (
    <Phone tabs>
      <header className="homebar">
        <button className="iconbtn barback" aria-label="뒤로" onClick={() => nav('/events')}><IconBack /></button>
        <span className="stack" style={{ '--gap': '2px', minWidth: 0, flex: 1 }}>
          <span className="sign" style={{ fontSize: 22, color: 'var(--tarp)' }}>달빛거리</span>
          <Link to="/events" className="small" style={{ color: 'var(--ink)' }}>{ev?.name ?? joined.name} <u>바꾸기</u></Link>
        </span>
        <span className={'pill' + (ev?.ended ? ' hot' : '')}>{!ev ? '' : upcoming ? `${ev.serviceDate.slice(5).replace('-', '.')} ${clock(ev.scheduledStart)}~${clock(ev.scheduledEnd)}, 행사 전` : `지금 ${clock(ev.nowText)}, ${ev.ended ? '행사 끝남' : `${ev.scheduledEnd} 종료 예정`}`}</span>
      </header>

      {ev?.live && (
        <div style={{ padding: '0 20px 10px' }} className="stack">
          <div className="livestrip">
            <IconSun size={16} />
            <span>{ev.live.temp ? `${ev.live.temp}°C` : ''}{ev.live.rainMsg ? `, ${ev.live.rainMsg}` : ''}</span>
            {ev.live.congest && <span className="livecong">{ev.live.area} {ev.live.congest}</span>}
          </div>
          {ev.live.alerts?.length > 0 && (
            <div className="livealert" role="alert"><IconAlert size={16} /><span>{ev.live.alerts[0]}</span></div>
          )}
        </div>
      )}

      {ev && (
        <div style={{ padding: '0 20px 10px' }} className="stack">
          <AreaMap center={[ev.venueLat, ev.venueLng]} venueName={ev.venue} area={area} me={me} loc={loc}
            line={homeLine} stores={open} height={homeLine ? 280 : 210} />
          {!ev.ended && !upcoming && <LeaveCard area={area} />}
        </div>
      )}

      <div style={{ padding: '0 20px 8px' }}>
        <Link to="/pick" className="destcard">
          <span className="destcard-icon" style={{ background: trip?.destination.lineColor ?? 'var(--navy)' }}><IconTrain /></span>
          <span className="stack" style={{ '--gap': '2px', flex: 1 }}>
            <span className="small sub">집 방향</span>
            <b style={{ fontSize: trip ? 20 : 18 }}>{trip ? `${trip.destination.name}역` : '어디로 가세요?'}</b>
            {trip && !ev?.ended && <span className="small sub">{trip.routeKind === 'fastest' ? '가장 빠른 동선' : '추천 동선'}</span>}
            {trip && ev?.ended && left(ev.nowText, trip.lastTrain) && <span className="small tarp" style={{ fontWeight: 600 }}>막차까지 {left(ev.nowText, trip.lastTrain)}</span>}
          </span>
          {trip ? (
            <span className="stack" style={{ '--gap': '2px', alignItems: 'flex-end' }}>
              <span className="small sub">{trip.lastTrainEstimated ? '막차 (어림)' : '막차'}</span>
              <b className="tarp" style={{ fontSize: 20 }}>{clock(trip.lastTrain)}</b>
            </span>
          ) : (
            <span className="btn small" style={{ width: 'auto', height: 36 }}>정하기</span>
          )}
        </Link>
        {ev && !ev.ended && !upcoming && <div style={{ paddingTop: 8 }}><PushOptIn eventId={ev.eventId} /></div>}
        {upcoming && (
          <p className="note" style={{ marginTop: 8 }}>
            <b>행사 전이에요.</b> 끝나는 시각에 맞춰 행사장 주변이나 집 가는 길 식당을 미리 예약해 두세요.
            앱에서 시각과 인원을 고르면 바로 확정돼요. 행사 날 20분 넘게 늦으면 자리가 풀려요.
          </p>
        )}
        {upcoming && ev.ticketUrl && (
          <a className="btn ghost" style={{ marginTop: 8, gap: 6 }} href={ev.ticketUrl} target="_blank" rel="noopener noreferrer"><IconTicket size={18} />행사 예매·안내 페이지로 가기</a>
        )}
      </div>

      <main>
        <h2 className="listhead">{trip ? '집 가는 길 맛집' : '행사장 주변 식당'} {list && <span className="sub" style={{ fontWeight: 400, fontSize: 15 }}>{trip ? open.length : near.length}</span>}</h2>
        {trip && list && <p className="note" style={{ margin: '0 20px 8px' }}>행사장에서 {trip.destination.name}역까지 가는 길 순서예요. 가게를 누르면 어느 역에서 내리는지 보여요.</p>}
        {!list && <p className="pad sub">식당을 불러오는 중이에요</p>}
        {(dealCount > 0 || tastes.length > 0) && (
          <div className="chips" style={{ borderBottom: 0, paddingTop: 4 }} aria-label="취향으로 고르기">
            <button className={'chiptab' + (!pick ? ' on' : '')} aria-pressed={!pick} onClick={() => setPick(null)}>전체 {all.length}</button>
            {dealCount > 0 && <button className={'chiptab deal' + (pick === 'deal' ? ' on' : '')} aria-pressed={pick === 'deal'} onClick={() => setPick('deal')}>{upcoming ? '행사 날 혜택' : '오늘만 혜택'} {dealCount}</button>}
            {mineCount > 0 && <button className={'chiptab mine' + (pick === 'mine' ? ' on' : '')} aria-pressed={pick === 'mine'} onClick={() => setPick(pick === 'mine' ? null : 'mine')}>내 취향 {mineCount}</button>}
            {tastes.map(([k, n]) => <button key={k} className={'chiptab' + (pick === k ? ' on' : '')} aria-pressed={pick === k} onClick={() => setPick(pick === k ? null : k)}>{k} {n}</button>)}
          </div>
        )}
        {!trip && list && near.length === 0 && waiting.length === 0 && <p className="pad sub">행사장 주변에는 지금 손님을 받는 식당이 없어요.</p>}
        {!trip && <NearList list={near} area={area} pre={pre} />}
        {trip && list && (
          <>
            {seat.length === 0 && waiting.length === 0 && <p className="pad sub">{trip.destination.name}역 가는 길에는 지금 손님을 받는 식당이 없어요.</p>}
            {midway && <p className="note" style={{ margin: '4px 20px 8px' }}>내리는 역이 아닌 곳에서 나갔다가 다시 타면 지하철 기본요금이 한 번 더 들어요.</p>}
            {stops.map((g) => (
              <RouteStop key={g.stop} g={g} area={area}>
                {g.items.map((s) => <StoreRow key={s.storeId} s={s} pre={pre} />)}
              </RouteStop>
            ))}
          </>
        )}
        {waiting.length > 0 && (
          <section aria-label="웨이팅 중인 가게">
            <h3 className="listhead" style={{ fontSize: 17, marginTop: 12 }}>지금 웨이팅 중인 가게 <span className="sub" style={{ fontWeight: 400, fontSize: 15 }}>{waiting.length}</span></h3>
            <p className="listsub" style={{ paddingTop: 0 }}>자리가 꽉 차서 줄을 서야 해요. 위의 바로 앉을 수 있는 가게부터 들러 보세요.</p>
            {waiting.map((s) => <StoreRow key={s.storeId} s={s} pre={pre} />)}
          </section>
        )}
        {closed.length > 0 && (
          <button className="foldbtn" onClick={() => setShowClosed(!showClosed)} aria-expanded={showClosed}>
            오늘 쉬는 곳 {closed.length}곳 {showClosed ? '접기' : '보기'}
          </button>
        )}
        {showClosed && <div style={{ opacity: 0.5 }}>{closed.map((s) => <StoreRow key={s.storeId} s={s} />)}</div>}
        <div className="homefoot">
          <button className="linkbtn" onClick={() => { role.set('merchant'); nav(role.token() ? `/m/${role.token()}` : '/owner') }}>사장님이세요?</button>
          <Link to="/admin">행정 화면 둘러보기</Link>
          {canInstall && <button className="linkbtn" onClick={install}>앱으로 설치</button>}
          <Link to="/privacy">개인정보 처리방침</Link>
        </div>
      </main>
    </Phone>
  )
}

/** 서울 행사(등록 안 됨): 행사장 주변 인파와 등록 가게를 보기만 한다 */
function SeoulHome({ joined }) {
  const nav = useNavigate()
  const q = `lat=${joined.lat}&lng=${joined.lng}`
  const [area, areaErr] = usePoll(() => citizen.get(`/places/area?${q}`), 60000, [q])
  const [list, listErr] = usePoll(() => citizen.get(`/places/stores?${q}`), 60000, [q])
  const loc = useMyLocation(null)
  const me = loc.pos
  return (
    <Phone tabs>
      <header className="homebar">
        <button className="iconbtn barback" aria-label="뒤로" onClick={() => nav('/events')}><IconBack /></button>
        <span className="stack" style={{ '--gap': '2px', minWidth: 0, flex: 1 }}>
          <span className="sign" style={{ fontSize: 22, color: 'var(--tarp)' }}>달빛거리</span>
          <Link to="/events" className="small clamp2" style={{ color: 'var(--ink)' }}>{joined.title} <u>바꾸기</u></Link>
        </span>
      </header>
      <div style={{ padding: '0 20px 10px' }} className="stack">
        <AreaMap center={[joined.lat, joined.lng]} venueName={joined.place} area={area} me={me} loc={loc} />
        <p className="note" style={{ margin: 0 }}>이 행사는 달빛거리 등록 행사가 아니라 자리 맡기는 안 돼요. 주변 등록 가게와 인파만 보여 드려요.</p>
      </div>
      <main>
        <h2 className="listhead">행사장 주변 식당 {list && <span className="sub" style={{ fontWeight: 400, fontSize: 15 }}>{list.length}</span>}</h2>
        {(areaErr || listErr) && <p className="pad error">주변 정보를 불러오지 못했어요. 잠시 뒤 다시 열어 주세요.</p>}
        {!list && !listErr && <p className="pad sub">식당을 불러오는 중이에요</p>}
        {list && list.length === 0 && <p className="pad sub">이 행사장 1~2정거장 안에는 아직 등록 가게가 없어요.</p>}
        {list && <NearList list={list} area={area} />}
        <div className="homefoot"><Link to="/privacy">개인정보 처리방침</Link></div>
      </main>
    </Phone>
  )
}
