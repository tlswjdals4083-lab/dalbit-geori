import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { merchant, role } from '../api.js'
import { Phone } from '../event.jsx'
import { IconBack } from '../icons.jsx'

// 사장님으로 시작: 상인회에서 받은 가게 코드를 넣는다. 문자로 받은 링크를 누르면 이 단계 없이 바로 들어온다.
export default function Owner() {
  const nav = useNavigate()
  const [code, setCode] = useState('')
  const [error, setError] = useState(null)
  const [demo, setDemo] = useState([])
  useEffect(() => { merchant('').get('/demo-stores').then(setDemo, () => {}) }, [])

  function submit(e) {
    e.preventDefault()
    enter(code)
  }

  async function enter(text) {
    // 링크 전체를 붙여 넣어도 코드만 뽑는다
    const token = text.trim().split('/m/').pop().split(/[?#\s]/)[0]
    try {
      await merchant(token).get('/me')
      role.set('merchant')
      role.setToken(token)
      nav(`/m/${token}`, { replace: true })
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <Phone clock={false}>
      <header className="topbar">
        <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/')}><IconBack /></button>
        <h1 style={{ fontSize: 18 }}>사장님으로 시작</h1>
        <span style={{ width: 40 }} />
      </header>
      <form className="pad stack" style={{ '--gap': '14px', flex: 1 }} onSubmit={submit}>
        <h2 style={{ fontSize: 22, lineHeight: 1.4 }}>상인회에서 받은<br />가게 코드를 넣어 주세요</h2>
        <input className="field strong" style={{ height: 52, fontSize: 17 }} autoFocus placeholder="가게 코드 또는 링크" aria-label="가게 코드" value={code} onChange={(e) => setCode(e.target.value)} />
        {error && <p className="error" role="alert">{error}</p>}
        <p className="note small">문자로 받은 링크를 누르면 코드 없이 바로 들어와요. 코드가 없으면 상인회나 구청 야간경제팀에 참여를 신청해 주세요.</p>
        {demo.length > 0 && (
          <label className="stack" style={{ '--gap': '6px' }}>
            <b>시연용 가게로 들어가기</b>
            <select className="field" value="" onChange={(e) => enter(`demo-store-${e.target.value}`)}>
              <option value="" disabled>가게를 골라 주세요</option>
              {demo.map((s) => <option key={s.storeId} value={s.storeId}>{s.name}{s.preBookTeams > 0 ? `, 미리 예약 ${s.preBookTeams}팀` : ''}</option>)}
            </select>
          </label>
        )}
        <span style={{ flex: 1 }} />
        <button className="btn" type="submit" disabled={!code.trim()}>들어가기</button>
        {role.token() && <button className="btn ghost" type="button" onClick={() => nav(`/m/${role.token()}`, { replace: true })}>보던 가게로 돌아가기</button>}
      </form>
    </Phone>
  )
}
