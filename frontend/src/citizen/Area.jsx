import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Circle, CircleMarker, MapContainer, Polyline, TileLayer, Tooltip, useMap } from 'react-leaflet'
import { citizen } from '../api.js'
import { CONGEST } from './Congestion.jsx'
import { FAR_M, distM } from './geo.js'

// 행사장 주변(0~2정거장) 역마다 인파 원, 그리고 "지금 나가면" 카드.
// 목적: "행사장 바로 앞은 붐비니 두 정거장 더 가서 놀자"를 고를 수 있게 한다.

/**
 * 내 위치(휴대폰 안에서만 쓰고 서버로 보내지 않음)가 잡히면 그리로 옮긴다.
 * 사용자가 지도를 직접 옮기기 전에는 더 정확한 좌표가 들어올 때 다시 중심을 맞춘다.
 */
export function FlyOnce({ to, zoom }) {
  const map = useMap()
  const userMoved = useRef(false)
  const last = useRef(null)

  useEffect(() => {
    const onMove = () => { userMoved.current = true }
    map.on('dragstart', onMove)
    map.on('zoomstart', onMove)
    return () => {
      map.off('dragstart', onMove)
      map.off('zoomstart', onMove)
    }
  }, [map])

  useEffect(() => {
    if (!to || userMoved.current) return
    const prev = last.current
    const improved = !prev
      || (to.accuracy != null && (prev.accuracy == null || to.accuracy < prev.accuracy * 0.6))
      || distM(prev, to) > 150
    if (!improved) return
    last.current = { lat: to.lat, lng: to.lng, accuracy: to.accuracy ?? null }
    map.setView([to.lat, to.lng], zoom ?? map.getZoom(), { animate: false })
    userMoved.current = false // 방금 확대는 손님이 한 게 아니다(더 정확한 위치가 오면 다시 맞춘다)
  }, [to, map, zoom])
  return null
}

/** 지도 인스턴스 참조 연결 + 수동 "내 위치" 버튼용 */
export function MapRef({ mapRef }) {
  const map = useMap()
  useEffect(() => {
    mapRef.current = map
    return () => { mapRef.current = null }
  }, [map, mapRef])
  return null
}

export function MeMarker({ me }) {
  if (!me) return null
  const acc = me.accuracy && me.accuracy > 150 ? Math.min(me.accuracy, 1200) : 0
  return (
    <>
      {acc > 0 && (
        <Circle center={[me.lat, me.lng]} radius={acc} pathOptions={{ color: '#2563EB', weight: 1, fillColor: '#2563EB', fillOpacity: 0.1, interactive: false }} />
      )}
      <CircleMarker center={[me.lat, me.lng]} radius={7} pathOptions={{ color: '#fff', weight: 3, fillColor: '#2563EB', fillOpacity: 1 }}>
        <Tooltip permanent direction="bottom" offset={[0, 6]}>내 위치</Tooltip>
      </CircleMarker>
    </>
  )
}

/** 위치 권한/비HTTPS/대략적 위치 안내(지도 아래 1줄) */
export function LocationNotice({ status, accuracy, onRetry }) {
  let msg = null
  let canRetry = true
  if (status === 'denied') msg = '위치 권한이 꺼져 있어 내 위치를 찾을 수 없어요. 브라우저 설정에서 허용해 주세요.'
  else if (status === 'insecure') { msg = 'https 주소나 localhost에서 열어야 내 위치를 찾을 수 있어요.'; canRetry = false }
  else if (status === 'timeout' || status === 'unavailable') msg = '현재 위치를 찾지 못했어요.'
  else if (status === 'ok' && accuracy >= 1000) msg = `PC·Wi-Fi 환경이라 내 위치가 실제와 약 ${Math.max(1, Math.round(accuracy / 100) / 10)}km쯤 다를 수 있어요.`
  if (!msg) return null
  return (
    <div className="locnote">
      <span className="small sub">{msg}</span>
      {canRetry && onRetry && <button type="button" className="linkbtn small" onClick={onRetry}>다시 찾기</button>}
    </div>
  )
}

export const hopLabel = (hop) => (hop === 0 ? '행사장 앞' : `${hop}정거장`)
const NONE = { color: '#9CA3AF', label: '자료 없음' }

/** 지도에 그릴 역: 행사장 앞 역, 그리고 가게가 있는 역 */
export const mapSpots = (spots) => (spots ?? []).filter((s) => s.hop === 0 || s.stores > 0)

/** 1~2정거장 역 중 가장 덜 붐비는(가게가 있는) 역 */
export function calmest(spots) {
  return mapSpots(spots).filter((s) => s.hop > 0 && s.rank > 0).sort((a, b) => a.rank - b.rank || a.hop - b.hop)[0]
}

