import { useEffect, useState } from 'react'
import { ask } from '../ask.js'
import { admin, adminToken, usePoll } from '../api.js'

// 행정 대시보드의 행사 운영 패널들: 행사 시간, 분산 혜택 효과 비교, 정산, 운영 상태, 종료 감지 검증

const pad = (n) => String(n).padStart(2, '0')
/** datetime-local 입력칸 값(초 없이, 이 PC 시각) */
const local = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
const won = (n) => `${Number(n ?? 0).toLocaleString('ko-KR')}원`
const inputStyle = { height: 40, border: 0, borderRadius: 6, padding: '0 10px', color: 'var(--ink)' }

/** 행사 방식(실시간·시연)과 시작·종료 시각. 실시간 행사는 종료 시각이 되면 저절로 끝난다. */
export function SchedulePanel({ id, st, onSaved }) {
  const [mode, setMode] = useState('simulation')
  const [start, setStart] = useState('')
  const [end, setEnd] = useState('')
  const [msg, setMsg] = useState(null)
  const [busy, setBusy] = useState(false)

  // 행사를 바꾸거나 저장한 값이 바뀌었을 때만 입력칸을 다시 채운다(3초마다 오는 상태로 쓰던 값을 덮지 않게)
  useEffect(() => {
    if (!st) return
    setMode(st.mode ?? 'simulation')
    // 시작을 정한 적 없는 행사(처음부터 있던 시연 행사)는 종료 2시간 30분 전으로 채워 둔다
    setStart(st.startAt ?? (st.endAt ? local(new Date(new Date(st.endAt).getTime() - 150 * 60000)) : ''))
    setEnd(st.endAt ?? '')
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, st?.mode, st?.startAt, st?.endAt])

  function fromNow(min) {
    const now = new Date()
    setStart(local(now))
    setEnd(local(new Date(now.getTime() + min * 60000)))
  }

  async function save() {
    setMsg(null)
    if (!start || !end) return setMsg('시작·종료 시각을 골라 주세요')
    if (mode !== st?.mode && !await ask('방식을 바꾸면 이 행사의 자리 맡기·방문·대기 기록이 지워져요. 바꿀까요?')) return
    setBusy(true)
    try {
      onSaved(await admin.put(`/events/${id}/schedule`, { mode, startAt: start, endAt: end }))
      setMsg('저장했어요')
    } catch (e) {
      setMsg(e.message)
    } finally {
      setBusy(false)
    }
  }

  const liveState = st?.mode !== 'live' ? null : st.ended ? `${st.endedAt}에 끝났어요` : st.started ? `진행 중, ${st.scheduledEnd}에 끝나요` : `${st.scheduledStart}에 시작해요`
  return (
    <section className="simpanel" aria-label="행사 시간">
      <div className="lbl">방식
        <div className="seg" role="group" aria-label="방식">
          <button aria-pressed={mode === 'live'} onClick={() => setMode('live')}>실시간</button>
          <button aria-pressed={mode === 'simulation'} onClick={() => setMode('simulation')} style={{ whiteSpace: 'nowrap' }}>시연(배속)</button>
        </div>
      </div>
      <label>시작<input type="datetime-local" value={start} onChange={(e) => setStart(e.target.value)} style={inputStyle} /></label>
      <label>종료<input type="datetime-local" value={end} onChange={(e) => setEnd(e.target.value)} style={inputStyle} /></label>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <button className="btn-line" onClick={() => fromNow(60)}>지금부터 1시간</button>
        <button className="btn small" onClick={save} disabled={busy}>{busy ? '저장 중' : '시간 저장'}</button>
      </div>
      <p className="small" style={{ flexBasis: '100%', color: 'var(--navy-sub)', fontSize: 12 }}>
        {liveState ? `실시간 행사: ${liveState}. ` : ''}
        실시간은 실제 시각으로 돌고 종료 시각이 되면 저절로 끝나요(더 일찍 끝나면 "지금 행사 끝남"을 눌러요). 시연은 종료 30분 전부터 배속으로 다시 틀어요.
      </p>
      {msg && <p className="small" style={{ flexBasis: '100%', color: 'var(--apricot)' }} role="status">{msg}</p>}
    </section>
  )
}

