import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { citizen, role } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconBack, IconPin, IconTicket } from '../icons.jsx'
import { clock, dist } from './parts.jsx'
import { CircleMarker, MapContainer, TileLayer, Tooltip } from 'react-leaflet'
import { FlyOnce, LocationNotice, MapRef, MeMarker } from './Area.jsx'
import { CongestionLayer, CongestionLegend, useNearCrowd } from './Congestion.jsx'
import { SEOUL, distM } from './geo.js'
import { useMyLocation } from './location.js'
import { TastePush } from './PushOptIn.jsx'
import { eventFits, tasteStore, tasteString, tasteSummary } from './taste.js'

// 행사 고르기: 참가 중인 행사를 먼저 고르면 첫 화면이 그 행사장 주변(0~2정거장)으로 맞춰진다.
// 등록 행사는 자리 맡기까지 되고, 서울 문화행사는 주변 맛집과 인파만 볼 수 있다.

function dateLabel(e) {
  const s = e.start.slice(5).replace('-', '.'), en = e.end.slice(5).replace('-', '.')
  return s === en ? s : `${s} ~ ${en}`
}

function RegCard({ e, joined, onJoin, me }) {
  return (
    <article className="eventrow" style={{ alignItems: 'center' }}>
      <span className="stack" style={{ '--gap': '4px', flex: 1, minWidth: 0 }}>
        <span className="row" style={{ justifyContent: 'flex-start', gap: 6 }}>
          {e.phase === 'ongoing' && (e.started ? <span className="badge open">진행 중</span> : <span className="badge queue">오늘 시작 전</span>)}
          {e.phase === 'ended' && <span className="badge closed">끝남</span>}
          {e.phase === 'upcoming' && <span className="badge queue">행사 전</span>}
          <span className="small sub">{e.phase === 'upcoming' ? '식당 미리 예약 되는 행사' : '자리 맡기 되는 행사'}</span>
        </span>
        <b style={{ fontSize: 16 }}>{e.name}</b>
        <span className="meta"><IconPin size={14} />{e.venue}{me ? `, 내 위치에서 ${dist(Math.round(distM(me, { lat: e.venueLat, lng: e.venueLng })))}` : ''}</span>
        <span className="small">{e.phase === 'upcoming' ? `${e.serviceDate.slice(5).replace('-', '.')} ${clock(e.scheduledStart)}~${clock(e.scheduledEnd)}` : e.ended ? `${clock(e.endedAt)}에 끝남` : `${clock(e.scheduledEnd)} 종료 예정`}{e.mode === 'simulation' || e.name.includes('(시연)') ? ', 시연' : ''}</span>
        {e.ticketUrl && (
          <>
            <a className="mini ticket" style={{ alignSelf: 'flex-start' }} href={e.ticketUrl} target="_blank" rel="noopener noreferrer"
              onClick={() => citizen.post(`/events/${e.eventId}/ticket-click`, {}).catch(() => {})}><IconTicket size={15} />행사 예매·안내</a>
            <span className="small" style={{ color: 'var(--tarp-dark)' }}>예매하고 오면 끝나고 귀갓길 골목 혜택도 받아요</span>
          </>
        )}
      </span>
      {joined
        ? e.phase === 'upcoming'
          ? <button className="btn small ghost" onClick={() => onJoin({ type: 'registered', eventId: e.eventId, name: e.name })}>예약 이어서 하기</button>
          : <span className="badge good">{e.started ? '참가 중' : '고른 행사'}</span>
        : <button className="btn small" onClick={() => onJoin({ type: 'registered', eventId: e.eventId, name: e.name })}>{e.phase === 'upcoming' ? '미리 예약하기' : '이 행사에 왔어요'}</button>}
    </article>
  )
}

function TasteBox({ taste, fitCount, onEdit }) {
  if (!taste?.genres?.length)
    return (
      <div className="note row" style={{ marginBottom: 10, gap: 10 }}>
        <span style={{ flex: 1 }}>좋아하는 행사와 시간을 알려 주면 맞는 서울 행사를 먼저 보여 드려요</span>
        <button className="btn small" style={{ width: 'auto', padding: '0 14px', height: 40 }} onClick={onEdit}>취향 정하기</button>
      </div>
    )
  return (
    <div className="note stack" style={{ marginBottom: 10, '--gap': '8px' }}>
      <span className="row" style={{ gap: 8 }}>
        <span style={{ flex: 1 }}><b>내 취향</b> {tasteSummary(taste)}{fitCount != null ? `, 맞는 행사 ${fitCount}개` : ''}</span>
        <button className="linkbtn" onClick={onEdit}>바꾸기</button>
      </span>
      <TastePush taste={tasteString(taste)} />
    </div>
  )
}

