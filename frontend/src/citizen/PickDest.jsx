import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { CircleMarker, MapContainer, TileLayer, Tooltip, useMap, useMapEvents } from 'react-leaflet'
import { FlyOnce, LocationNotice, MeMarker } from './Area.jsx'
import { CongestionLayer, CongestionLegend, useCongestion, useNearCrowd } from './Congestion.jsx'
import { SEOUL, distM } from './geo.js'
import { useMyLocation } from './location.js'
import { citizen } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconBack } from '../icons.jsx'
import { clock } from './parts.jsx'

/** 지도 높이가 바뀌거나 역을 고르면 그 역으로 옮긴다 */
function FollowPick({ picked }) {
  const map = useMap()
  useEffect(() => {
    const t = setTimeout(() => {
      map.invalidateSize()
      if (picked) map.flyTo([picked.lat, picked.lng], 15, { duration: 0.5 }) // 역 주변 가게 점이 보이게
    }, 320) // 지도 높이가 줄어드는 0.2초가 끝난 뒤에 가운데를 맞춘다
    return () => clearTimeout(t)
  }, [picked?.id]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

const NEAR_M = 2000 // 누른 곳에서 이 거리 안의 역만 점으로 보여 준다

function ClickCatcher({ onPick }) {
  useMapEvents({ click: (e) => onPick(e.latlng) })
  return null
}

// 집 방향 정하기: 역 검색 또는 지도에서 집 근처를 누르면 가장 가까운 역. 고르면 동선 두 가지를 바로 보여 주고, 정하면 첫 화면으로.
// 누른 좌표는 저장하지 않는다(R-21).
export default function PickDest() {
  const { ev, joined } = useEvent()
  // 등록 행사를 고르기 전에는 ev가 첫 행사(여의도) 기본값이라, 지도를 내 위치에 맞추고 그 행사 기준 동선·막차는 안 보인다
  const reg = joined?.type === 'registered'
  const loc = useMyLocation(null)
  const crowd = useNearCrowd(reg ? null : loc.pos)
  const nav = useNavigate()
  const [stations, setStations] = useState([])
  const [pin, setPin] = useState(null)
  const cong = useCongestion()
  const [picked, setPicked] = useState(null)
  const [routes, setRoutes] = useState(null)
  const [kind, setKind] = useState('recommended')
  useEffect(() => { if (routes && !routes.options.some((o) => o.kind === kind)) setKind(routes.options[0].kind) }, [routes]) // eslint-disable-line react-hooks/exhaustive-deps
  const [query, setQuery] = useState('')
  const [error, setError] = useState(null)
  const [nearStores, setNearStores] = useState([])

  useEffect(() => {
    if (ev) citizen.get(`/events/${ev.eventId}/stations`).then(setStations)
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    setRoutes(null)
    setNearStores([])
    if (picked && ev && reg) citizen.post(`/events/${ev.eventId}/routes`, { destinationStationId: picked.id }).then(setRoutes, () => setRoutes(null))
    // 고른 역 주변(600m)의 달빛거리 가게를 지도에 점으로
    if (picked) citizen.get(`/places/stores?lat=${picked.lat}&lng=${picked.lng}`)
      .then((l) => setNearStores(l.filter((s) => s.hop === 0)), () => setNearStores([]))
  }, [picked?.id]) // eslint-disable-line react-hooks/exhaustive-deps

  async function onMapPick(latlng) {
    setPin(latlng)
    setError(null)
    try {
      const r = await citizen.get(`/places/nearest-station?eventId=${ev.eventId}&lat=${latlng.lat}&lng=${latlng.lng}`)
      setPicked(r.primary.station)
    } catch (e) {
      setPicked(null)
      setError(e.message)
    }
  }

  async function confirm() {
    try {
      await citizen.post(`/events/${ev.eventId}/trips`, { destinationStationId: picked.id, routeKind: kind })
      nav('/home', { replace: true })
    } catch (e) {
      if (e.code === 'AGREEMENT_REQUIRED') nav('/consent')
      else setError(e.message)
    }
  }

  const focus = pin ?? picked
  const shown = focus ? stations.filter((s) => s.id === picked?.id || distM(focus, s) <= NEAR_M) : []
  const q = query.trim().replace(/역$/, '')
  const matches = q
    ? stations.filter((s) => s.name.includes(q)).sort((a, b) => (b.name.startsWith(q) - a.name.startsWith(q)) || a.name.length - b.name.length).slice(0, 8)
    : []

  return (
    <Phone tabs>
      <header className="topbar">
        <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
        <h1 style={{ fontSize: 18 }}>집 방향 정하기</h1>
        <span style={{ width: 40 }} />
      </header>
      <div style={{ padding: '12px 20px', position: 'relative' }}>
        <input className="field strong" type="search" placeholder="내릴 역 이름" aria-label="내릴 역 이름" value={query} onChange={(e) => setQuery(e.target.value)} />
        {q && stations.length > 0 && matches.length === 0 && (
          <div className="suggest"><p className="small sub" style={{ padding: '12px 14px' }}>"{q}"(으)로 찾은 역이 없어요. 서울 지하철역만 고를 수 있어요. 지도에서 집 근처를 누르면 가장 가까운 역을 골라 드려요.</p></div>
        )}
        {matches.length > 0 && (
          <div className="suggest">
            {matches.map((s) => (
              <button key={s.id} onClick={() => { setPicked(s); setPin(null); setQuery('') }}>
                <span className="dot" style={{ background: s.lineColor }} />{s.name}역 <span className="sub small">{s.line}</span>
              </button>
            ))}
          </div>
        )}
      </div>
      <div style={{ height: picked ? 220 : 380, transition: 'height .2s' }}>
        {ev && (
          <MapContainer center={reg ? [ev.venueLat, ev.venueLng] : [SEOUL.lat, SEOUL.lng]} zoom={11} style={{ height: '100%' }} scrollWheelZoom preferCanvas>
            <TileLayer attribution="&copy; OpenStreetMap" url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
            <CongestionLayer zones={reg ? cong?.zones : crowd} />
            {!reg && !picked && <FlyOnce to={loc.pos} zoom={13} />}
            {!reg && <MeMarker me={loc.pos} />}
            <ClickCatcher onPick={onMapPick} />
            <FollowPick picked={picked} />
            {shown.map((s) => (
              <CircleMarker key={s.id} center={[s.lat, s.lng]} radius={picked?.id === s.id ? 9 : s.estimated ? 3.5 : 6}
                pathOptions={{ color: s.lineColor, fillColor: picked?.id === s.id ? '#C2410C' : '#fff', fillOpacity: 1, weight: s.estimated && picked?.id !== s.id ? 2 : 3 }}
                eventHandlers={{ click: (e) => { e.originalEvent.stopPropagation(); setPin(null); setPicked(s) } }}>
                <Tooltip>{s.name}</Tooltip>
              </CircleMarker>
            ))}
            {nearStores.map((s) => (
              <CircleMarker key={'s' + s.storeId} center={[s.lat, s.lng]} radius={6}
                pathOptions={{ color: '#fff', weight: 2, fillColor: '#C2410C', fillOpacity: 1 }}>
                <Tooltip>{s.name}, {s.category}</Tooltip>
              </CircleMarker>
            ))}
            {pin && <CircleMarker center={pin} radius={5} pathOptions={{ color: '#1A1C23', fillColor: '#1A1C23', fillOpacity: 1 }} />}
            {reg && <CircleMarker center={[ev.venueLat, ev.venueLng]} radius={8} pathOptions={{ color: '#C2410C', fillColor: '#FDBA74', fillOpacity: 1 }}>
              <Tooltip permanent direction="top">{ev.venue}</Tooltip>
            </CircleMarker>}
          </MapContainer>
        )}
      </div>
      <main className="pad stack" style={{ '--gap': '12px' }}>
        {!reg && <CongestionLegend data={{ zones: crowd, source: '내 주변, 서울시 실시간 도시데이터' }} />}
        {!reg && <LocationNotice status={loc.status} accuracy={loc.accuracy} onRetry={loc.retry} />}
        {!reg && <p className="note">자리 맡기 되는 행사를 먼저 고르면, 행사장에서 집까지 가는 동선과 막차를 보여 드려요.</p>}
        {!picked && <p className="small sub">{error ?? '지도에서 집 근처를 누르면 주변 역이 떠요. 누른 위치는 저장하지 않아요.'}</p>}
        {picked && (
          <>
            <div className="row">
              <span style={{ fontSize: 22, fontWeight: 700 }}>{picked.name}역</span>
              {reg && <span className="stack" style={{ '--gap': '0', alignItems: 'flex-end' }}>
                <span className="small sub">{picked.estimated ? '막차 (어림)' : '막차'}</span>
                <b className="tarp" style={{ fontSize: 20 }}>{clock(picked.lastTrain)}</b>
              </span>}
            </div>
            <p className="small" style={{ margin: 0 }}>
              {nearStores.length > 0
                ? <><span className="dot" style={{ background: '#C2410C' }} />{picked.name}역 근처 달빛거리 가게 {nearStores.length}곳: {nearStores.map((s) => s.name).join(', ')}</>
                : <span className="sub">{picked.name}역 근처에는 아직 달빛거리 가게가 없어요</span>}
            </p>
            {routes && (
              <div className="routechips">
                {routes.options.map((o) => (
                  <button key={o.kind} className={'routechip' + (kind === o.kind ? ' on' : '')} aria-pressed={kind === o.kind} onClick={() => setKind(o.kind)}>
                    <span className="small sub">{o.title}</span>
                    <b style={{ fontSize: 18 }}>{o.totalMin}분</b>
                    <span className="small">{o.board?.name}역에서 타요{o.board?.congest ? `, 지금 ${o.board.congest}` : ''}</span>
                    {o.legs?.[1]?.label && <span className="small sub">{o.legs[1].label}</span>}
                    {o.note && <span className="small tarp">{o.note}</span>}
                  </button>
                ))}
              </div>
            )}
            {reg && (picked.lastTrainReal
              ? <p className="small sub">{ev.originStation?.name ?? '행사장'}역에서 {clock(picked.lastTrain)}에 타면 {picked.name}역에 {clock(picked.lastTrainArrive)} 도착해요. 갈아타는 시간까지 맞춘 서울시 역 시간표 기준이에요.</p>
              : picked.estimated && <p className="small sub">이 역은 시간표 자료가 없어 막차를 노선과 갈아타는 횟수로 어림했어요. 역에 붙은 시간표를 한 번 더 확인해 주세요.</p>)}
          </>
        )}
      </main>
      <footer className="foot">
        {reg
          ? <button className="btn" disabled={!picked} onClick={confirm}>{picked ? `${picked.name}역으로 정하기` : '역을 골라 주세요'}</button>
          : <button className="btn" onClick={() => nav('/events')}>행사 고르러 가기</button>}
      </footer>
    </Phone>
  )
}
