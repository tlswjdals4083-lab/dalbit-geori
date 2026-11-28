import { useEffect, useRef } from 'react'
import { Circle, CircleMarker, MapContainer, TileLayer, Tooltip, useMap } from 'react-leaflet'
import { CONGEST } from './Congestion.jsx'

// 행사장 주변(0~2정거장) 역마다 인파 원, 그리고 "지금 나가면" 카드.
// 목적: "행사장 바로 앞은 붐비니 두 정거장 더 가서 놀자"를 고를 수 있게 한다.

/** 서울 범위의 간이 거리(m) */
export const distM = (a, b) => Math.hypot((b.lng - a.lng) * 88200, (b.lat - a.lat) * 111000)

/** 내 위치(휴대폰 안에서만 쓰고 서버로 보내지 않음)가 처음 잡히면 한 번만 그리로 옮긴다 */
export function FlyOnce({ to, zoom }) {
  const map = useMap()
  const done = useRef(false)
  useEffect(() => {
    if (!to || done.current) return
    done.current = true
    map.setView([to.lat, to.lng], zoom ?? map.getZoom())
  }, [to, map, zoom])
  return null
}

export function MeMarker({ me }) {
  if (!me) return null
  return (
    <CircleMarker center={[me.lat, me.lng]} radius={7} pathOptions={{ color: '#fff', weight: 3, fillColor: '#2563EB', fillOpacity: 1 }}>
      <Tooltip permanent direction="bottom" offset={[0, 6]}>내 위치</Tooltip>
    </CircleMarker>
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

export function AreaMap({ center, venueName, area, me, height = 210 }) {
  // 지도 기준점은 내 위치. 행사장에서 너무 멀면(8km 넘게) 행사장 주변을 먼저 보여 준다
  const meNear = me && distM(me, { lat: center[0], lng: center[1] }) < 8000
  const spots = mapSpots(area?.spots)
  const venue = area?.spots?.find((s) => s.hop === 0)
  const calm = calmest(area?.spots)
  return (
    <section className="stack" style={{ '--gap': '6px' }}>
      <div className="row">
        <b style={{ fontSize: 15 }}>행사장 주변 인파</b>
        {spots[0] && <span className="small sub">{spots[0].source}</span>}
      </div>
      <div style={{ height, borderRadius: 12, overflow: 'hidden' }}>
        <MapContainer key={`${center[0]},${center[1]}`} center={center} zoom={13} zoomSnap={0.5} style={{ height: '100%' }}
          zoomControl={false} attributionControl={false} scrollWheelZoom={false}>
          <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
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
          <MeMarker me={me} />
          {meNear && <FlyOnce to={me} />}
        </MapContainer>
      </div>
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
