import { useEffect, useState } from 'react'
import { CircleMarker, MapContainer, TileLayer, Tooltip, useMap } from 'react-leaflet'
import { ask } from '../ask.js'
import { admin, adminToken, citizen, usePoll } from '../api.js'
import { useEvent } from '../event.jsx'
import AdminLayout from './AdminLayout.jsx'
import { clock } from '../citizen/parts.jsx'
import { meters } from '../citizen/RouteMap.jsx'
import { AiReportCard, EndCheckCard, PocCard, ExperimentCard, OpsCard, PreBookCard, SchedulePanel, SettlementCard } from './EventPanels.jsx'

const REPLY = { accept: '받음', decline: '쉼' }
const END_SOURCE = { manual: '직접 표시', schedule: '예정 시각', scenario: '시연 시나리오' }

// A1 행사 대시보드 (F-A01~F-A07, F-A13)
/** 행사장 밖 노선 가게에 방문이 있으면 그 가게들까지 보이게 넓힌다 */
function FitVisits({ venue, far }) {
  const map = useMap()
  const key = far.map((s) => s.storeId).join(',')
  useEffect(() => {
    if (far.length) map.fitBounds([[venue.lat, venue.lng], ...far.map((s) => [s.lat, s.lng])], { padding: [30, 30], maxZoom: 15 })
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

export default function Dashboard() {
  const { ev: current } = useEvent()
  const full = Boolean(adminToken()) // 로그인 전에는 보기만(조작·내려받기 없음, 천천히 새로고침)
  // 행정 화면에서 고른 행사는 따로 기억한다: 손님 화면의 참가 행사로 새면 처음 연 손님 화면이 이미 참가 중으로 보인다
  const [picked, setPicked] = useState(() => Number(sessionStorage.getItem('adminEventId')) || null)
  const pick = (v) => { setPicked(v); sessionStorage.setItem('adminEventId', String(v)) }
  const id = picked ?? current?.eventId
  const [ev] = usePoll(() => (id ? citizen.get(`/events/current?eventId=${id}`) : Promise.resolve(null)), 60000, [id])
  const [eventList] = usePoll(() => admin.get('/events'), 30000)
  const [sum, error, setSum] = usePoll(() => (id ? admin.get(`/events/${id}/summary`) : Promise.resolve(null)), full ? 3000 : 10000, [id])
  const [stores] = usePoll(() => (id ? admin.get(`/events/${id}/stores`) : Promise.resolve([])), full ? 5000 : 15000, [id])
  const [origin, setOrigin] = useState('2026-09-05T21:00')
  const [msg, setMsg] = useState(null)
  const st = sum?.status ?? ev

  async function sim(action, extra = {}) {
    setMsg(null)
    if (action === 'reset' && !await ask('처음으로 돌릴까요? 이 행사의 자리 맡기·방문·대기 기록이 지워져요.')) return
    try {
      const status = await admin.post(`/events/${id}/simulation`, { action, ...extra })
      setSum({ ...sum, status })
    } catch (e) {
      setMsg(e.message)
    }
  }

  async function endNow() {
    if (!await ask('지금을 행사 종료 시각으로 정하고 알림을 보내기 시작할까요? 되돌릴 수 없어요.')) return
    try {
      const status = await admin.post(`/events/${id}/end`)
      if (status?.eventId) setSum({ ...sum, status })
    } catch (e) {
      setMsg(e.message)
    }
  }

  async function report() {
    const blob = await admin.csv(`/events/${id}/report.csv`)
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = `달빛거리-행사보고-${id}.csv`
    a.click()
    URL.revokeObjectURL(a.href)
  }

  return (
    <AdminLayout error={error}>
      <div className="row" style={{ flexWrap: 'wrap', alignItems: 'flex-end' }}>
        <div className="stack" style={{ '--gap': '6px' }}>
          {eventList?.length > 1 && (
            <select className="field" style={{ maxWidth: 360 }} aria-label="행사 고르기" value={id ?? ''}
              onChange={(e) => pick(Number(e.target.value))}>
              {eventList.map((v) => <option key={v.eventId} value={v.eventId}>{v.name}</option>)}
            </select>
          )}
          <h1 style={{ fontSize: 28 }}>{st?.name}</h1>
          <p className="sub">{st?.venue}, {st?.mode === 'live' ? '실시간' : '시연'}, 종료 {st?.ended ? `${st.endedAt} (${END_SOURCE[st.endSource] ?? '자동'})` : `${st?.scheduledEnd} 예정`}</p>
        </div>
        {full && <button className="btn ghost small" onClick={report}>보고서 받기</button>}
      </div>

      {full && id && <SchedulePanel id={id} st={st} onSaved={(status) => setSum({ ...sum, status })} />}

      {full && st?.mode === 'live' && (
        <section className="simpanel" aria-label="실시간 행사">
          <div className="lbl" style={{ minWidth: 150 }}>
            지금 시각
            <span className="sign" style={{ fontSize: 28, color: '#fff' }}>{clock(st.nowText)}</span>
          </div>
          <button className="btn-line warn" disabled={st.ended || !st.started} onClick={endNow}>{st.ended ? '행사 끝남' : !st.started ? '시작 전' : '지금 행사 끝남으로 표시'}</button>
          {msg && <p className="small" style={{ color: 'var(--apricot)' }} role="alert">{msg}</p>}
        </section>
      )}

      {full && st?.mode === 'simulation' && (
        <section className="simpanel" aria-label="시연 조작">
          <div className="lbl" style={{ minWidth: 150 }}>
            시연 중인 가상 시각
            <span className="sign" style={{ fontSize: 28, color: '#fff' }}>{clock(st.nowText)}</span>
          </div>
          <label>시작 시각
            <input type="datetime-local" value={origin} onChange={(e) => setOrigin(e.target.value)} style={{ height: 40, border: 0, borderRadius: 6, padding: '0 10px', color: 'var(--ink)' }} />
          </label>
          <div className="lbl">배속
            <div className="seg" role="group" aria-label="배속">
              {[1, 10, 60].map((s) => (
                <button key={s} aria-pressed={st.simSpeed === s} onClick={() => sim('speed', { speed: s })}>{s}배</button>
              ))}
            </div>
          </div>
          <div style={{ display: 'flex', gap: 8, flex: '1 1 auto' }}>
            {st.simPaused ? (
              <>
                <button className="btn small" onClick={() => sim('start', { originAt: origin + ':00', speed: st.simSpeed })}>처음부터 재생</button>
                <button className="btn-line" onClick={() => sim('resume')}>이어서 재생</button>
              </>
            ) : (
              <button className="btn small" onClick={() => sim('pause')}>멈춤</button>
            )}
            <button className="btn-line" onClick={() => sim('reset')}>처음으로</button>
          </div>
          <button className="btn-line warn" disabled={st.ended} onClick={endNow}>{st.ended ? '행사 끝남' : '지금 행사 끝남으로 표시'}</button>
          <p className="small" style={{ flexBasis: '100%', color: 'var(--navy-sub)', fontSize: 12 }}>재생 중에는 시민·상인 화면도 같은 가상 시각을 따라가요. 처음으로를 누르면 이 행사의 자리 맡기·방문·대기 기록이 지워져요.</p>
          {msg && <p className="small" style={{ color: 'var(--apricot)' }} role="alert">{msg}</p>}
        </section>
      )}

      <section className="kpis">
        {sum?.kpis.map((k) => (
          <div key={k.label}>
            <span className="small sub">{k.label}</span>
            <b>{k.value}</b>
            <span className="small sub">{k.note}</span>
          </div>
        ))}
      </section>

      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 32 }}>
        <section style={{ flex: '1 1 420px', minWidth: 0 }} className="stack">
          <h2 style={{ fontSize: 18 }}>골목별 방문</h2>
          <span className="small sub">행사장 주변 가게와, 이 행사 손님이 다녀간 귀갓길 노선 가게까지 보여요. 전체 가게 분포는 '참여 가게' 메뉴에서 볼 수 있어요.</span>
          <div className="mapbox">
            {ev && (
              <MapContainer key={ev.eventId} center={[ev.venueLat, ev.venueLng]} zoom={15} style={{ height: '100%' }}>
                <TileLayer attribution="&copy; OpenStreetMap" url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
                {(stores ?? []).filter((s) => meters({ lat: ev.venueLat, lng: ev.venueLng }, s) < 1500 || s.visits > 0).map((s) => (
                  <CircleMarker key={s.storeId} center={[s.lat, s.lng]} radius={6 + s.visits * 3}
                    pathOptions={{ color: '#C2410C', fillColor: '#C2410C', fillOpacity: s.reply === 'accept' ? 0.6 : 0.15 }}>
                    <Tooltip>{s.name}: 방문 {s.visits}, 꽉 참 {s.pauseCount}회</Tooltip>
                  </CircleMarker>
                ))}
                <FitVisits venue={{ lat: ev.venueLat, lng: ev.venueLng }} far={(stores ?? []).filter((s) => s.visits > 0 && meters({ lat: ev.venueLat, lng: ev.venueLng }, s) >= 1500)} />
              </MapContainer>
            )}
          </div>
          <h2 style={{ fontSize: 18, marginTop: 12 }}>주변 역 승차 (직전 같은 요일 평균 대비)</h2>
          <table>
            <thead><tr><th>노선</th><th>역</th><th className="num">배수</th><th>비고</th></tr></thead>
            <tbody>
              {sum?.stations.map((s) => (
                <tr key={s.line + s.station}><td>{s.line}</td><td>{s.station}</td><td className="num" style={{ fontWeight: 700 }}>{s.ratio}배</td><td className="sub small">{s.blocked ? '19~22시 무정차' : ''}</td></tr>
              ))}
            </tbody>
          </table>
        </section>
        <section style={{ flex: '1 1 420px', minWidth: 0 }} className="stack">
          <h2 style={{ fontSize: 18 }}>참여 가게</h2>
          <div className="tablewrap">
            <table>
              <thead><tr><th>가게</th><th>오늘 응답</th><th className="num">남은 자리</th><th className="num">방문</th><th className="num">꽉 참</th></tr></thead>
              <tbody>
                {(stores ?? []).map((s) => (
                  <tr key={s.storeId}>
                    <td style={{ fontWeight: 700 }}>{s.name}</td>
                    <td>{REPLY[s.reply] ?? '응답 없음'}{s.repliedAt ? <span className="sub small"> {clock(s.repliedAt)}</span> : null}</td>
                    <td className="num">{s.available}</td>
                    <td className="num">{s.visits}</td>
                    <td className="num">{s.pauseCount}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="small sub">생활인구 비교 차트는 서울 생활인구 자료가 올라오면(행사 며칠 뒤) 채워져요.</p>
        </section>
      </div>

      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 32, marginTop: 24 }}>
        <div style={{ flex: '1 1 420px', minWidth: 0 }} className="stack">
          <ExperimentCard id={id} st={st} onSaved={(status) => setSum({ ...sum, status })} />
          <SettlementCard id={id} />
          <PreBookCard id={id} />
        </div>
        <div style={{ flex: '1 1 420px', minWidth: 0 }} className="stack">
          <PocCard id={id} />
          <AiReportCard id={id} />
          <EndCheckCard id={id} />
          {full && <OpsCard />}
        </div>
      </div>
    </AdminLayout>
  )
}
