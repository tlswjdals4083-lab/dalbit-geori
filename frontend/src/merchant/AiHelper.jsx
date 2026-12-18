import { useEffect, useRef, useState } from 'react'
import { usePoll } from '../api.js'
import { Phone } from '../event.jsx'
import { IconBack } from '../icons.jsx'
import { Stepper } from './Merchant.jsx'

const won = (n) => `${Number(n).toLocaleString('ko-KR')}원`
const SECTIONS = [
  ['tips', '오늘 행사 맞춤 운영 팁', '행사 이름과 우리 가게 정보로 음악·화면·메뉴 준비를 알려 드려요'],
  ['deals', '반응 좋았던 혜택 추천', '다른 가게 혜택과 방문 기록을 보고 우리 가게에 맞는 혜택을 골라 드려요'],
  ['sales', '매출 시뮬레이터', '비워 둘 테이블과 할인율로 오늘 매출을 미리 계산해 봐요'],
]

// 사장님 AI 도우미: 운영 팁, 혜택 추천, 매출 시뮬레이터. 숫자는 서버가 앱 기록으로 계산하고 AI는 설명만 써요.
export default function AiHelper({ api, onBack }) {
  const [status] = usePoll(() => api.get('/ai'), 600000, [api])
  const [me] = usePoll(() => api.get('/me'), 600000, [api])
  const [open, setOpen] = useState(null)
  const [busy, setBusy] = useState(null)
  const [result, setResult] = useState({})
  const [error, setError] = useState(null)
  const [tables, setTables] = useState(null)
  const [discount, setDiscount] = useState(10)
  const total = Math.max(1, me?.tableCount ?? 1)
  const t = Math.min(total, tables ?? Math.ceil(total / 2))

  async function run(kind) {
    setOpen(kind)
    setBusy(kind)
    setError(null)
    try {
      const body = kind === 'sales' ? { tables: t, discountPct: discount } : {}
      const r = await api.post(`/ai/${kind}`, body)
      setResult((x) => ({ ...x, [kind]: r }))
    } catch (e) {
      setError(e.message)
    }
    setBusy(null)
  }

  const off = status && !status.enabled
  return (
    <Phone clock={false} className="with-tabs">
      <header className="pad stack divider" style={{ '--gap': '8px' }}>
        <div className="row" style={{ justifyContent: 'flex-start', gap: 0 }}>
          <button className="iconbtn barback" aria-label="뒤로" onClick={onBack}><IconBack /></button>
          <h1 style={{ fontSize: 24 }}>AI 도우미</h1>
        </div>
        <p className="small sub">Google Gemini가 앱 기록을 보고 도와 드려요. 참고용이고, 정하는 건 사장님이에요.</p>
        {off && <p className="note warm">지금은 AI 연결이 꺼져 있어요. 매출 시뮬레이터의 숫자 계산만 쓸 수 있어요.</p>}
      </header>
      <main className="pad stack" style={{ '--gap': '14px' }}>
        {error && <p className="error" role="alert">{error}</p>}
        {SECTIONS.map(([kind, title, desc]) => (
          <section key={kind} className="aibox">
            <span className="stack" style={{ '--gap': '4px' }}>
              <b style={{ fontSize: 17 }}>{title}</b>
              <span className="small sub">{desc}</span>
            </span>
            {kind === 'sales' && (
              <div className="stack" style={{ '--gap': '10px' }}>
                <div className="row">
                  <span style={{ fontWeight: 700 }}>비워 둘 테이블</span>
                  <Stepper value={t} min={1} max={total} onChange={setTables} label="비워 둘 테이블" />
                </div>
                <div className="chips" style={{ border: 0, padding: 0 }} aria-label="할인율">
                  {[0, 10, 15, 20].map((d) => (
                    <button key={d} className={'chiptab' + (discount === d ? ' on' : '')} aria-pressed={discount === d} onClick={() => setDiscount(d)}>{d === 0 ? '할인 없음' : `${d}% 할인`}</button>
                  ))}
                </div>
              </div>
            )}
            <button className="btn ghost" disabled={busy !== null || (off && kind !== 'sales')} onClick={() => run(kind)}>
              {busy === kind ? 'AI가 쓰는 중이에요' : result[kind] ? '다시 받기' : kind === 'sales' ? '계산하기' : 'AI에게 물어보기'}
            </button>
            {open === kind && result[kind] && <Result kind={kind} r={result[kind]} />}
          </section>
        ))}
        <Chat api={api} off={off} />
        <p className="small sub">가게 정보와 앱 기록(방문 수, 혜택, 리뷰 글)만 AI에 보내고, 손님 위치나 연락처는 보내지 않아요.</p>
      </main>
    </Phone>
  )
}