/** 분산 혜택 효과 비교: 켜면 기기의 절반만 혜택을 보고, 두 묶음의 1~2정거장 비율을 견준다. */
export function ExperimentCard({ id, st, onSaved }) {
  const [x, error] = usePoll(() => (id ? admin.get(`/events/${id}/experiment`) : Promise.resolve(null)), 5000, [id])
  async function toggle() {
    const on = !st?.perkTest
    if (on && !await ask('효과 비교를 켜면 손님의 절반은 분산 혜택을 보지 않아요. 켤까요?')) return
    onSaved(await admin.put(`/events/${id}/perk-test`, { on }))
  }
  const rate = (v) => (v == null ? '-' : `${v}%`)
  return (
    <section className="stack">
      <div className="row"><h2 style={{ fontSize: 18 }}>분산 혜택 효과 비교</h2>
        {adminToken() && <button className="btn ghost small" onClick={toggle}>{st?.perkTest ? '비교 끄기' : '비교 켜기'}</button>}</div>
      <p className="small sub">{x?.note ?? (error ? error.message : '')}</p>
      <div className="tablewrap"><table>
        <thead><tr><th>묶음</th><th className="num">자리 맡기</th><th className="num">1~2정거장</th><th className="num">방문 확인</th><th className="num">1~2정거장</th></tr></thead>
        <tbody>{x?.groups.map((g) => (
          <tr key={g.group}><td style={{ fontWeight: 700 }}>{g.group}</td><td className="num">{g.holds}</td><td className="num">{rate(g.farHoldRate)}</td>
            <td className="num">{g.visits}</td><td className="num">{rate(g.farVisitRate)}</td></tr>
        ))}</tbody>
      </table></div>
    </section>
  )
}

/** 정산: 가게별 방문 확인 팀과 수수료, 자치구 성과 계약 금액 */
export function SettlementCard({ id }) {
  const [s, error] = usePoll(() => (id ? admin.get(`/events/${id}/settlement`) : Promise.resolve(null)), 10000, [id])
  async function download() {
    const blob = await admin.csv(`/events/${id}/settlement.csv`)
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = `달빛거리-정산-${id}.csv`
    a.click()
    URL.revokeObjectURL(a.href)
  }
  return (
    <section className="stack">
      <div className="row"><h2 style={{ fontSize: 18 }}>정산</h2>{adminToken() && <button className="btn ghost small" onClick={download}>정산표 받기</button>}</div>
      <p className="small sub">
        방문 확인 1팀당 {won(s?.feePerTeam)}, 가게마다 손님이 처음 다녀간 행사는 무료예요. 자치구는 방문 확인 1팀당 {won(s?.districtPerTeam)}을 내요(성과 계약, 가정). 분산 혜택은 상인이 빈 테이블로 내는 할인이라 따로 보전하지 않아요.
        {error ? ` ${error.message}` : ''}
      </p>
      <div className="tablewrap"><table>
        <thead><tr><th>가게</th><th className="num">방문 확인</th><th className="num">수수료</th><th className="num">청구액</th><th className="num">자치구 성과 계약</th></tr></thead>
        <tbody>
          {s?.lines.length === 0 && <tr><td colSpan={5} className="sub">아직 방문이 확인된 가게가 없어요</td></tr>}
          {s?.lines.map((l) => (
            <tr key={l.storeId}><td style={{ fontWeight: 700 }}>{l.store}</td><td className="num">{l.visits}팀</td><td className="num">{won(l.fee)}</td>
              <td className="num">{won(l.charged)}</td><td className="num">{won(l.districtFee)}</td></tr>
          ))}
          {s?.lines.length > 0 && (
            <tr><td style={{ fontWeight: 700 }}>합계</td><td className="num">{s.total.visits}팀</td><td className="num">{won(s.total.fee)}</td>
              <td className="num">{won(s.total.charged)}</td><td className="num">{won(s.total.districtFee)}</td></tr>
          )}
        </tbody>
      </table></div>
      {s?.lines.length > 0 && (
        <p className="small"><b>자치구 성과 계약(가정)</b> 방문 확인 {s.total.visits}팀 × {won(s.districtPerTeam)} = {won(s.total.districtFee)}. 효과가 확인된 만큼만 내고, 자치구마다 1년에 2,000만 원까지예요.</p>
      )}
      {s?.ticketClicks > 0 && (
        <p className="small"><b>예매 연결</b> 앱에서 이 행사 예매 페이지로 {s.ticketClicks}번 넘어갔어요. 구단·예매처에 보여 줄 송객 실적이에요(누가 눌렀는지는 남기지 않아요).</p>
      )}
      {s?.howToPay && <p className="small sub">{s.howToPay}</p>}
    </section>
  )
}

