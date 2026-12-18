import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { citizen, joinedStore, role } from '../api.js'
import { IconBack } from '../icons.jsx'
import { Phone } from '../event.jsx'
import { tasteStore } from './taste.js'

// C0 처음 동의 (F-C15). 회원가입 없이 항목별로 동의를 받는다.
export default function Consent() {
  const nav = useNavigate()
  const [privacy, setPrivacy] = useState(false)
  const [stats, setStats] = useState(false)
  const [error, setError] = useState(null)
  const all = privacy && stats

  async function submit() {
    try {
      await citizen.post('/consents', {
        items: [
          { docType: 'citizen_privacy', agreed: privacy },
          { docType: 'citizen_station_stats', agreed: stats },
        ],
      })
      // 취향을 아직 안 정했으면 취향부터, 참가 행사를 아직 안 골랐으면 행사 고르기부터
      nav(!tasteStore.get() ? '/taste' : joinedStore.get() ? '/home' : '/events', { replace: true })
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <Phone>
      <header className="hero" style={{ gap: 10, position: 'relative' }}>
        <button className="iconbtn herobtn" aria-label="뒤로" onClick={() => { role.set(null); nav('/', { replace: true }) }}><IconBack /></button>
        <span className="sign" style={{ fontSize: 20, marginTop: 36 }}>달빛거리</span>
        <h1 style={{ fontSize: 21, lineHeight: 1.4 }}>시작하기 전에<br />이것만 확인해 주세요</h1>
        <p className="sub small" style={{ fontSize: 14 }}>회원가입 없이 바로 써요. 현재 위치는 휴대폰 안에서만 쓰고 서버로 보내지 않아요.</p>
      </header>
      <main className="pad stack" style={{ '--gap': '14px' }}>
        <label className="check" style={{ padding: '14px 0', borderBottom: '1.5px solid var(--ink)', fontSize: 17, fontWeight: 700 }}>
          <input type="checkbox" checked={all} onChange={(e) => { setPrivacy(e.target.checked); setStats(e.target.checked) }} style={{ width: 22, height: 22 }} />
          모두 동의
        </label>
        <section className="stack" style={{ '--gap': '8px' }}>
          <label className="check">
            <input type="checkbox" checked={privacy} onChange={(e) => setPrivacy(e.target.checked)} />
            <span><span className="tarp">[필수]</span> 서비스에 필요한 정보 수집·이용</span>
          </label>
          <details className="small sub" style={{ marginLeft: 32 }}>
            <summary style={{ cursor: 'pointer' }}>무작위 기기 번호, 자리 맡기 기록. 언제든 직접 삭제</summary>
            <p style={{ marginTop: 6 }}>자리를 잡아 두고 행사가 끝나면 알려 드리는 데만 써요. 이름, 전화번호, 현재 위치는 받지 않아요.</p>
          </details>
        </section>
        <section className="stack" style={{ '--gap': '8px', paddingTop: 12, borderTop: '1px solid var(--line)' }}>
          <label className="check">
            <input type="checkbox" checked={stats} onChange={(e) => setStats(e.target.checked)} />
            <span><span className="sub">[선택]</span> 내리는 역을 역별 통계에 쓰기</span>
          </label>
          <p className="small sub" style={{ marginLeft: 32 }}>역별 인원만 세서 심야버스 정책에 써요. 안 해도 똑같이 쓸 수 있어요.</p>
        </section>
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot">
        <button className="btn" disabled={!privacy} onClick={submit}>동의하고 시작하기</button>
        <div className="row small"><span /><Link to="/privacy" className="sub">개인정보 처리방침</Link></div>
      </footer>
    </Phone>
  )
}
