import { useEffect } from 'react'
import { NavLink, useNavigate } from 'react-router-dom'
import { adminToken } from '../api.js'

// 행정 화면 공통 틀: 상단 메뉴 + 로그인 확인. 토큰이 만료되면 로그인으로 보낸다.
export default function AdminLayout({ children, error }) {
  const nav = useNavigate()
  useEffect(() => {
    if (!adminToken() || error?.code === 'AUTH_REQUIRED') nav('/admin/login', { replace: true })
  }, [error?.code]) // eslint-disable-line react-hooks/exhaustive-deps
  let name = ''
  try { name = sessionStorage.getItem('adminName') ?? '' } catch { /* 무시 */ }
  const cls = ({ isActive }) => (isActive ? 'active' : undefined)
  return (
    <div className="admin">
      <header className="top">
        <div style={{ display: 'flex', alignItems: 'center', gap: 32, flexWrap: 'wrap' }}>
          <span className="sign" style={{ fontSize: 22 }}>달빛거리</span>
          <nav>
            <NavLink to="/admin" end className={cls}>행사 결과</NavLink>
            <NavLink to="/admin/sites" className={cls}>달빛야장 후보</NavLink>
            <NavLink to="/admin/stores" className={cls}>참여 가게</NavLink>
          </nav>
        </div>
        <span style={{ display: 'flex', alignItems: 'center', gap: 14, fontSize: 14, color: 'var(--navy-sub)' }}>
          {name}
          <button className="linkbtn" style={{ color: '#fff', fontSize: 14 }} onClick={() => {
            try { sessionStorage.removeItem('adminToken'); sessionStorage.removeItem('adminName') } catch { /* 무시 */ }
            nav('/admin/login', { replace: true })
          }}>로그아웃</button>
        </span>
      </header>
      <div className="wrap">{children}</div>
    </div>
  )
}