/** 행사 전 미리 예약 PoC 지표: 앱 예약, 그중 행사 날 QR로 온 비율, 가게 취소, 집 방향 분포 */
export function PreBookCard({ id }) {
  const [p, error] = usePoll(() => (id ? admin.get(`/events/${id}/prebook`) : Promise.resolve(null)), 15000, [id])
  const dest = Object.entries(p?.destinations ?? {}).sort((a, b) => b[1] - a[1])
  return (
    <section className="stack">
      <h2 style={{ fontSize: 18 }}>행사 전 미리 예약</h2>
      <p className="small sub">손님이 행사 전날까지 앱에서 한 예약이에요.{error ? ` ${error.message}` : ''}</p>
      <div className="tablewrap"><table>
        <tbody>
          <tr><td>확정된 예약</td><td className="num">{p?.bookings ?? 0}건 ({p?.people ?? 0}명)</td></tr>
          <tr><td>그중 행사 날 QR로 방문 확인</td><td className="num">{p?.visited ?? 0}건 ({p?.visitRate ?? 0}%)</td></tr>
          <tr><td>가게 사정으로 취소</td><td className="num">{p?.cancelledByStore ?? 0}건</td></tr>
        </tbody>
      </table></div>
      <p className="small sub">예약한 손님의 집 방향(역별 통계에 동의한 손님만): {dest.length ? dest.map(([k, v]) => `${k} ${v}명`).join(', ') : '아직 없어요'}</p>
    </section>
  )
}

/** 운영 상태: 최근 60분 요청·오류·느린 API. 오류가 몰리면 맨 위에 경고 */
export function OpsCard() {
  const [o, error] = usePoll(() => admin.get('/ops'), 15000)
  return (
    <section className="stack">
      <h2 style={{ fontSize: 18 }}>운영 상태 (최근 60분)</h2>
      {o?.alert && <p role="alert" style={{ color: 'var(--apricot)', fontWeight: 700 }}>{o.alert}</p>}
      {error && <p className="small sub">{error.message}</p>}
      {o && (
        <p className="small">요청 {o.requests}건, 평균 {o.avgMs}ms, 느린 응답(1초 넘게) {o.slow}건, 서버 오류 {o.serverErrors}건, 서버가 켜진 지 {o.upMinutes}분</p>
      )}
      {o?.slowRoutes.length > 0 && (
        <div className="tablewrap"><table>
          <thead><tr><th>API</th><th className="num">요청</th><th className="num">평균</th><th className="num">최대</th><th className="num">오류</th></tr></thead>
          <tbody>{o.slowRoutes.map((r) => (
            <tr key={r.route}><td className="small">{r.route}</td><td className="num">{r.count}</td><td className="num">{r.avgMs}ms</td><td className="num">{r.maxMs}ms</td><td className="num">{r.errors}</td></tr>
          ))}</tbody>
        </table></div>
      )}
      {o?.recentErrors.length > 0 && (
        <ul className="small" style={{ margin: 0, paddingLeft: 18 }}>
          {o.recentErrors.map((e, i) => <li key={i}>{e.at} {e.route} {e.status} {e.message}</li>)}
        </ul>
      )}
    </section>
  )
}

