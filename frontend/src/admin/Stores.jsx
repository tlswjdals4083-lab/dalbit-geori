import { useEffect, useState } from 'react'
import { CircleMarker, MapContainer, TileLayer, Tooltip, useMap } from 'react-leaflet'
import { askText } from '../ask.js'
import { admin, adminToken, usePoll } from '../api.js'
import AdminLayout from './AdminLayout.jsx'

const ACTION = {
  benefit_hidden: '혜택 문구 숨김',
  benefit_shown: '혜택 문구 다시 보임',
  store_deactivated: '가게 비활성',
  store_activated: '가게 다시 참여',
  merchant_link_reissued: '새 링크 만듦',
  event_end_manual: '행사 끝남으로 표시',
  sim_started: '시연 재생',
  sim_paused: '시연 멈춤',
  sim_resumed: '시연 이어서 재생',
  sim_reset: '시연 처음으로 되돌림',
  store_verified: '가게 인증 승인',
  review_deleted: '리뷰 지움',
  store_rejected: '가게 인증 반려',
}

const VERIFY = { verified: '확인됨', pending: '확인 대기', rejected: '반려', none: '신청 전' }

function ago(iso) {
  if (!iso) return '아직 안 열어 봄'
  const d = new Date(iso)
  return d.toLocaleString('ko-KR', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) + ' 사용'
}

