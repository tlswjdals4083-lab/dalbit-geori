import { Circle, Tooltip } from 'react-leaflet'
import { citizen, usePoll } from '../api.js'
import { useEvent } from '../event.jsx'

/** 혼잡 단계별 색: 여유 초록, 보통 노랑, 약간 붐빔 주황, 붐빔 빨강 */
export const CONGEST = {
  1: { color: '#16A34A', label: '여유' },
  2: { color: '#CA8A04', label: '보통' },
  3: { color: '#EA580C', label: '약간 붐빔' },
  4: { color: '#DC2626', label: '붐빔' },
}

/** 참가한 행사장 주변(0~2정거장) 역 붐빔. 첫 화면 지도와 같은 자료(실시간 행사는 서울시 실시간 도시데이터, 시연은 예상) */
export function useCongestion() {
  const { ev } = useEvent()
  const [area] = usePoll(() => (ev ? citizen.get(`/events/${ev.eventId}/area`) : Promise.resolve(null)), 60000, [ev?.eventId])
  if (!area?.spots) return null
  const zones = area.spots.filter((s) => s.rank > 0 && (s.hop === 0 || s.stores > 0))
    .map((s) => ({ name: `${s.name}역`, lat: s.lat, lng: s.lng, radius: s.hop === 0 ? 420 : 300, rank: s.rank, level: s.level }))
  return { zones, source: area.spots[0]?.source }
}

/** 지도 위 혼잡 원. MapContainer 안에 넣는다. */
export function CongestionLayer({ zones, labels = false }) {
  if (!zones?.length) return null
  return zones.map((z) => {
    const c = CONGEST[z.rank] ?? CONGEST[2]
    return (
      <Circle key={z.name} center={[z.lat, z.lng]} radius={z.radius}
        pathOptions={{ color: c.color, weight: 1.5, fillColor: c.color, fillOpacity: z.rank >= 3 ? 0.32 : 0.2 }}>
        <Tooltip permanent={labels} direction="center" className="congtip">
          <b>{z.name}</b> {z.level}
        </Tooltip>
      </Circle>
    )
  })
}

/** 지도 아래 범례 한 줄 */
export function CongestionLegend({ data }) {
  if (!data?.zones?.length) return null
  return (
    <div className="conglegend">
      {[1, 2, 3, 4].map((r) => (
        <span key={r}><i style={{ background: CONGEST[r].color }} />{CONGEST[r].label}</span>
      ))}
      <span className="sub" style={{ marginLeft: 'auto' }}>{data.source}</span>
    </div>
  )
}
