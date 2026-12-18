import { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { ask } from '../ask.js'
import { citizen, usePoll } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconBack, IconClock, IconGift, IconPeople, IconPin, IconTrain, IconWon, Thumb } from '../icons.jsx'
import { Keywords, PerkLine, Stars, WaitTipLine, clock, won } from './parts.jsx'
import DayBook from './DayBook.jsx'
import RouteMap, { RouteSummary, useRoute, useMyPosition, useTrip } from './RouteMap.jsx'

const TABS = [['wait', '웨이팅'], ['book', '날짜 예약'], ['menu', '메뉴'], ['review', '리뷰']]

// 가게 상세: 사진, 요약, 혜택, 가는 길 지도(고른 동선), 웨이팅/메뉴/리뷰 탭, 아래 고정 버튼
export default function StoreDetail() {
  const { storeId } = useParams()
  const { ev: ctxEv, joined } = useEvent()
  // 서울 행사 주변 미리 보기: 등록 행사와 섞지 않고 가게 정보·날짜 예약만
  const seoul = joined?.type === 'seoul'
  const ev = seoul ? null : ctxEv
  const nav = useNavigate()
  const [tab, setTab] = useState(null)
  const [party, setParty] = useState(2)
  const [error, setError] = useState(null)
  const trip = useTrip(ev)
  const [s] = usePoll(() => (ev ? citizen.get(`/events/${ev.eventId}/stores/${storeId}`) : seoul ? citizen.get(`/places/stores/${storeId}`) : Promise.resolve(null)), 5000, [ev?.eventId, seoul, storeId])
  const start = useMyPosition(ev ? { lat: ev.venueLat, lng: ev.venueLng } : seoul ? { lat: joined.lat, lng: joined.lng } : null, s)

  async function act(kind, replace = false) {
    setError(null)
    try {
      await citizen.post(`/events/${ev.eventId}/${kind === 'hold' ? 'holds' : 'queue'}`, { storeId: Number(storeId), partySize: party, replace })
      nav(kind === 'hold' ? '/hold' : '/queue')
    } catch (e) {
      if (e.code === 'HOLD_ELSEWHERE') {
        if (await ask(`${e.message}.\n자리는 한 곳만 맡을 수 있어요. 그 자리를 취소하고 여기에 맡을까요?`)) return act(kind, true)
        return
      }
      if (e.code === 'HOLD_EXISTS') return nav('/hold')
      if (e.code === 'QUEUE_EXISTS') return nav('/queue')
      if (e.code === 'AGREEMENT_REQUIRED') return nav('/consent')
      setError(e.message)
    }
  }

  const route = useRoute({ start, store: s, ev, trip })
  if (!s) return <Phone><main className="pad sub">불러오는 중이에요</main></Phone>
  const full = s.availableTables <= 0
  const pre = !s.ended
  const photos = s.photos.length ? s.photos : [null]
  const shown = tab ?? (s.upcoming ? 'book' : 'wait')

  let cta
  if (s.upcoming && !s.bookOpen) cta = <button className="btn" disabled>{s.seoul ? '앱 예약은 안 받는 가게예요' : '앱 예약은 안 받아요, 행사 날 자리 맡기'}</button>
  else if (s.upcoming) cta = <button className="btn" onClick={() => { setTab('book'); document.querySelector('.tabs')?.scrollIntoView({ behavior: 'smooth' }) }}>날짜 골라 예약하기</button>
  else if (!s.open) cta = <button className="btn" disabled>오늘은 손님을 받지 않아요</button>
  else if (full) cta = <button className="btn" disabled={!s.queueOpen} onClick={() => act('queue')}>{s.queueOpen ? '웨이팅 하기' : '대기를 받지 않아요'}</button>
  else if (pre && s.preHoldLeft <= 0) cta = <button className="btn" disabled>미리 맡기 마감, 끝나고 맡기</button>
  else cta = <button className="btn" onClick={() => act('hold')}>{pre ? '미리 자리 맡기' : `${s.holdMinutes}분 자리 맡기`}</button>

  return (
    <Phone>
      <div className="photostrip">
        {photos.map((p, i) => <Thumb key={i} src={p} group={s.group} size="100%" radius={14} style={{ height: 200, width: photos.length > 1 ? '78%' : '100%', flex: 'none' }} />)}
        <button className="iconbtn float" aria-label="뒤로" onClick={() => (window.history.state?.idx > 0 ? nav(-1) : nav('/home'))}><IconBack /></button>
      </div>

      <main className="stack" style={{ '--gap': '0' }}>
        <section className="pad stack" style={{ '--gap': '12px', paddingBottom: 16 }}>
          <div className="stack" style={{ '--gap': '4px' }}>
            <h1 className="sign" style={{ fontSize: 28, lineHeight: 1.2 }}>{s.name}</h1>
            <span className="small sub">{s.category} <Stars rating={s.rating} count={s.reviewCount} />{s.goodPrice && <span className="badge good" style={{ marginLeft: 6 }}>서울시 착한가격업소</span>}</span>
            <Keywords list={s.keywords} />
          </div>
          <ul className="facts">
            {s.getOff && <li><IconTrain size={18} /><b>{s.getOff}역에서 내리세요{s.along === 'home' ? ' (집 방향 내리는 역)' : s.along === 'transfer' ? ' (갈아타는 역)' : ''}</b></li>}
            {!s.getOff && s.along && <li><IconTrain size={18} /><b>지하철 없이 걸어가요{s.along === 'walk' ? `, 다 먹고 ${s.stop}역에서 타요` : ''}</b></li>}
            <li><IconPin size={18} />{s.where}</li>
            <li><IconWon size={18} />1인 평균 {won(s.avgPrice)}</li>
            {s.keywords?.includes('서울사랑상품권') && <li><IconGift size={18} />서울사랑상품권으로 계산할 수 있어요(가게에서 결제)</li>}
            {s.moonMarket && <li><IconGift size={18} /><b>달빛야장 {s.moonMarket} 상권이라 달빛상품권도 써요(오후 5시~자정)</b></li>}
            <li><IconClock size={18} />{s.stayNote?.startsWith('집 근처') ? `집 근처라 막차 걱정 없음, 라스트오더 ${clock(s.lastOrder)}` : s.stayUntil ? `${clock(s.stayUntil)}까지 있어도 막차 탑승` : `라스트오더 ${clock(s.lastOrder)}`}</li>
          </ul>
          <WaitTipLine t={s.waitTip} big />
          <PerkLine text={s.perk} />
          {s.benefit && (
            <div className="dealcard">
              <span className="dealcard-icon"><IconGift size={24} /></span>
              <span className="stack" style={{ '--gap': '2px' }}>
                <span className="small" style={{ fontWeight: 700 }}>{s.seoul ? '달빛거리 등록 행사 날 손님만' : s.upcoming ? '행사 날 행사 손님만' : '오늘 행사 손님만'}</span>
                <b style={{ fontSize: 17 }}>{s.benefit}</b>
                <span className="small" style={{ opacity: 0.8 }}>계산할 때 앱 화면을 보여 주세요</span>
              </span>
            </div>
          )}
          <div className="stack" style={{ '--gap': '8px' }}>
            <div className="row">
              <b style={{ fontSize: 16 }}>가는 길</b>
              {trip && <span className="small sub">{trip.routeKind === 'fastest' ? '가장 빠른 동선' : '추천 동선'}</span>}
            </div>
            <RouteMap route={route} start={start} store={s} height={210} />
            <RouteSummary route={route} start={start} />
          </div>
        </section>

        <div className="tabs" role="tablist">
          {TABS.map(([k, v]) => (
            <button key={k} role="tab" aria-selected={shown === k} className={shown === k ? 'on' : ''} onClick={() => setTab(k)}>
              {v}{k === 'review' && s.reviewCount ? ` ${s.reviewCount}` : ''}
            </button>
          ))}
        </div>

        {shown === 'book' && <DayBook storeId={s.storeId} name={s.name} />}

        {shown === 'wait' && s.upcoming && <p className="pad note">{s.seoul ? '빈자리 맡기와 웨이팅은 달빛거리 등록 행사 날에 열려요.' : '행사 날 저녁에 빈 테이블과 웨이팅이 여기에 떠요.'} 미리 가려면 '날짜 예약'에서 예약하세요.</p>}

        {shown === 'wait' && !s.upcoming && (
          <section className="pad stack" style={{ '--gap': '12px' }}>
            <div className="waitcard">
              <span className="badge store">매장</span>
              <b style={{ flex: 1 }}>매장 식사</b>
              <span className={full ? 'navy' : 'tarp'} style={{ fontWeight: 700 }}>
                {!s.open ? '오늘 쉼' : full ? (s.waitingTeams > 0 ? `대기 ${s.waitingTeams}팀, 약 ${s.waitMin}분` : '꽉 참, 줄 서면 1번') : `바로 입장 ${s.availableTables}팀`}
              </span>
            </div>
            <p className="meta"><IconPeople size={16} />{s.holdingTeams > 0 ? `${s.holdingTeams}팀이 자리를 맡아 뒀어요` : '맡아 둔 팀 없음'}</p>
            {pre && s.open && !full && (
              <p className="note small">미리 맡기 {s.preHoldLeft}자리 남음. 가게로 갈 때 출발을 눌러 주세요. 행사 중에 먼저 나와도 되고, 안 누르면 행사 끝나고 {s.confirmMinutes}분 뒤 풀려요.</p>
            )}
          </section>
        )}

        {shown === 'menu' && (
          <section>
            {s.menus.map((m, i) => (
              <div key={i} className="menurow">
                <span className="stack" style={{ '--gap': '4px', flex: 1 }}>
                  {m.signature && <span className="badge sig">대표</span>}
                  <b style={{ fontSize: 16 }}>{m.name}</b>
                  {m.description && <span className="small sub">{m.description}</span>}
                  <b style={{ fontSize: 16 }}>{won(m.price)}</b>
                </span>
                <Thumb src={m.photoUrl} group={s.group} size={84} />
              </div>
            ))}
          </section>
        )}

        {shown === 'review' && (
          <section>
            {s.reviews.length === 0 && <p className="pad sub">아직 리뷰가 없어요.</p>}
            {s.reviews.map((r, i) => (
              <div key={i} className="menurow" style={{ flexDirection: 'column', gap: 6 }}>
                <span className="row"><span className="stars">{'★'.repeat(r.rating)}<span style={{ color: 'var(--line)' }}>{'★'.repeat(5 - r.rating)}</span></span><span className="small sub">{r.date}</span></span>
                <span style={{ fontSize: 15 }}>{r.text}</span>
              </div>
            ))}
            <p className="pad small sub">QR로 방문을 확인한 손님만 리뷰를 남길 수 있어요.{s.reviews.some((r) => r.demo) ? ' 지금 보이는 리뷰는 시연용 예시예요.' : ''}</p>
          </section>
        )}

      </main>

      <footer className="sticky">
        {error && <p className="error" role="alert" style={{ marginBottom: 8 }}>{error}</p>}
        <div className="row" style={{ gap: 10 }}>
          {!s.upcoming && <div className="stepper compact" aria-label="인원">
            <button aria-label="한 명 빼기" onClick={() => setParty(Math.max(1, party - 1))}>−</button>
            <span>{party}명</span>
            <button aria-label="한 명 더하기" onClick={() => setParty(Math.min(8, party + 1))}>+</button>
          </div>}
          <div style={{ flex: 1 }}>{cta}</div>
        </div>
      </footer>
    </Phone>
  )
}
