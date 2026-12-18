import { Link, NavLink } from 'react-router-dom'

// 행정 화면 공통 틀. 시연판은 로그인 없이 모든 기능을 쓴다(실제 운영 전에 담당자 로그인을 넣을 예정).
export default function AdminLayout({ children }) {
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
          <Link to="/" style={{ color: '#fff' }}>앱 첫 화면으로</Link>
        </span>
      </header>
      <div className="wrap">
        <p className="note" role="status"><b>시연판이라 로그인 없이 모든 기능을 쓸 수 있어요.</b> 가게 등록 신청을 승인하고, 행사를 끝내 볼 수 있어요. 차후 행정 화면에는 담당자 로그인 기능을 넣을 예정이에요.</p>
        {children}
      </div>
    </div>
  )
}