function Result({ kind, r }) {
  return (
    <div className="stack" style={{ '--gap': '10px' }}>
      {kind === 'deals' && r.rows?.length > 0 && (
        <table className="aitable">
          <thead><tr><th>다른 가게 혜택</th><th>행사당 방문</th></tr></thead>
          <tbody>{r.rows.map((x, i) => <tr key={i}><td>{x.benefit}<span className="small sub"> {x.category}</span></td><td>{x.visitsPerEvent}팀</td></tr>)}</tbody>
        </table>
      )}
      {kind === 'sales' && (
        <>
          <table className="aitable">
            <thead><tr><th></th>{r.scenarios.map((s) => <th key={s.label}>{s.label}</th>)}</tr></thead>
            <tbody>
              {[['예상 손님', (s) => `${s.teams}팀 ${s.people}명`], ['매출', (s) => won(s.sales)], ['할인', (s) => won(s.discount)], ['수수료', (s) => won(s.fee)], ['남는 돈', (s) => won(s.net)]].map(([label, f]) => (
                <tr key={label}><th>{label}</th>{r.scenarios.map((s) => <td key={s.label}>{f(s)}</td>)}</tr>
              ))}
            </tbody>
          </table>
          <ul className="small sub" style={{ margin: 0, paddingLeft: 18 }}>
            {r.assumptions.map((a) => <li key={a}>{a}</li>)}
            {r.demo && <li>지금 기록은 시연 데이터예요</li>}
          </ul>
        </>
      )}
      {r.text && <p className="aitext">{r.text}</p>}
      {r.aiError && <p className="note warm">{r.aiError}</p>}
      {r.text && <span className="small sub">AI 추천, 참고용</span>}
    </div>
  )
}

const ASK = ['오늘 손님이 몇 시쯤 몰릴까요?', '혼자 하는데 일손을 어떻게 나눌까요?', '대표 메뉴를 어떻게 알리면 좋을까요?']

// 사장님이 직접 묻는 대화창. 대화는 이 화면에만 있고, 새로 열면 지워져요.
function Chat({ api, off }) {
  const [msgs, setMsgs] = useState([])
  const [draft, setDraft] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const log = useRef(null)
  useEffect(() => { log.current?.scrollTo({ top: log.current.scrollHeight, behavior: 'smooth' }) }, [msgs, busy])

  async function send(text) {
    const q = text.trim()
    if (!q || busy) return
    const next = [...msgs, { role: 'me', text: q }]
    setMsgs(next)
    setDraft('')
    setBusy(true)
    setError(null)
    try {
      const r = await api.post('/ai/chat', { messages: next.slice(-12) })
      if (r.text) setMsgs([...next, { role: 'ai', text: r.text }])
      else setError(r.aiError ?? '지금은 AI가 답하지 못했어요')
    } catch (e) {
      setError(e.message)
    }
    setBusy(false)
  }

  return (
    <section className="aibox" aria-label="AI에게 직접 묻기">
      <span className="stack" style={{ '--gap': '4px' }}>
        <b style={{ fontSize: 17 }}>AI에게 직접 묻기</b>
        <span className="small sub">우리 가게 정보와 오늘 행사를 알고 답해요. 궁금한 걸 편하게 물어보세요.</span>
      </span>
      {msgs.length === 0 && (
        <div className="chips" style={{ border: 0, padding: 0, flexWrap: 'wrap' }}>
          {ASK.map((q) => <button key={q} className="chiptab" disabled={off || busy} onClick={() => send(q)}>{q}</button>)}
        </div>
      )}
      {msgs.length > 0 && (
        <div className="chatlog" aria-live="polite" ref={log}>
          {msgs.map((m, i) => <p key={i} className={'bubble ' + m.role}>{m.text}</p>)}
          {busy && <p className="bubble ai sub">AI가 답을 쓰는 중이에요…</p>}
        </div>
      )}
      {error && <p className="note warm">{error}</p>}
      <form className="row" style={{ gap: 8 }} onSubmit={(e) => { e.preventDefault(); send(draft) }}>
        <input className="field" aria-label="AI에게 물어볼 말" placeholder={off ? 'AI 연결이 꺼져 있어요' : '예: 비 오는 날엔 뭘 준비할까요?'}
          maxLength={300} value={draft} disabled={off} onChange={(e) => setDraft(e.target.value)} style={{ flex: 1 }} />
        <button className="btn" style={{ width: 'auto', padding: '0 18px' }} disabled={off || busy || !draft.trim()}>보내기</button>
      </form>
      {msgs.length > 0 && <span className="small sub">AI 답변, 참고용. 이 대화는 저장하지 않아요.</span>}
    </section>
  )
}
