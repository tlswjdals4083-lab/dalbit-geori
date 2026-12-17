import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ask } from '../ask.js'
import { citizen, mmss, usePoll } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import PushOptIn from './PushOptIn.jsx'
import { IconBack } from '../icons.jsx'
import RouteMap, { RouteSummary, useRoute, useMyPosition, useStoreGeo, useTrip } from './RouteMap.jsx'

/** 서버가 준 남은 초를 1초마다 줄여 보여 주고, 2초마다 오는 새 값으로 다시 맞춘다. 시연 배속도 반영. */
function useCountdown(sec, speed) {
  const [left, setLeft] = useState(sec ?? 0)
  useEffect(() => { setLeft(sec ?? 0) }, [sec])
  useEffect(() => {
    if (!speed) return
    const t = setInterval(() => setLeft((v) => Math.max(0, v - speed)), 1000)
    return () => clearInterval(t)
  }, [speed])
  return left
}

// 대기 줄 (C6): 몇 번째, 앞에 몇 팀, 예상 대기 시간(실시간으로 줄어듦), 가는 길. 내 차례가 되면 5분 안에 수락 → 10분 자리 맡기
export default function QueuePage() {
  const { ev } = useEvent()
  const nav = useNavigate()
  const [error, setError] = useState(null)
  const [q, loadError] = usePoll(() => (ev ? citizen.get(`/events/${ev.eventId}/queue/me`) : Promise.resolve(null)), 2000, [ev?.eventId])
  const trip = useTrip(ev)
  const geo = useStoreGeo(ev, q?.storeId)
  const start = useMyPosition(ev ? { lat: ev.venueLat, lng: ev.venueLng } : null, geo)
  const route = useRoute({ start, store: geo, ev, trip })
  const waitLeft = useCountdown(q?.waitSec, q?.simSpeed)
  const offerLeft = useCountdown(q?.offerRemainingSec, q?.simSpeed)

  useEffect(() => {
    if (q?.status === 'accepted') nav('/hold', { replace: true })
  }, [q?.status]) // eslint-disable-line react-hooks/exhaustive-deps

  // 줄에서 이미 빠졌는데 이 화면을 다시 열면 내 자리로
  useEffect(() => { if (loadError?.code === 'QUEUE_NOT_FOUND') nav('/mine', { replace: true }) }, [loadError?.code]) // eslint-disable-line react-hooks/exhaustive-deps

  async function accept() {
    try {
      await citizen.post(`/queue/${q.queueId}/accept`)
      nav('/hold', { replace: true })
    } catch (e) {
      setError(e.message)
    }
  }

  async function leave() {
    if (!await ask('줄에서 빠질까요?')) return
    try {
      await citizen.del(`/queue/${q.queueId}`)
      nav('/home', { replace: true })
    } catch (e) {
      setError(e.message)
    }
  }

  if (!q) return <Phone tabs><main className="pad sub">불러오는 중이에요</main></Phone>

  if (q.status !== 'waiting' && q.status !== 'offered') {
    return (
      <Phone tabs>
        <header className="topbar">
          <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
          <h1 style={{ fontSize: 18 }}>웨이팅</h1>
          <span style={{ width: 40 }} />
        </header>
        <main className="pad stack" style={{ '--gap': '16px' }}>
          <h1 style={{ fontSize: 22 }}>{q.status === 'expired' ? '수락 시간이 지나 다음 팀에게 넘어갔어요' : '줄에서 빠졌어요'}</h1>
          <button className="btn" onClick={() => nav('/home', { replace: true })}>다른 식당 보기</button>
        </main>
      </Phone>
    )
  }

  const offered = q.status === 'offered'
  return (
    <Phone tabs>
      <header className="hero" style={{ padding: '22px 24px', paddingTop: 56, position: 'relative' }}>
        <button className="iconbtn herobtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
        <p className="sub small" style={{ textAlign: 'center' }}>{q.storeName}, {q.partySize}명</p>
        {offered ? (
          <div className="stack" style={{ '--gap': '6px', alignItems: 'center', textAlign: 'center' }}>
            <p className="big">내 차례예요</p>
            <p className="sub small">답할 수 있는 남은 시간</p>
            <p className="sign livewait" style={{ fontSize: 56, lineHeight: 1 }}>{mmss(offerLeft)}</p>
            <p className="sub small">이 시간 안에 수락하면 {q.holdMinutes ?? 10}분 동안 자리를 맡아 둬요</p>
          </div>
        ) : (
          <div className="queuestats">
            <div><b>{q.position}</b><span>번째</span></div>
            <div><b>{q.teamsAhead}</b><span>앞에 있는 팀</span></div>
            <div><b className="livewait">{mmss(waitLeft)}</b><span>예상 대기</span></div>
          </div>
        )}
      </header>
      <main className="pad stack" style={{ '--gap': '10px' }}>
        <RouteMap route={route} start={start} store={geo} height={220} />
        <RouteSummary route={route} start={start} />
        {!offered && <PushOptIn eventId={ev.eventId} text="내 차례가 되면 알림 받기" />}
        {!offered && (
          <p className="small sub">
            {q.teamsAhead === 0 ? '다음 차례예요. ' : ''}자리가 나면 이 화면이 바로 바뀌고, 수락하면 {q.holdMinutes ?? 10}분 동안 맡아 둬요.{' '}
            {q.walkFromVenue
              ? (q.walkFromVenue > Math.ceil(waitLeft / 60)
                  ? '가게까지 걷는 시간이 남은 대기보다 길어서, 지금 출발해야 차례에 맞춰 도착해요.'
                  : '남은 대기가 걷는 시간보다 길어서, 조금 있다 출발해도 돼요.')
              : ''}
          </p>
        )}
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot">
        {offered && <button className="btn" onClick={accept}>갈게요, 자리 맡기</button>}
        <button className={offered ? 'linkbtn' : 'btn ghost'} style={offered ? { alignSelf: 'center' } : undefined} onClick={leave}>{offered ? '안 갈래요' : '줄에서 빠지기'}</button>
      </footer>
    </Phone>
  )
}
