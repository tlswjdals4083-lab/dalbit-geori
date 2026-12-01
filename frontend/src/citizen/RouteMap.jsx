import { useEffect, useState } from 'react'
import { CircleMarker, MapContainer, Polyline, TileLayer, Tooltip, useMap } from 'react-leaflet'
import { citizen } from '../api.js'
import { CongestionLayer, CongestionLegend, useCongestion } from './Congestion.jsx'

/** 내가 고른 집 방향과 동선(없으면 null) */
export function useTrip(ev) {
  const [trip, setTrip] = useState(undefined)
  useEffect(() => {
    if (ev) citizen.get(`/events/${ev.eventId}/trips/me`).then(setTrip, () => setTrip(null))
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps
  return trip
}

/** 가게 위치와 가장 가까운 역(경로 계산용). 한 번만 불러온다. */
export function useStoreGeo(ev, storeId) {
  const [geo, setGeo] = useState(null)
  useEffect(() => {
    if (ev && storeId) citizen.get(`/events/${ev.eventId}/stores/${storeId}`).then((s) => setGeo({ name: s.name, lat: s.lat, lng: s.lng, station: s.station, midway: s.midway }), () => setGeo(null))
  }, [ev?.eventId, storeId]) // eslint-disable-line react-hooks/exhaustive-deps
  return geo
}

/** 두 좌표 사이 거리(m) */
export function meters(a, b) {
  const r = 6371000, t = Math.PI / 180
  const dLat = (b.lat - a.lat) * t, dLng = (b.lng - a.lng) * t
  const x = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * t) * Math.cos(b.lat * t) * Math.sin(dLng / 2) ** 2
  return 2 * r * Math.asin(Math.sqrt(x))
}

/** 걸어서 몇 분: 직선 거리에 골목 굽이 1.3배, 분당 67m */
export const walkMin = (m) => Math.max(1, Math.ceil((m * 1.3) / 67))

/**
 * 현위치. GPS는 https에서만 되므로 http(같은 Wi-Fi 시연)에서는 행사장을 출발점으로 쓴다.
 * 위치는 이 휴대폰 안에서만 쓰고 서버로 보내지 않는다.
 */
export function useMyPosition(fallback) {
  const [pos, setPos] = useState(null)
  useEffect(() => {
    if (!window.isSecureContext || !navigator.geolocation) return
    const id = navigator.geolocation.watchPosition(
      (p) => setPos({ lat: p.coords.latitude, lng: p.coords.longitude }),
      () => setPos(null),
      { enableHighAccuracy: true, maximumAge: 15000, timeout: 10000 },
    )
    return () => navigator.geolocation.clearWatch(id)
  }, [])
  return pos ? { ...pos, label: '현위치', live: true } : fallback ? { ...fallback, label: '행사장', live: false } : null
}

/**
 * 가는 길 구간. 고른 동선(추천: 덜 붐비는 역까지 걸어서, 가장 빠른: 가장 가까운 역)에 맞춰
 * 행사장 근처 가게: 출발 → 가게 → 타는 역 → 내리는 역
 * 내리는 역 근처 가게: 출발 → 타는 역 → 내리는 역 → 가게
 * 집 가는 길 중간 역 가게: 출발 → 타는 역 → 중간 역 → 가게 → 중간 역 → 내리는 역
 */
export function buildRoute({ start, store, ev, trip }) {
  if (!start || !store) return { legs: [], toStoreMin: null }
  const s = { lat: store.lat, lng: store.lng, name: store.name }
  if (!trip || !ev?.originStation) {
    const m = meters(start, s)
    return { legs: [{ mode: 'walk', from: start, to: s, min: walkMin(m), toStore: true }], toStoreMin: walkMin(m) }
  }
  const board = trip.board ?? (trip.routeKind === 'fastest' ? ev.originStation : ev.calmBoard)
  const dest = { ...trip.destination }
  const nearHome = store.station?.name === dest.name
  if (store.midway && store.station && !nearHome) {
    const mid = store.station
    const legs = [
      { mode: 'walk', from: start, to: board, min: walkMin(meters(start, board)), toStore: true },
      { mode: 'subway', from: board, to: mid, color: dest.lineColor, toStore: true },
      { mode: 'walk', from: mid, to: s, min: walkMin(meters(mid, s)), toStore: true },
      { mode: 'walk', from: s, to: mid, min: walkMin(meters(s, mid)), toStore: false },
      { mode: 'subway', from: mid, to: dest, color: dest.lineColor, toStore: false },
    ]
    return { legs, toStoreMin: null, board, dest, nearHome: false, midway: mid }
  }
  const legs = nearHome
    ? [
        { mode: 'walk', from: start, to: board, min: walkMin(meters(start, board)), toStore: true },
        { mode: 'subway', from: board, to: dest, color: dest.lineColor, toStore: true },
        { mode: 'walk', from: dest, to: s, min: walkMin(meters(dest, s)), toStore: true },
      ]
    : [
        { mode: 'walk', from: start, to: s, min: walkMin(meters(start, s)), toStore: true },
        { mode: 'walk', from: s, to: board, min: walkMin(meters(s, board)), toStore: false },
        { mode: 'subway', from: board, to: dest, color: dest.lineColor, toStore: false },
      ]
  const toStoreMin = nearHome ? null : legs[0].min
  return { legs, toStoreMin, board, dest, nearHome }
}

/**
 * buildRoute 결과에 실제 걷는 길(서버의 보행 경로)을 붙인다. 고정 지점끼리만 묻고,
 * 출발점이 휴대폰 현위치면 그 구간은 위치를 보내지 않으려고 직선으로 둔다.
 */
export function useRoute(args) {
  const base = buildRoute(args)
  const [paths, setPaths] = useState({})
  const pt = (p) => `${p.lat.toFixed(5)},${p.lng.toFixed(5)}`
  const keys = base.legs.map((l) => {
    if (l.mode === 'walk') return l.from.live ? null : `walk|${pt(l.from)}>${pt(l.to)}`
    return `subway|${l.from.name}@${pt(l.from)}>${l.to.name}@${pt(l.to)}`
  })
  useEffect(() => {
    keys.forEach((k) => {
      if (!k || paths[k]) return
      const [kind, rest] = k.split('|')
      const [a, b] = rest.split('>')
      const url = kind === 'walk'
        ? (() => { const [x, y] = [a, b].map((v) => v.split(',')); return `/route/walk?fromLat=${x[0]}&fromLng=${x[1]}&toLat=${y[0]}&toLng=${y[1]}` })()
        : (() => {
            const [[fn, fp], [tn, tp]] = [a, b].map((v) => v.split('@'))
            const [f, t] = [fp, tp].map((v) => v.split(','))
            return `/route/subway?from=${encodeURIComponent(fn)}&fromLat=${f[0]}&fromLng=${f[1]}&to=${encodeURIComponent(tn)}&toLat=${t[0]}&toLng=${t[1]}`
          })()
      citizen.get(url).then((r) => setPaths((p) => ({ ...p, [k]: r })), () => {})
    })
  }, [keys.join('|')]) // eslint-disable-line react-hooks/exhaustive-deps
  const legs = base.legs.map((l, i) => {
    const p = keys[i] && paths[keys[i]]
    if (!p) return l
    if (l.mode === 'walk') return { ...l, path: p.points.map(([lat, lng]) => ({ lat, lng })), min: p.minutes, source: p.source }
    return { ...l, segments: p.segments.map((s) => ({ ...s, path: s.points.map(([lat, lng]) => ({ lat, lng })) })), stops: p.stops, transfers: p.transfers, subwaySource: p.source }
  })
  const toStoreMin = base.toStoreMin == null ? null : legs[0].min
  const source = legs.find((l) => l.source)?.source
  return { ...base, legs, toStoreMin, source }
}

function Fit({ points }) {
  const map = useMap()
  const key = points.map((p) => `${p.lat.toFixed(4)},${p.lng.toFixed(4)}`).join('|')
  useEffect(() => {
    if (points.length > 1) map.fitBounds(points.map((p) => [p.lat, p.lng]), { paddingTopLeft: [28, 40], paddingBottomRight: [28, 44], maxZoom: 16 })
    else if (points.length === 1) map.setView([points[0].lat, points[0].lng], 16)
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

/** 가는 길 지도: 걷는 구간은 점선, 지하철은 노선 색 실선. 가게까지 가는 구간은 진하게. */
export default function RouteMap({ route, start, store, height = 200, interactive = true }) {
  const cong = useCongestion()
  const [whole, setWhole] = useState(false)
  if (!store) return null
  const points = [start, ...route.legs.flatMap((l) => (l.segments ? l.segments.flatMap((sg) => sg.path) : l.path ?? [l.from, l.to])), store].filter(Boolean)
  const hasSubway = route.legs.some((l) => l.mode === 'subway')
  // 지하철 구간은 너무 길면 화면이 서울 전체로 넓어지므로, 화면 맞춤에서는 가게까지 가는 구간과 타는 역만 쓴다
  const fitPoints = [start, store, ...route.legs.filter((l) => l.toStore && l.mode === 'walk').flatMap((l) => l.path ?? [l.from, l.to]), route.board].filter(Boolean)
  return (
    <div className="stack" style={{ '--gap': '6px' }}>
    <div style={{ height, borderRadius: 12, overflow: 'hidden', position: 'relative' }}>
      <MapContainer center={[store.lat, store.lng]} zoom={15} style={{ height: '100%' }} zoomControl={false} attributionControl={false}
        dragging={interactive} scrollWheelZoom={false} doubleClickZoom={interactive} touchZoom={interactive}>
        <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
        <Fit points={whole || !fitPoints.length ? points : fitPoints} />
        <CongestionLayer zones={cong?.zones} />
        {/* 지하철은 굵은 노선색 띠(흰 테두리)로 먼저 깔고, 걷는 길은 그 위에 남색 점선으로 얹어 겹쳐도 둘 다 보이게 한다 */}
        {route.legs.flatMap((l, i) => {
          if (l.mode !== 'subway') return []
          const segs = l.segments ?? [{ path: [l.from, l.to], color: l.color, line: '', stations: [l.from.name, l.to.name], guess: true }]
          return segs.flatMap((sg, j) => [
            <Polyline key={`s${i}-${j}-c`} positions={sg.path.map((p) => [p.lat, p.lng])}
              pathOptions={{ color: '#fff', weight: 7, lineJoin: 'round', lineCap: 'round', opacity: 0.95, interactive: false }} />,
            <Polyline key={`s${i}-${j}`} positions={sg.path.map((p) => [p.lat, p.lng])}
              pathOptions={{ color: sg.color ?? l.color ?? '#996CAC', weight: 4.5, lineJoin: 'round', lineCap: 'round', opacity: sg.guess ? 0.45 : 0.9 }}>
              {sg.line && <Tooltip sticky>{sg.line} {sg.stations[0]} → {sg.stations[sg.stations.length - 1]}</Tooltip>}
            </Polyline>,
          ])
        })}
        {route.legs.flatMap((l, i) => l.mode !== 'walk' ? [] : [
          <Polyline key={`w${i}-c`} positions={(l.path ?? [l.from, l.to]).map((p) => [p.lat, p.lng])}
            pathOptions={{ color: '#fff', weight: 5, lineCap: 'round', lineJoin: 'round', dashArray: '0.1 8', opacity: l.toStore ? 0.9 : 0.6, interactive: false }} />,
          <Polyline key={`w${i}`} positions={(l.path ?? [l.from, l.to]).map((p) => [p.lat, p.lng])}
            pathOptions={{ color: '#1B2140', weight: 3.5, lineCap: 'round', lineJoin: 'round', dashArray: '0.1 8', opacity: l.toStore ? 1 : 0.55 }} />,
        ])}
        {route.legs.flatMap((l) => (l.segments ?? []).slice(1).map((sg) => (
          <CircleMarker key={'t' + sg.stations[0]} center={[sg.path[0].lat, sg.path[0].lng]} radius={6} pathOptions={{ color: '#1B2140', fillColor: '#fff', fillOpacity: 1, weight: 2 }}>
            <Tooltip direction="top" offset={[0, -6]}>{sg.stations[0]} 환승</Tooltip>
          </CircleMarker>
        )))}
        {route.dest && (
          <CircleMarker center={[route.dest.lat, route.dest.lng]} radius={6} pathOptions={{ color: route.dest.lineColor ?? '#1B2140', fillColor: '#fff', fillOpacity: 1, weight: 3 }}>
            <Tooltip direction="top" offset={[0, -6]}>{route.dest.name} 하차</Tooltip>
          </CircleMarker>
        )}
        {route.board && (
          <CircleMarker center={[route.board.lat, route.board.lng]} radius={7} pathOptions={{ color: '#1B2140', fillColor: '#fff', fillOpacity: 1, weight: 3 }}>
            <Tooltip permanent direction="bottom" offset={[0, 8]}>{route.board.name} 탑승</Tooltip>
          </CircleMarker>
        )}
        {start && (
          <CircleMarker center={[start.lat, start.lng]} radius={8} pathOptions={{ color: '#fff', fillColor: '#2563EB', fillOpacity: 1, weight: 3 }}>
            <Tooltip permanent direction="top" offset={[0, -8]}>{start.label}</Tooltip>
          </CircleMarker>
        )}
        <CircleMarker center={[store.lat, store.lng]} radius={10} pathOptions={{ color: '#fff', fillColor: '#C2410C', fillOpacity: 1, weight: 3 }}>
          <Tooltip permanent direction="bottom" offset={[0, 10]}>{store.name}</Tooltip>
        </CircleMarker>
      </MapContainer>
      {hasSubway && (
        <button type="button" className="mapbtn" onClick={() => setWhole((w) => !w)}>{whole ? '가게 주변' : '전체 경로'}</button>
      )}
    </div>
    <div className="routelegend">
      <span><i className="walkdot" />걷기</span>
      {hasSubway && <span><i className="subbar" style={{ background: route.dest?.lineColor ?? '#996CAC' }} />지하철</span>}
    </div>
    <CongestionLegend data={cong} />
    </div>
  )
}

/** 지도 아래 한 줄 요약 */
export function RouteSummary({ route, start }) {
  if (!route.legs.length) return null
  const kind = route.board ? `${route.board.name}역에서 ${route.dest?.name}역 방향` : null
  const subway = route.legs.find((l) => l.mode === 'subway' && l.subwaySource && l.subwaySource !== '직선 추정')
  return (
    <div className="routesum">
      {route.toStoreMin != null && (
        <b>{start?.label}에서 걸어서 {route.toStoreMin}분</b>
      )}
      {route.nearHome && <b>{route.board?.name}역에서 타고 {route.dest?.name}역에서 내려 걸어서 {route.legs[2].min}분</b>}
      {route.midway && <b>{route.board?.name}역에서 타고 가다 {route.midway.name}역에서 내려 걸어서 {route.legs[2].min}분</b>}
      {route.midway && <span>다 드시고 {route.midway.name}역에서 다시 타면 지하철 기본요금이 한 번 더 들어요</span>}
      {kind && !route.nearHome && !route.midway && <span>나올 때 {kind}, 역까지 걸어서 {route.legs[1].min}분</span>}
      {start && !start.live && <span className="sub">위치 권한이 없어 행사장 기준이에요</span>}
      {subway?.segments && (
        <span>지하철 {subway.segments.map((s) => s.line).join(' → ')}, {subway.stops}정거장{subway.transfers ? `, ${subway.segments.slice(1).map((s) => s.stations[0]).join('·')}에서 환승` : ''}</span>
      )}
      {route.source && route.source !== '직선 추정' && <span className="sub">걷는 길: {route.source} 보행 경로</span>}
    </div>
  )
}