/** 집 가는 길 지하철 노선(타는 역 → 내리는 역). 집 방향을 안 정했으면 null */
export function useHomeLine(ev, trip) {
  const [line, setLine] = useState(null)
  const board = trip && (trip.board ?? (trip.routeKind === 'fastest' ? ev?.originStation : ev?.calmBoard))
  const dest = trip?.destination
  const key = board && dest ? `${board.name}>${dest.name}` : null
  useEffect(() => {
    if (!key) { setLine(null); return }
    const q = `from=${encodeURIComponent(board.name)}&fromLat=${board.lat}&fromLng=${board.lng}&to=${encodeURIComponent(dest.name)}&toLat=${dest.lat}&toLng=${dest.lng}`
    citizen.get(`/route/subway?${q}`).then((r) => setLine({ board, dest, color: dest.lineColor,
      segments: r.segments.map((s) => ({ color: s.color, path: s.points })) }), () => setLine(null))
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  return line
}

/** 노선 전체가 보이게 맞춘다(처음 한 번, 노선이 바뀔 때만) */
function FitLine({ line, extra }) {
  const map = useMap()
  const pts = [...(line?.segments.flatMap((s) => s.path) ?? []), ...extra]
  const key = line ? `${line.board.name}>${line.dest.name}|${extra.length}` : ''
  useEffect(() => {
    map.invalidateSize() // 집 방향을 정하면 지도가 커져서 크기를 다시 잰다
    if (pts.length > 1) map.fitBounds(pts, { paddingTopLeft: [24, 40], paddingBottomRight: [24, 28], maxZoom: 15 })
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

/** 가게 점: 한 번 누르면 이름, 이름이 뜬 점을 한 번 더 누르면 가게 화면 */
function StoreDots({ stores }) {
  const [picked, setPicked] = useState(null)
  const nav = useNavigate()
  return stores.filter((s) => s.lat && s.lng).map((s) => {
    const on = picked === s.storeId
    const go = s.status !== 'info' // 목록과 같이: 행사 전(미리 예약) 가게도 상세에서 날짜 예약을 본다
    const open = () => (on && go ? nav(`/store/${s.storeId}`) : setPicked(s.storeId))
    return (
      <CircleMarker key={s.storeId} center={[s.lat, s.lng]} radius={on ? 8 : 5}
        pathOptions={{ color: '#fff', weight: 1.5, fillColor: s.status === 'queue' ? '#8A8F9C' : '#C2410C', fillOpacity: 1 }}
        eventHandlers={{ click: open }}>
        {on && (
          <Tooltip permanent interactive direction="top" offset={[0, -8]} className="dottip" eventHandlers={{ click: open }}>
            {s.name}{go ? ' ›' : ''}
          </Tooltip>
        )}
      </CircleMarker>
    )
  })
}

export function AreaMap({ center, venueName, area, me, loc, height = 210, line = null, stores = null }) {
  const mapRef = useRef(null)
  // 지도 기준점은 내 위치. 행사장에서 멀면(3km 넘게) 행사장 주변을 먼저 보여 준다
  const meNear = me && distM(me, { lat: center[0], lng: center[1] }) < FAR_M
  const spots = mapSpots(area?.spots)
  const venue = area?.spots?.find((s) => s.hop === 0)
  const calm = calmest(area?.spots)
  const onLocate = () => {
    if (me && mapRef.current) mapRef.current.setView([me.lat, me.lng], Math.max(mapRef.current.getZoom(), 14))
    loc?.retry?.()
  }
  return (
    <section className="stack" style={{ '--gap': '6px' }}>
      <div className="row">
        <b style={{ fontSize: 15 }}>{line ? `${line.dest.name}역 가는 길과 가게` : '행사장 주변 인파'}</b>
        {spots[0] && <span className="small sub">{spots[0].source}</span>}
      </div>
      <div style={{ height, borderRadius: 12, overflow: 'hidden', position: 'relative' }}>
        <MapContainer key={`${center[0]},${center[1]}`} center={center} zoom={13} zoomSnap={0.5} style={{ height: '100%' }}
          zoomControl={false} attributionControl={false} scrollWheelZoom={false}>
          <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
          <MapRef mapRef={mapRef} />
          {spots.map((s) => {
            const c = CONGEST[s.rank] ?? NONE
            return (
              <Circle key={s.name} center={[s.lat, s.lng]} radius={s.hop === 0 ? 420 : 300}
                pathOptions={{ color: c.color, weight: 1.5, fillColor: c.color, fillOpacity: s.rank >= 3 ? 0.34 : 0.2 }}>
                <Tooltip direction="center" className="congtip">
                  <b>{s.name}</b> {hopLabel(s.hop)}{s.level ? `, ${s.level}` : ''}{s.waitMin > 0 ? `, 역 대기 약 ${s.waitMin}분` : ''}{s.stores ? `, 가게 ${s.stores}곳` : ''}
                </Tooltip>
              </Circle>
            )
          })}
          <CircleMarker center={center} radius={7} pathOptions={{ color: '#fff', fillColor: '#1B2140', fillOpacity: 1, weight: 3 }}>
            <Tooltip permanent direction="top" offset={[0, -6]}>{venueName}</Tooltip>
          </CircleMarker>
          {line?.segments.map((sg, i) => [
            <Polyline key={`lc${i}`} positions={sg.path} pathOptions={{ color: '#fff', weight: 7, opacity: 0.9, interactive: false }} />,
            <Polyline key={`l${i}`} positions={sg.path} pathOptions={{ color: sg.color ?? line.color ?? '#996CAC', weight: 4.5, opacity: 0.9, interactive: false }} />,
          ])}
          {line && (
            <CircleMarker center={[line.dest.lat, line.dest.lng]} radius={6} pathOptions={{ color: line.color ?? '#1B2140', fillColor: '#fff', fillOpacity: 1, weight: 3 }}>
              <Tooltip permanent direction="bottom" offset={[0, 6]}>{line.dest.name}</Tooltip>
            </CircleMarker>
          )}
          {stores && <StoreDots stores={stores} />}
          <MeMarker me={me} />
          {line ? <FitLine line={line} extra={[center, ...(stores ?? []).filter((s) => s.lat).map((s) => [s.lat, s.lng])]} /> : meNear && <FlyOnce to={me} />}
        </MapContainer>
        {(me || loc?.retry) && (
          <button type="button" className="mapbtn maplocbtn" onClick={onLocate}>{me ? '내 위치' : '위치 찾기'}</button>
        )}
      </div>
      {loc && <LocationNotice status={loc.status} accuracy={loc.accuracy} onRetry={loc.retry} />}
      {stores?.length > 0 && <span className="small sub">주황 점은 가게(회색은 웨이팅 중)예요. 점을 누르면 이름이, 한 번 더 누르면 가게 화면이 열려요.</span>}
      <div className="conglegend">
        {[1, 2, 3, 4].map((r) => <span key={r}><i style={{ background: CONGEST[r].color }} />{CONGEST[r].label}</span>)}
      </div>
      {venue?.rank >= 3 && calm && calm.rank < venue.rank && (
        <p className="note warm" style={{ margin: 0 }}>
          행사장 앞 {venue.name}역은 지금 {venue.level}이에요. {calm.name}역({hopLabel(calm.hop)})은 {calm.level}이고 가게가 {calm.stores}곳 있어요.
        </p>
      )}
      {!(venue?.rank >= 3) && calm && (
        <span className="small sub">{calm.name}역({hopLabel(calm.hop)})은 지금 {calm.level}이에요. 원을 누르면 가게 수를 볼 수 있어요.</span>
      )}
    </section>
  )
}

/** 지금 나가면: 나가는 시각별 행사장 앞 역 대기 어림. 지금 칸을 강조한다. */
export function LeaveCard({ area }) {
  const slots = area?.leave ?? []
  if (!slots.length) return null
  const now = slots.find((s) => s.now) ?? slots[0]
  const end = slots.find((s) => s.offsetMin === 0)
  const max = Math.max(...slots.map((s) => s.waitMin), 1)
  return (
    <section className="leavecard" aria-label="나가는 시각별 역 붐빔">
      <b style={{ fontSize: 15 }}>지금 나가면</b>
      <p style={{ margin: '4px 0 10px', fontSize: 15 }}>
        {now.offsetMin < 0
          ? <>지금 나가면 {area.venueStation}역 대기 약 <b className="tarp">{now.waitMin}분</b>, 끝나고 나가면 약 <b>{end?.waitMin}분</b>이에요.</>
          : <>지금 {area.venueStation}역 대기는 약 <b className="tarp">{now.waitMin}분</b>이에요. 1~2정거장 가게에서 쉬었다 가면 덜 기다려요.</>}
      </p>
      <div className="leavebars">
        {slots.map((s) => {
          const c = CONGEST[s.rank] ?? CONGEST[2]
          return (
            <div key={s.at} className={'leavebar' + (s.now ? ' now' : '')}>
              <span className="small">{s.waitMin}분</span>
              <i style={{ height: `${Math.max(6, (s.waitMin / max) * 56)}px`, background: c.color }} />
              <span className="small sub">{s.offsetMin === 0 ? '종료' : s.at}</span>
            </div>
          )
        })}
      </div>
      <span className="small sub" style={{ display: 'block', marginTop: 8 }}>{area.leaveNote}</span>
    </section>
  )
}

/** 가게 목록을 역별로 묶는다(이미 정렬된 순서 유지) */
export function groupByStop(list) {
  const out = []
  list.forEach((s) => {
    const g = out.find((x) => x.stop === s.stop)
    if (g) g.items.push(s)
    else out.push({ stop: s.stop, hop: s.hop, along: s.along, items: [s] })
  })
  return out
}