// A3 참여 가게 관리 (F-A10~F-A12, F-A14)
/** 서울 전체: 등록된 모든 가게를 점으로(행사장 주변뿐 아니라 귀갓길 노선 역까지). 색은 상태 */
function FitAll({ pts }) {
  const map = useMap()
  const key = pts.length
  useEffect(() => { if (pts.length > 1) map.fitBounds(pts, { padding: [20, 20] }) }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

function StoreMap({ rows }) {
  const pts = rows.filter((s) => s.lat && s.lng)
  const color = (s) => (!s.active ? '#8A8F9C' : s.verifyStatus === 'verified' ? '#C2410C' : '#D97706')
  const stations = new Set(pts.map((s) => s.station).filter(Boolean))
  return (
    <section className="stack" style={{ '--gap': '8px', marginBottom: 20 }}>
      <div className="row" style={{ flexWrap: 'wrap' }}>
        <h2 style={{ fontSize: 18 }}>서울 전체 가게 분포</h2>
        <span className="small sub">역 {stations.size}곳 근처, 가게 {pts.length}곳 · 주황 참여 중, 노랑 인증 전, 회색 비활성</span>
      </div>
      <div className="mapbox" style={{ height: 420 }}>
        <MapContainer center={[37.55, 126.99]} zoom={11} style={{ height: '100%' }} scrollWheelZoom={false}>
          <TileLayer attribution="&copy; OpenStreetMap" url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
          {pts.map((s) => (
            <CircleMarker key={s.storeId} center={[s.lat, s.lng]} radius={6}
              pathOptions={{ color: '#fff', weight: 1.5, fillColor: color(s), fillOpacity: 0.95 }}>
              <Tooltip>{s.name}{s.station ? ` · ${s.station}역` : ''}{s.line ? ` (${s.line})` : ''}</Tooltip>
            </CircleMarker>
          ))}
          <FitAll pts={pts.map((s) => [s.lat, s.lng])} />
        </MapContainer>
      </div>
    </section>
  )
}

export default function Stores() {
  const full = Boolean(adminToken()) // 로그인 전에는 보기만
  const [q, setQ] = useState('')
  const [filter, setFilter] = useState('all')
  const [rows, error, setRows] = usePoll(() => admin.get(`/stores?q=${encodeURIComponent(q)}&filter=${filter}`), 15000, [q, filter])
  const [logs, , setLogs] = usePoll(() => (full ? admin.get('/action-logs') : Promise.resolve(null)), 15000)
  const [cands] = usePoll(() => admin.get('/good-price-candidates?dong=' + encodeURIComponent('여의도동')), 60000)
  const [issued, setIssued] = useState(null)
  const [revs, setRevs] = useState(null) // 리뷰를 펼친 가게: { store, list }
  const [msg, setMsg] = useState(null)

  async function refresh() {
    setRows(await admin.get(`/stores?q=${encodeURIComponent(q)}&filter=${filter}`))
    setLogs(await admin.get('/action-logs'))
  }

  async function run(fn) {
    setMsg(null)
    try {
      await fn()
      await refresh()
    } catch (e) {
      setMsg(e.message)
    }
  }

  const toggleBenefit = (s) => run(async () => {
    if (s.benefitHidden) return admin.patch(`/stores/${s.storeId}`, { benefitHidden: false })
    const reason = await askText(`[${s.name}] 혜택 문구를 숨기는 이유를 한 줄 적어 주세요`)
    if (reason === null) return
    return admin.patch(`/stores/${s.storeId}`, { benefitHidden: true, reason })
  })

  const toggleActive = (s) => run(async () => {
    if (!s.active) return admin.patch(`/stores/${s.storeId}`, { status: 'active' })
    const reason = await askText(`[${s.name}] 참여를 멈추는 이유를 적어 주세요. 추천과 대기에서 바로 빠져요`)
    if (reason === null) return
    return admin.patch(`/stores/${s.storeId}`, { status: 'inactive', reason })
  })

  const verify = (s, ok) => run(async () => {
    if (ok) return admin.patch(`/stores/${s.storeId}`, { verify: 'verified' })
    const reason = await askText(`[${s.name}] 반려 이유 (사장님 화면에 보여요)`)
    if (reason === null) return
    return admin.patch(`/stores/${s.storeId}`, { verify: 'rejected', reason })
  })

  const openReviews = (s) => run(async () => setRevs({ store: s, list: await admin.get(`/stores/${s.storeId}/reviews`) }))
  const deleteReview = (r) => run(async () => {
    const reason = await askText(`[${revs.store.name}] "${r.text}" 리뷰를 지우는 이유를 한 줄 적어 주세요. 지우면 되돌릴 수 없어요`)
    if (reason === null) return
    await admin.del(`/reviews/${r.reviewId}?reason=${encodeURIComponent(reason)}`)
    setRevs({ store: revs.store, list: await admin.get(`/stores/${revs.store.storeId}/reviews`) })
  })

  const reissue = (s) => run(async () => {
    const reason = await askText(`[${s.name}] 새 링크를 만드는 이유 (예: 분실, 유출 의심). 이전 링크는 바로 막혀요`)
    if (reason === null) return
    const r = await admin.post(`/stores/${s.storeId}/merchant-link`, { reason })
    setIssued({ name: s.name, url: window.location.origin + r.path })
  })

  return (
    <AdminLayout error={error}>
      <div className="row" style={{ flexWrap: 'wrap', alignItems: 'flex-end' }}>
        <div className="stack" style={{ '--gap': '6px' }}>
          <h1 style={{ fontSize: 28 }}>참여 가게 {rows?.length ?? ''}곳</h1>
          <p className="sub">{full ? '혜택 문구를 숨기거나, 사장님이 링크를 잃어버렸을 때 새 링크를 만들어요.' : '가게마다 혜택 문구와 인증 상태를 볼 수 있어요.'}</p>
        </div>
        <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap' }}>
          <input className="field strong" type="search" placeholder="가게 이름으로 찾기" aria-label="가게 이름으로 찾기" value={q} onChange={(e) => setQ(e.target.value)} style={{ width: 220, height: 44 }} />
          <select className="field strong" aria-label="상태로 거르기" value={filter} onChange={(e) => setFilter(e.target.value)} style={{ width: 'auto', height: 44 }}>
            <option value="all">모든 가게</option>
            <option value="benefit_review">혜택 확인 필요</option>
            <option value="no_consent">동의 전</option>
            <option value="inactive">비활성</option>
            <option value="verify_pending">인증 대기</option>
          </select>
        </div>
      </div>

      {issued && (
        <div className="note warm stack" style={{ '--gap': '6px' }} role="status">
          <b>{issued.name} 새 링크</b>
          <code style={{ wordBreak: 'break-all' }}>{issued.url}</code>
          <span className="small">이 주소는 지금 한 번만 보여요. 사장님께 전달한 뒤 이 창을 닫으세요.</span>
          <button className="mini" style={{ alignSelf: 'flex-start' }} onClick={() => setIssued(null)}>전달했어요</button>
        </div>
      )}
      {msg && <p className="error" role="alert">{msg}</p>}

      {(rows ?? []).some((s) => s.verifyStatus === 'pending') && (
        <section className="pendbox">
          <h2 style={{ fontSize: 16 }}>인증 확인 대기</h2>
          {rows.filter((s) => s.verifyStatus === 'pending').map((s) => (
            <div key={s.storeId} className="pendrow">
              <b style={{ minWidth: 120 }}>{s.name}</b>
              {full ? <>
              <span className="small">사업자 {s.bizRegNo?.replace(/(\d{3})(\d{2})(\d{5})/, '$1-$2-$3')}</span>
              <span className="small">대표 {s.ownerName}</span>
              <span className="small">개업 {s.openDate}</span>
              {s.address && <span className="small">주소 {s.address}</span>}
              <span style={{ flex: 1 }} />
              <button className="mini" onClick={() => verify(s, true)}>승인</button>
              <button className="mini soft" onClick={() => verify(s, false)}>반려</button>
              </> : <span className="small sub">사업자 정보는 로그인한 담당자만 볼 수 있어요</span>}
            </div>
          ))}
          {rows.filter((s) => s.verifyStatus === 'pending').map((s) => s.licenseMessage && (
            <p key={'l' + s.storeId} className={'small ' + (s.licenseStatus === 'match' ? 'okline' : 'warnline')}>
              {s.name}: {s.licenseMessage}{s.goodPrice ? ', 서울시 착한가격업소 지정' : ''}
            </p>
          ))}
          <p className="small sub">일반음식점 인허가 자료(서울 열린데이터)와 자동으로 맞춰 본 결과예요. 확인하고 승인해 주세요. 승인 전에는 손님 화면에 나오지 않아요.</p>
        </section>
      )}

      {rows && filter === 'all' && !q && <StoreMap rows={rows} />}

      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 32 }}>
        <section style={{ flex: '999 1 640px', minWidth: 0 }}>
          <div className="tablewrap">
            <table style={{ minWidth: 640 }}>
              <thead><tr><th>가게</th><th>혜택 문구</th><th>상태</th>{full && <><th>링크</th><th className="num">관리</th></>}</tr></thead>
              <tbody>
                {(rows ?? []).map((s) => (
                  <tr key={s.storeId} style={{ opacity: s.active ? 1 : 0.55 }}>
                    <td style={{ whiteSpace: 'nowrap' }}>
                      {!full ? <b>{s.name}</b> : <button className="linkbtn" style={{ fontWeight: 700, color: 'var(--ink)', textDecoration: 'none' }} onClick={() => toggleActive(s)} title={s.active ? '눌러서 비활성으로 바꾸기' : '눌러서 다시 참여시키기'}>{s.name}</button>}
                      <br /><span className="small sub">{s.station ? `${s.station}역 · ` : ''}{s.category}, 테이블 {s.tableCount}개{s.active ? '' : ', 비활성'}</span>
                    </td>
                    <td>
                      <span style={{ color: s.benefitHidden ? 'var(--tarp-dark)' : s.benefitText ? 'var(--ink)' : 'var(--sub)' }}>
                        {s.benefitText ? (s.benefitHidden ? '숨김: ' : '') + s.benefitText : '혜택 없음'}
                      </span>
                      {s.benefitHiddenReason && <><br /><span className="small sub">{s.benefitHiddenReason}</span></>}
                    </td>
                    <td className="small" style={{ whiteSpace: 'nowrap' }}>
                      <span className={s.verifyStatus === 'verified' ? '' : 'tarp'} style={{ fontWeight: 600 }}>{VERIFY[s.verifyStatus]}</span>
                      <br /><span className="sub">{s.consentVersion ? `약관 ${s.consentVersion}` : '동의 전'}</span>
                    </td>
                    {full && <><td className="small">{ago(s.linkLastUsedAt)}</td>
                    <td className="num" style={{ whiteSpace: 'nowrap' }}>
                      <button className="mini" disabled={!s.benefitText} onClick={() => toggleBenefit(s)}>{s.benefitHidden ? '다시 보이기' : '문구 숨기기'}</button>{' '}
                      <button className="mini soft" onClick={() => reissue(s)}>새 링크</button>{' '}
                      <button className="mini soft" onClick={() => openReviews(s)}>리뷰</button>
                    </td></>}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {revs && (
            <section className="note stack" style={{ '--gap': '8px', marginTop: 14 }}>
              <div className="row"><b>{revs.store.name} 리뷰 {revs.list.length}개</b><button className="mini soft" onClick={() => setRevs(null)}>닫기</button></div>
              {revs.list.length === 0 && <span className="small sub">리뷰가 없어요</span>}
              {revs.list.map((r) => (
                <div key={r.reviewId} className="row divider" style={{ gap: 8, padding: '6px 0' }}>
                  <span className="small">{'★'.repeat(r.rating)} {r.text}{r.demo ? ' (시연 예시)' : ''}</span>
                  <button className="mini soft" onClick={() => deleteReview(r)}>지우기</button>
                </div>
              ))}
              <p className="small sub" style={{ margin: 0 }}>욕설·광고·시험 글처럼 손님에게 보이면 안 되는 리뷰만 지워요. 지운 일은 작업 기록에 남아요.</p>
            </section>
          )}
          {full && <p className="small sub" style={{ marginTop: 10 }}>새 링크를 만들면 이전 링크는 바로 막히고, 새 주소는 한 번만 보여 줘요. 가게를 참여에서 빼려면 가게 이름을 눌러 비활성으로 바꿔요.</p>}
        </section>
        <aside style={{ flex: '1 1 300px', minWidth: 0 }} className="stack">
          {cands && (
            <section className="stack" style={{ '--gap': '6px', marginBottom: 16 }}>
              <h2 style={{ fontSize: 18 }}>참여 권유 후보 {cands.count}곳</h2>
              <p className="small sub">{cands.dong} 서울시 착한가격업소 중 아직 참여하지 않은 가게예요.</p>
              {cands.stores.slice(0, 8).map((g, i) => (
                <div key={i} className="stack divider" style={{ '--gap': '2px', padding: '8px 0' }}>
                  <span style={{ fontSize: 14, fontWeight: 600 }}>{g.name} <span className="sub small">{g.kind}</span></span>
                  <span className="sub" style={{ fontSize: 12 }}>{g.address}</span>
                </div>
              ))}
              <p className="sub" style={{ fontSize: 12 }}>인허가 자료: {cands.licenseState === 'ready' ? `영업 중 ${cands.licenseCount.toLocaleString('ko-KR')}곳 불러옴` : cands.licenseState === 'loading' ? '불러오는 중' : '쓸 수 없음'}</p>
            </section>
          )}
          {full && <h2 style={{ fontSize: 18 }}>최근 작업 기록</h2>}
          {(logs ?? []).slice(0, 12).map((l) => (
            <div key={l.logId} className="stack divider" style={{ '--gap': '2px', padding: '10px 0' }}>
              <span style={{ fontSize: 14 }}>{l.target !== '행사' ? `[${l.target}] ` : ''}{ACTION[l.action] ?? l.action}{l.reason ? ` (${l.reason})` : ''}</span>
              <span className="sub" style={{ fontSize: 12 }}>{l.adminName}, {new Date(l.createdAt).toLocaleString('ko-KR', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })}</span>
            </div>
          ))}
          {full && <p className="sub" style={{ fontSize: 12 }}>작업 기록은 고치거나 지울 수 없고 1년 동안 남아요.</p>}
        </aside>
      </div>
    </AdminLayout>
  )
}
