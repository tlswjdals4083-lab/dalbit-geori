import { Circle, CircleMarker, MapContainer, TileLayer, Tooltip } from 'react-leaflet'
import { citizen, usePoll } from '../api.js'

/** 혼잡 단계별 색: 여유 초록, 보통 노랑, 약간 붐빔 주황, 붐빔 빨강 */
export const CONGEST = {
  1: { color: '#16A34A', label: '여유' },
  2: { color: '#CA8A04', label: '보통' },
  3: { color: '#EA580C', label: '약간 붐빔' },
  4: { color: '#DC2626', label: '붐빔' },
}

/** 행사장 주변 실시간 혼잡 구역(서울시 실시간 도시데이터, 서버에서 5분 캐시) */
export function useCongestion() {
  const [data] = usePoll(() => citizen.get('/map/congestion'), 300000)
  return data
}

const ppl = (z) => (z.pplMin && z.pplMax ? `${Number(z.pplMin).toLocaleString('ko-KR')}~${Number(z.pplMax).toLocaleString('ko-KR')}명` : '')

/** 지도 위 혼잡 원. MapContainer 안에 넣는다. */
export function CongestionLayer({ zones, labels = false }) {
  if (!zones?.length) return null
  return zones.map((z) => {
    const c = CONGEST[z.rank] ?? CONGEST[2]
    return (
      <Circle key={z.name} center={[z.lat, z.lng]} radius={z.radius}
        pathOptions={{ color: c.color, weight: 1.5, fillColor: c.color, fillOpacity: z.rank >= 3 ? 0.32 : 0.2 }}>
        <Tooltip permanent={labels} direction="center" className="congtip">
          <b>{z.name}</b> {z.level}{!labels && ppl(z) ? `, ${ppl(z)}` : ''}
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
      <span className="sub" style={{ marginLeft: 'auto' }}>{data.zones[0].time ? `실제 ${data.zones[0].time.slice(11, 16)} 기준` : '실시간'}</span>
    </div>
  )
}

/** 첫 화면용: 행사장 주변이 지금 얼마나 붐비는지 한눈에 */
export function CongestionMap({ ev, height = 190 }) {
  const data = useCongestion()
  if (!ev || !data?.zones?.length) return null
  const calm = [...data.zones].sort((a, b) => a.rank - b.rank)[0]
  return (
    <section className="stack" style={{ '--gap': '6px' }}>
      <div className="row">
        <b style={{ fontSize: 15 }}>지금 주변 붐빔</b>
        <span className="small sub">덜 붐비는 곳: {calm.name}</span>
      </div>
      <div style={{ height, borderRadius: 12, overflow: 'hidden' }}>
        <MapContainer center={[ev.venueLat, ev.venueLng]} zoom={13.5} zoomSnap={0.5} style={{ height: '100%' }}
          zoomControl={false} attributionControl={false} scrollWheelZoom={false}>
          <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
          <CongestionLayer zones={data.zones} />
          <CircleMarker center={[ev.venueLat, ev.venueLng]} radius={7} pathOptions={{ color: '#fff', fillColor: '#1B2140', fillOpacity: 1, weight: 3 }}>
            <Tooltip permanent direction="top" offset={[0, -6]}>{ev.venue}</Tooltip>
          </CircleMarker>
        </MapContainer>
      </div>
      <CongestionLegend data={data} />
      <span className="sub" style={{ fontSize: 12 }}>원을 누르면 지금 인원을 볼 수 있어요. 출처: {data.source}</span>
    </section>
  )
}
