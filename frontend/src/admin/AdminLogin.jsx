import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { admin } from '../api.js'

export default function AdminLogin() {
  const nav = useNavigate()
  const [id, setId] = useState('')
  const [pw, setPw] = useState('')
  const [error, setError] = useState(null)

  async function submit(e) {
    e.preventDefault()
    try {
      await admin.login(id, pw)
      nav('/admin', { replace: true })
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <div className="admin" style={{ alignItems: 'center', justifyContent: 'center', background: 'var(--wash)' }}>
      <form onSubmit={submit} className="stack" style={{ '--gap': '14px', width: 'min(360px, calc(100% - 32px))', background: '#fff', padding: 32, borderRadius: 12 }}>
        <span className="sign tarp" style={{ fontSize: 22 }}>달빛거리 행정</span>
        <label className="stack small" style={{ '--gap': '6px' }}>아이디<input className="field strong" value={id} onChange={(e) => setId(e.target.value)} autoComplete="username" /></label>
        <label className="stack small" style={{ '--gap': '6px' }}>비밀번호<input className="field strong" type="password" value={pw} onChange={(e) => setPw(e.target.value)} autoComplete="current-password" /></label>
        {error && <p className="error" role="alert">{error}</p>}
        <button className="btn" type="submit">로그인</button>
        <button type="button" className="linkbtn sub" style={{ alignSelf: 'center', fontSize: 14 }} onClick={() => nav('/')}>앱 첫 화면으로</button>
      </form>
    </div>
  )
}