export default function Events() {
  const nav = useNavigate()
  const { ev, joined, setJoined } = useEvent()
  const [q, setQ] = useState('')
  const [query, setQuery] = useState('')
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const mapRef = useRef(null)
  const loc = useMyLocation(null) // 휴대폰 안에서만 쓰고 서버로 보내지 않는다
  const me = loc.pos
  const crowd = useNearCrowd(me)

  useEffect(() => {
    const t = setTimeout(() => setQuery(q.trim()), 300)
    return () => clearTimeout(t)
  }, [q])

  useEffect(() => {
    let live = true
    citizen.get(`/events?q=${encodeURIComponent(query)}`).then((d) => { if (live) { setData(d); setError(null) } }, (e) => live && setError(e))
    return () => { live = false }
  }, [query])

  function join(j) {
    setJoined(j)
    nav('/home')
  }

  const near = (a, b) => (me ? distM(me, a) - distM(me, b) : 0)
  const reg = [...(data?.registered ?? [])].sort((a, b) => near({ lat: a.venueLat, lng: a.venueLng }, { lat: b.venueLat, lng: b.venueLng }))
  const ongoing = reg.filter((e) => e.phase === 'ongoing')
  const upcoming = reg.filter((e) => e.phase === 'upcoming')
  const ended = reg.filter((e) => e.phase === 'ended')
  const taste = tasteStore.get()
  const fits = (e) => eventFits(e, taste)
  // 내 취향에 맞는 행사를 먼저, 그다음 가까운 순
  const seoul = [...(data?.seoul ?? [])].sort((a, b) => fits(b) - fits(a) || near(a, b))
  const fitCount = seoul.filter(fits).length
  const isJoined = (e) => joined?.type === 'registered' && joined.eventId === e.eventId
  const isJoinedSeoul = (e) => joined?.type === 'seoul' && joined.title === e.title

  // "참가 중"은 시작한 게 확인된 행사에만 쓴다. 불러오는 중이거나 시작 전이면 "고른 행사"
  const joinedLabel = joined?.type === 'registered'
    ? ev?.phase === 'upcoming' ? '미리 예약하는 행사' : ev?.eventId === joined.eventId && ev.started ? '지금 참가 중' : '고른 행사'
    : data?.seoul?.some((e) => isJoinedSeoul(e) && e.ongoing) ? '지금 참가 중' : '고른 행사'

  return (
    <Phone tabs>
      <header className="homebar" style={{ paddingBottom: 6 }}>
        {/* 역할을 기억해 두면 첫 화면이 곧바로 여기로 돌려보내므로 지우고 나간다 */}
        <button className="iconbtn barback" aria-label="뒤로" onClick={() => { role.set(null); nav('/') }}><IconBack /></button>
        <span className="stack" style={{ '--gap': '2px', flex: 1 }}>
          <h1 style={{ fontSize: 22 }}>어느 행사에 왔어요?</h1>
          <span className="small sub">고른 행사장 주변 1~2정거장의 식당과 인파를 보여 드려요</span>
        </span>
      </header>
      <div style={{ padding: '4px 20px 8px' }}>
        {joined && (
          <div className="note" style={{ marginBottom: 10 }}>
            {joinedLabel}: <b>{joined.type === 'registered' ? joined.name : joined.title}</b>
          </div>
        )}
        <div style={{ height: 200, borderRadius: 12, overflow: 'hidden', marginBottom: 6, position: 'relative' }}>
          <MapContainer center={[SEOUL.lat, SEOUL.lng]} zoom={12} zoomSnap={0.5} style={{ height: '100%' }} attributionControl={false}>
            <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
            <MapRef mapRef={mapRef} />
            <FlyOnce to={me} zoom={13} />
            <CongestionLayer zones={crowd} />
            {seoul.slice(0, 40).map((e, i) => (
              <CircleMarker key={'s' + i} center={[e.lat, e.lng]} radius={5} pathOptions={{ color: '#fff', weight: 2, fillColor: '#1B2140', fillOpacity: 0.85 }}>
                <Tooltip>{e.title}</Tooltip>
              </CircleMarker>
            ))}
            {reg.map((e) => (
              <CircleMarker key={'r' + e.eventId} center={[e.venueLat, e.venueLng]} radius={9} pathOptions={{ color: '#fff', weight: 3, fillColor: '#C2410C', fillOpacity: 1 }}>
                <Tooltip>{e.name}</Tooltip>
              </CircleMarker>
            ))}
            <MeMarker me={me} />
          </MapContainer>
          <button
            type="button"
            className="mapbtn maplocbtn"
            onClick={() => {
              if (me && mapRef.current) mapRef.current.setView([me.lat, me.lng], Math.max(mapRef.current.getZoom(), 13))
              loc.retry()
            }}
          >
            {me ? '내 위치' : '위치 찾기'}
          </button>
        </div>
        <div style={{ marginBottom: 10 }}>
          <CongestionLegend data={{ zones: crowd, source: '내 주변, 서울시 실시간 도시데이터' }} />
          <LocationNotice status={loc.status} accuracy={loc.accuracy} onRetry={loc.retry} />
        </div>
        <TasteBox taste={taste} fitCount={data ? fitCount : null} onEdit={() => nav('/taste')} />
        <input className="field strong" type="search" aria-label="행사 검색" placeholder="행사 이름이나 장소로 찾기" value={q} onChange={(e) => setQ(e.target.value)} maxLength={40} />
      </div>
      <main>
        {error && <p className="pad error">행사 목록을 불러오지 못했어요. 잠시 뒤 다시 열어 주세요.</p>}
        {!data && !error && <p className="pad sub">행사를 불러오는 중이에요</p>}
        {data && reg.length === 0 && seoul.length === 0 && <p className="pad sub">"{query}"에 맞는 행사가 없어요.</p>}

        {ongoing.length > 0 && <h2 className="listhead">진행 중인 행사</h2>}
        {ongoing.map((e) => <RegCard key={e.eventId} e={e} joined={isJoined(e)} onJoin={join} me={me} />)}
        {upcoming.length > 0 && <h2 className="listhead">다가오는 행사</h2>}
        {upcoming.length > 0 && <p className="listsub" style={{ paddingTop: 0 }}>행사 전에 주변과 집 가는 길 식당을 미리 예약할 수 있어요.</p>}
        {upcoming.map((e) => <RegCard key={e.eventId} e={e} joined={isJoined(e)} onJoin={join} me={me} />)}
        {ended.length > 0 && <h2 className="listhead">끝난 행사</h2>}
        {ended.map((e) => <RegCard key={e.eventId} e={e} joined={isJoined(e)} onJoin={join} me={me} />)}

        {seoul.length > 0 && (
          <>
            <h2 className="listhead" style={{ marginTop: 12 }}>서울 행사</h2>
            <p className="listsub" style={{ paddingTop: 0 }}>{fitCount > 0 ? `내 취향에 맞는 ${fitCount}개를 먼저 보여 드려요. ` : ''}주변 맛집과 인파를 볼 수 있어요. 자리 맡기는 위의 행사에서 돼요.</p>
          </>
        )}
        {seoul.map((e, i) => (
          <article key={i} className="eventrow">
            {e.image ? <img src={e.image} alt="" className="eventimg" loading="lazy" /> : <span className="eventimg" />}
            <span className="stack" style={{ '--gap': '5px', flex: 1, minWidth: 0 }}>
              <span className="row" style={{ justifyContent: 'flex-start', gap: 6, flexWrap: 'wrap' }}>
                {fits(e) && <span className="badge taste">내 취향</span>}
                {e.big && <span className="badge sig">대형</span>}
                {e.ongoing && <span className="badge open">진행 중</span>}
                <span className="small sub">{e.category}</span>
              </span>
              <b className="clamp2" style={{ fontSize: 16 }}>{e.title}</b>
              <span className="meta"><IconPin size={14} />{e.place}{e.gu ? `, ${e.gu}` : ''}</span>
              <span className="small">{dateLabel(e)}{e.free ? ', 무료' : ''}</span>
              <span className="row" style={{ justifyContent: 'flex-start', gap: 8, marginTop: 2, flexWrap: 'wrap' }}>
                {isJoinedSeoul(e)
                  ? <span className="badge good">{e.ongoing ? '참가 중' : '고른 행사'}</span>
                  : <button className="mini soft" onClick={() => join({ type: 'seoul', title: e.title, place: e.place, lat: e.lat, lng: e.lng })}>{e.ongoing ? '이 행사에 왔어요' : '주변 미리 보기'}</button>}
                {e.ticketUrl && (
                  <a className="mini ticket" href={e.ticketUrl} target="_blank" rel="noopener noreferrer"><IconTicket size={15} />{e.free ? '신청·안내' : '예매하기'}</a>
                )}
              </span>
            </span>
          </article>
        ))}
        {seoul.length > 0 && <p className="pad small sub">출처: 서울시 문화행사 정보. 예매와 결제는 각 예매처 페이지에서 진행돼요.</p>}
      </main>
    </Phone>
  )
}
