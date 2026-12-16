import { useEffect } from 'react'
import { Link, NavLink, useNavigate } from 'react-router-dom'
import { adminToken } from '../api.js'

// 행정 화면 공통 틀. 로그인하지 않으면 보기 전용(둘러보기)이고, 토큰이 만료되면 로그인으로 보낸다.
export default function AdminLayout({ children, error }) {
  const nav = useNavigate()
  useEffect(() => {
    if (error?.code !== 'AUTH_REQUIRED') return
    try { sessionStorage.removeItem('adminToken') } catch { /* 무시 */ }
    nav('/admin/login', { replace: true })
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
          {!adminToken() ? (
            <>
              <Link to="/" style={{ color: '#fff' }}>앱 첫 화면으로</Link>
              <Link to="/admin/login" style={{ color: '#fff' }}>담당자 로그인</Link>
            </>
          ) : <>{name}
          <button className="linkbtn" style={{ color: '#fff', fontSize: 14 }} onClick={() => {
            try { sessionStorage.removeItem('adminToken'); sessionStorage.removeItem('adminName') } catch { /* 무시 */ }
            nav('/admin/login', { replace: true })
          }}>로그아웃</button></>}
        </span>
      </header>
      <div className="wrap">
        {!adminToken() && <p className="note" role="status"><b>둘러보기예요.</b> 집계만 볼 수 있어요. 가게 승인과 행사 종료, 사업자 정보 확인은 담당자가 로그인해야 해요.</p>}
        {children}
      </div>
    </div>
  )
}