/** 종료 감지 검증(실시간 행사): 예정 종료와 도시데이터로 감지한 시각을 견준다 */
export function EndCheckCard({ id }) {
  const [c] = usePoll(() => (id ? admin.get(`/events/${id}/end-check`) : Promise.resolve(null)), 30000, [id])
  if (!c || c.mode !== 'live') return null
  const last = c.readings.slice(-6)
  return (
    <section className="stack">
      <h2 style={{ fontSize: 18 }}>종료 감지 검증</h2>
      <p className="small">
        예정 종료 {c.scheduledEnd ?? '-'}, 실제 종료 {c.endedAt ?? '아직'}, 도시데이터 감지 {c.detectedAt ?? '아직'}
        {c.diffMin != null ? ` (예정보다 ${c.diffMin >= 0 ? `${c.diffMin}분 늦게` : `${-c.diffMin}분 일찍`})` : ''}
      </p>
      <p className="small sub">예정 종료 1시간 전부터 5분마다 행사장 인구와 주변 역 10분 승차를 모아요. 승차가 앞선 30분 평균의 2배를 넘고, 인구가 최고치의 90% 아래이면서 그동안 잰 값 중 가장 적어진 첫 시각을 감지 시각으로 남겨요. 감지만 하고 종료는 하지 않아요.</p>
      {last.length > 0 && (
        <div className="tablewrap"><table>
          <thead><tr><th>시각</th><th className="num">행사장 인구</th><th className="num">10분 승차</th></tr></thead>
          <tbody>{last.map((r) => <tr key={r.at}><td>{r.at}</td><td className="num">{r.people.toLocaleString('ko-KR')}</td><td className="num">{r.boardings10}</td></tr>)}</tbody>
        </table></div>
      )}
    </section>
  )
}

/** AI 보고서: 위 집계(요약 지표, 참여 가게, 분산 혜택 효과, 정산)를 Gemini가 읽고 결과 보고서 초안을 쓴다 */
export function AiReportCard({ id }) {
  const [s] = usePoll(() => (id ? admin.get(`/events/${id}/ai-report`) : Promise.resolve(null)), 600000, [id])
  const [r, setR] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  async function make() {
    setBusy(true)
    setError(null)
    try {
      setR(await admin.post(`/events/${id}/ai-report`))
    } catch (e) {
      setError(e.message)
    }
    setBusy(false)
  }
  return (
    <section className="stack">
      <div className="row">
        <h2 style={{ fontSize: 18 }}>AI 보고서</h2>
        <button className="btn ghost small" disabled={busy || (s && !s.enabled)} onClick={make}>{busy ? 'AI가 쓰는 중이에요' : r ? '다시 쓰기' : '보고서 초안 받기'}</button>
      </div>
      <p className="small sub">Google Gemini가 이 화면의 집계만 읽고 요약, 잘된 점, 아쉬운 점, 다음 행사 제안을 써요. 숫자는 집계 그대로이고 해석은 참고용이에요.</p>
      {s && !s.enabled && <p className="note warm">AI 연결이 꺼져 있어요(서버에 키가 없어요).</p>}
      {error && <p className="error" role="alert">{error}</p>}
      {r?.text && <p className="aitext">{r.text}</p>}
      {r?.text && <span className="small sub">AI가 쓴 초안{r.demo ? ', 시연 데이터 기준' : ''}. 보고 전에 담당자가 확인해 주세요.</span>}
    </section>
  )
}

const POC_STATE = { ok: ['달성', 'okline'], miss: ['아직 못 미침', 'warnline'], wait: ['집계 중', 'sub'], base: ['기준 만드는 중', 'sub'] }

/** 시범 운영(PoC) 성공 기준: 숫자 하나로 판단하고, 보조 지표 둘을 함께 본다 */
export function PocCard({ id }) {
  const [p] = usePoll(() => (id ? admin.get(`/events/${id}/poc`) : Promise.resolve(null)), 30000, [id])
  if (!p) return null
  const Row = ({ k, big }) => (
    <div className="row divider" style={{ padding: '10px 0', alignItems: 'flex-start' }}>
      <span className="stack" style={{ '--gap': '2px' }}>
        <span style={{ fontWeight: 700, fontSize: big ? 16 : 14 }}>{k.label}</span>
        <span className="small sub">목표: {k.target} · {k.note}</span>
      </span>
      <span className="stack" style={{ '--gap': '2px', alignItems: 'flex-end', textAlign: 'right' }}>
        <b style={{ fontSize: big ? 24 : 18 }}>{k.value}</b>
        {k.state !== 'wait' && <span className={'small ' + POC_STATE[k.state][1]}>{POC_STATE[k.state][0]}</span>}
      </span>
    </div>
  )
  return (
    <section className="stack" style={{ '--gap': '4px' }}>
      <h2 style={{ fontSize: 18 }}>시범 운영 성공 기준</h2>
      <p className="small sub">숫자 하나로 판단해요. 행사 직후 가장 붐빈 역이 같은 행사장 지난 행사보다 덜 붐비면 성공이에요.</p>
      <Row k={p.main} big />
      {p.support.map((k) => <Row key={k.label} k={k} />)}
    </section>
  )
}
