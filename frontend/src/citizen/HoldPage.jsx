import { useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { ask } from '../ask.js'
import { citizen, mmss, usePoll } from '../api.js'
import { IconBack, IconGift } from '../icons.jsx'
import { Phone, useEvent } from '../event.jsx'
import PushOptIn from './PushOptIn.jsx'
import QrScanner from './QrScanner.jsx'
import { PerkLine, clock } from './parts.jsx'
import RouteMap, { RouteSummary, useRoute, useMyPosition, useStoreGeo, useTrip } from './RouteMap.jsx'

function Review({ h, onDone }) {
  const [rating, setRating] = useState(0)
  const [text, setText] = useState('')
  const [error, setError] = useState(null)
  const [submitting, setSubmitting] = useState(false)
  async function submit() {
    if (submitting || !rating) return
    setSubmitting(true)
    setError(null)
    try {
      await citizen.post(`/holds/${h.holdId}/review`, { rating, text })
      onDone()
    } catch (e) {
      setError(e.message)
    } finally {
      setSubmitting(false)
    }
  }
  if (h.reviewed) return <p className="note">리뷰를 남겼어요. 고마워요.</p>
  return (
    <div className="stack" style={{ '--gap': '10px', paddingTop: 12, borderTop: '1px solid var(--line)' }}>
      <b>이 가게 어땠어요?</b>
      <div className="starpick" role="radiogroup" aria-label="별점">
        {[1, 2, 3, 4, 5].map((n) => (
          <button key={n} role="radio" aria-checked={rating === n} aria-label={`${n}점`} className={n <= rating ? 'on' : ''} onClick={() => setRating(n)}>★</button>
        ))}
      </div>
      <textarea className="field" style={{ height: 80, padding: 10 }} maxLength={200} placeholder="한 줄이면 충분해요" value={text} onChange={(e) => setText(e.target.value)} />
      {error && <p className="error" role="alert">{error}</p>}
      <button className="btn ghost" disabled={!rating || submitting} onClick={submit}>{submitting ? '남기는 중...' : '리뷰 남기기'}</button>
    </div>
  )
}

// 내 자리 (C5): 미리 맡은 자리면 행사 종료 뒤 "출발할게요" 확인, 그 뒤 10분 타이머, 방문 확인, 리뷰
export default function HoldPage() {
  const { ev } = useEvent()
  const nav = useNavigate()
  const { code } = useParams() // 휴대폰 카메라로 가게 QR(/visit/<값>)을 찍고 들어온 경우
  const [error, setError] = useState(null)
  const [scanning, setScanning] = useState(false)
  const [h, loadError, setH] = usePoll(() => (ev ? citizen.get(`/events/${ev.eventId}/holds/me`) : Promise.resolve(null)), 1000, [ev?.eventId])
  const trip = useTrip(ev)
  const geo = useStoreGeo(ev, h?.storeId)
  const start = useMyPosition(ev ? { lat: ev.venueLat, lng: ev.venueLng } : null, geo)
  const route = useRoute({ start, store: geo, ev, trip })
  // 다 먹고 나서: 가게에서 타는 역, 집까지
  const homeRoute = useRoute({ start: geo ? { lat: geo.lat, lng: geo.lng, label: '가게' } : null, store: geo, ev, trip })
  // 행사가 끝나 "출발할게요"가 뜨는 순간 휴대폰을 진동시킨다(화면을 켜 둔 경우)
  const wasWaiting = useRef(false)
  const nowNeedDepart = !!(h && h.status === 'held' && h.preHold && !h.departed && h.eventEnded)
  useEffect(() => {
    if (nowNeedDepart && wasWaiting.current) { try { navigator.vibrate?.([300, 120, 300]) } catch { /* 진동 못 쓰는 기기 */ } }
    wasWaiting.current = !!(h && h.status === 'held' && h.preHold && !h.departed && !h.eventEnded)
  }, [nowNeedDepart, h?.eventEnded]) // eslint-disable-line react-hooks/exhaustive-deps

  const call = (fn) => async () => {
    setError(null)
    try { setH(await fn()) } catch (e) { setError(e.message) }
  }
  const visitWith = (qr) => call(() => citizen.post(`/holds/${h.holdId}/visit`, { qrCode: qr }))()
  const visit = () => visitWith(h.qrCodeForDemo)
  const scanned = useRef(false)
  useEffect(() => {
    if (!code || scanned.current || !(h || loadError?.code === 'HOLD_NOT_FOUND')) return
    scanned.current = true
    ;(async () => {
      const storeId = Number(code.match(/^S(\d+)-/)?.[1])
      const held = h?.status === 'held'
      if (!(held && h.storeId === storeId)) { // 맡은 자리가 이 가게가 아니면 미리 예약한 가게인지 본다
        const b = (await citizen.get(`/events/${ev.eventId}/prebook/me`).catch(() => [])).find((x) => x.storeId === storeId)
        if (b) {
          const msg = await citizen.post(`/events/${ev.eventId}/prebook/${storeId}/visit`, { qrCode: code }).then(() => `${b.name} 방문을 확인했어요`, (e) => e.message)
          return nav('/mine', { replace: true, state: { msg } })
        }
      }
      if (!h) return // 맡은 자리도 예약도 없음: 아래 안내 화면
      nav('/hold', { replace: true })
      if (held) visitWith(code) // 미리 맡은 자리도 가게에 왔으면 바로 방문 확인(행사 중에 먼저 와도 된다)
    })()
  }, [code, h, loadError?.code]) // eslint-disable-line react-hooks/exhaustive-deps
  const depart = call(() => citizen.post(`/holds/${h.holdId}/depart`))
  const onScan = (qr) => { setScanning(false); visitWith(qr) }

  async function cancel() {
    if (!await ask('맡아 둔 자리를 풀까요? 다른 사람에게 바로 넘어가요.')) return
    setError(null)
    try {
      await citizen.del(`/holds/${h.holdId}`)
      nav('/home', { replace: true })
    } catch (e) {
      setError(e.message)
    }
  }

  if (!h && loadError?.code === 'HOLD_NOT_FOUND') {
    return (
      <Phone tabs>
        <header className="topbar">
          <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
          <h1 style={{ fontSize: 18 }}>내 자리</h1>
          <span style={{ width: 40 }} />
        </header>
        <main className="pad stack" style={{ '--gap': '12px' }}>
          <h1 style={{ fontSize: 22 }}>맡아 둔 자리가 없어요</h1>
          <p className="sub">{code ? '자리를 맡은 휴대폰이라면, 자리를 맡은 앱(또는 브라우저)을 열어 내 자리에서 QR을 찍어 주세요.' : '가게를 골라 자리를 맡아 보세요.'}</p>
          <button className="btn" onClick={() => nav('/home', { replace: true })}>가게 보러 가기</button>
        </main>
      </Phone>
    )
  }
  if (!h) return <Phone tabs><main className="pad sub">불러오는 중이에요</main></Phone>

  if (h.status === 'visited') {
    return (
      <Phone tabs>
        <header className="hero" style={{ minHeight: 200, justifyContent: 'flex-end', position: 'relative' }}>
          <button className="iconbtn herobtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
          <p className="sub small">{h.storeName}</p>
          <p className="big">자리 확인됐어요</p>
        </header>
        <main className="pad stack" style={{ '--gap': '14px' }}>
          {h.benefit && (
            <div className="dealcard">
              <span className="dealcard-icon"><IconGift size={24} /></span>
              <span className="stack" style={{ '--gap': '2px' }}>
                <span className="small" style={{ fontWeight: 700 }}>지금 이 화면을 보여 주세요</span>
                <b style={{ fontSize: 18 }}>{h.benefit}</b>
              </span>
            </div>
          )}
          <PerkLine text={h.perk && `${h.perk} (계산할 때 이 화면을 보여 주세요)`} />
          <Review h={h} onDone={() => setH({ ...h, reviewed: true })} />
          <section className="stack" style={{ '--gap': '8px', paddingTop: 12, borderTop: '1px solid var(--line)' }}>
            <b>다 드시고 집 가는 길</b>
            {trip && homeRoute.board ? (
              <>
                <RouteMap route={homeRoute} start={null} store={geo} height={200} />
                <div className="routesum">
                  <b>{(homeRoute.midway ?? homeRoute.board).name}역까지 걸어서 {homeRoute.legs.find((l) => !l.toStore)?.min ?? homeRoute.legs[1]?.min}분</b>
                  <span>{homeRoute.dest?.name}역 방향 막차 {clock(trip.lastTrain)}{trip.lastTrainEstimated ? ' (어림)' : ''}</span>
                </div>
              </>
            ) : (
              <p className="small sub">집 방향을 정하면 여기서 가는 길과 막차를 보여 드려요.</p>
            )}
          </section>
        </main>
        <footer className="foot">
          {trip ? <button className="btn" onClick={() => nav('/home')}>처음 화면으로</button> : <button className="btn" onClick={() => nav('/pick')}>집 방향 정하기</button>}
          {trip && <button className="btn ghost" onClick={() => nav('/pick')}>집 방향 바꾸기</button>}
        </footer>
      </Phone>
    )
  }

  if (h.status !== 'held') {
    return (
      <Phone tabs>
        <header className="topbar">
          <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
          <h1 style={{ fontSize: 18 }}>내 자리</h1>
          <span style={{ width: 40 }} />
        </header>
        <main className="pad stack" style={{ '--gap': '16px' }}>
          <h1 style={{ fontSize: 22 }}>{h.status === 'expired' ? (h.preHold && !h.departed ? '출발 확인이 없어 자리가 풀렸어요' : '맡아 둔 시간이 지났어요') : '자리를 풀었어요'}</h1>
          <p className="sub">자리는 다음 사람에게 넘어갔어요.</p>
          <button className="btn" onClick={() => nav('/home', { replace: true })}>다른 식당 보기</button>
        </main>
      </Phone>
    )
  }

  const waitingEnd = h.preHold && !h.departed && !h.eventEnded
  const needDepart = h.preHold && !h.departed && h.eventEnded

  return (
    <Phone tabs>
      <header className="hero" style={{ alignItems: 'center', textAlign: 'center', padding: '28px 24px', position: 'relative' }}>
        <button className="iconbtn herobtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
        <p className="sub small">{h.storeName}, {h.partySize}명</p>
        {waitingEnd ? (
          <>
            <p className="big">미리 맡아 뒀어요</p>
            <p className="sub small">가게로 갈 때 "가게로 출발할게요"를 눌러 주세요. 행사 중에 먼저 나와도 돼요. 안 누르면 행사가 끝나고 5분 뒤 자리가 풀려요</p>
          </>
        ) : needDepart ? (
          <>
            <p className="big">지금 출발하세요?</p>
            <p className="sub small">남은 시간</p>
            <p className="sign" style={{ fontSize: 56, lineHeight: 1 }}>{mmss(h.remainingSec)}</p>
            <p className="sub small">{clock(h.confirmBy)}까지 안 누르면 자리가 풀려요</p>
          </>
        ) : (
          <>
            <p className="sub small">자리를 맡아 두는 남은 시간</p>
            <p className="sign" style={{ fontSize: 64, lineHeight: 1 }}>{mmss(h.remainingSec)}</p>
            <p className="sub small">{clock(h.expiresAt)}까지 도착해 주세요{h.holdMinutes ? `, 걸어가는 시간에 맞춰 ${h.holdMinutes}분 맡아 둬요` : ''}{h.simSpeed > 1 ? ` (시연 ${h.simSpeed}배속)` : ''}</p>
          </>
        )}
      </header>
      <main className="pad stack" style={{ '--gap': '12px' }}>
        <RouteMap route={route} start={start} store={geo} height={220} />
        <RouteSummary route={route} start={start} />
        <p style={{ fontSize: 16 }}>{h.where}</p>
        {h.benefit && <span className="benefitline"><IconGift size={15} /><b>오늘만</b><span>{h.benefit}</span></span>}
        <PerkLine text={h.perk} />
        {!waitingEnd && !needDepart && <p className="small sub">가게에 도착해 계산대의 QR을 찍으면 방문이 확인돼요.</p>}
        {waitingEnd && <PushOptIn eventId={ev.eventId} text="행사가 끝나면 출발 알림 받기" />}
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot">
        {waitingEnd || needDepart ? (
          <>
            <button className="btn" onClick={depart}>가게로 출발할게요</button>
            <p className="small sub" style={{ textAlign: 'center' }}>누른 때부터 {h.holdMinutes ? `${h.holdMinutes}분` : '정해진 시간'} 안에 도착해 주세요</p>
            <button className="linkbtn" style={{ alignSelf: 'center' }} onClick={() => setScanning(true)}>벌써 가게에 왔어요, QR 찍기</button>
          </>
        ) : (
          <>
            <button className="btn" onClick={() => setScanning(true)}>가게 QR 찍기</button>
            {h.qrCodeForDemo && <button className="linkbtn" style={{ alignSelf: 'center' }} onClick={visit}>시연: QR 없이 방문 확인</button>}
          </>
        )}
        <button className="linkbtn" style={{ alignSelf: 'center' }} onClick={cancel}>못 가요, 자리 풀기</button>
      </footer>
      {scanning && <QrScanner onCode={onScan} onClose={() => setScanning(false)} />}
    </Phone>
  )
}
