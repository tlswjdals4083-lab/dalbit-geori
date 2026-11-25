import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { citizen, role, usePoll } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconAlert, IconSun, IconTrain } from '../icons.jsx'
import { StoreRow, clock } from './parts.jsx'
import { CongestionMap } from './Congestion.jsx'
import { useInstall } from '../install.js'
import PushOptIn from './PushOptIn.jsx'

// 첫 화면: 집 방향 + 식당 목록.
// 집 방향을 정하기 전에는 행사장 주변 식당, 정한 뒤에는 집 가는 길(출발역 근처 + 내리는 역 근처) 식당.
function left(now, last) {
  if (!now || !last) return null
  const [nh, nm] = now.split(':').map(Number)
  const [lh, lm] = last.split(':').map(Number)
  const m = lh * 60 + lm - (nh * 60 + nm)
  if (m <= 0) return null
  return m >= 60 ? `${Math.floor(m / 60)}시간 ${m % 60}분` : `${m}분`
}

export default function Home() {
  const { ev } = useEvent()
  const [trip, setTrip] = useState(undefined)
  const [showClosed, setShowClosed] = useState(false)
  const [dealOnly, setDealOnly] = useState(false)
  const nav = useNavigate()
  const [canInstall, install] = useInstall()
  const [list] = usePoll(() => (ev && trip !== undefined ? citizen.get(`/events/${ev.eventId}/stores`) : Promise.resolve(null)), 8000, [ev?.eventId, trip?.tripId, trip === undefined])

  useEffect(() => {
    if (ev) citizen.get(`/events/${ev.eventId}/trips/me`).then(setTrip, () => setTrip(null))
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps

  const all = list?.filter((s) => s.status !== 'closed') ?? []
  const dealCount = all.filter((s) => s.benefit).length
  const open = dealOnly ? all.filter((s) => s.benefit) : all
  const closed = list?.filter((s) => s.status === 'closed') ?? []
  const near = open.filter((s) => !s.nearHome)
  // 집 가는 길 가게를 역별로(가는 순서: 갈아타는 역 → 내리는 역)
  const stops = []
  open.filter((s) => s.nearHome).sort((a, b) => a.stopIndex - b.stopIndex).forEach((s) => {
    const g = stops.find((x) => x.stop === s.stop)
    if (g) g.items.push(s)
    else stops.push({ stop: s.stop, along: s.along, items: [s] })
  })
  const homeCount = stops.reduce((n, g) => n + g.items.length, 0)

  return (
    <Phone tabs>
      <header className="homebar">
        <span className="sign" style={{ fontSize: 22, color: 'var(--tarp)' }}>앵콜골목</span>
        <span className={'pill' + (ev?.ended ? ' hot' : '')}>{ev ? `지금 ${clock(ev.nowText)}, ${ev.ended ? '행사 끝남' : `${ev.scheduledEnd} 종료 예정`}` : ''}</span>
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
        {ev && !ev.ended && <div style={{ paddingTop: 8 }}><PushOptIn eventId={ev.eventId} /></div>}
      </div>

      <div style={{ padding: '4px 20px 8px' }}>
        <CongestionMap ev={ev} />
      </div>

      <main>
        <h2 className="listhead">행사장 주변 식당 {list && <span className="sub" style={{ fontWeight: 400, fontSize: 15 }}>{near.length}</span>}</h2>
        {!list && <p className="pad sub">식당을 불러오는 중이에요</p>}
        {dealCount > 0 && (
          <div className="chips" style={{ borderBottom: 0, paddingTop: 4 }}>
            <button className={'chiptab' + (!dealOnly ? ' on' : '')} onClick={() => setDealOnly(false)}>전체 {all.length}</button>
            <button className={'chiptab deal' + (dealOnly ? ' on' : '')} onClick={() => setDealOnly(true)}>오늘만 혜택 {dealCount}</button>
          </div>
        )}
        {list && near.length === 0 && <p className="pad sub">행사장 주변에는 지금 손님을 받는 식당이 없어요.</p>}
        {near.map((s) => <StoreRow key={s.storeId} s={s} />)}
        {trip && list && (
          <>
            <h2 className="listhead" style={{ marginTop: 16 }}>집 가는 길 식당 <span className="sub" style={{ fontWeight: 400, fontSize: 15 }}>{homeCount}</span></h2>
            {homeCount === 0 && <p className="pad sub">{trip.destination.name}역 가는 길에는 아직 참여 가게가 없어요.</p>}
            {stops.map((g) => (
              <div key={g.stop}>
                <p className="listsub">{g.stop}역 근처{g.along === 'home' ? ', 내리는 역' : ', 갈아타는 역'}</p>
                {g.items.map((s) => <StoreRow key={s.storeId} s={s} />)}
              </div>
            ))}
          </>
        )}
        {closed.length > 0 && (
          <button className="foldbtn" onClick={() => setShowClosed(!showClosed)} aria-expanded={showClosed}>
            오늘 쉬는 곳 {closed.length}곳 {showClosed ? '접기' : '보기'}
          </button>
        )}
        {showClosed && <div style={{ opacity: 0.5 }}>{closed.map((s) => <StoreRow key={s.storeId} s={s} />)}</div>}
        <div className="homefoot">
          <button className="linkbtn" onClick={() => { role.set('merchant'); nav(role.token() ? `/m/${role.token()}` : '/owner') }}>사장님이세요?</button>
          {canInstall && <button className="linkbtn" onClick={install}>앱으로 설치</button>}
          <Link to="/privacy">개인정보 처리방침</Link>
        </div>
      </main>
    </Phone>
  )
}
