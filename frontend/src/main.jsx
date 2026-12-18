import { Component, StrictMode, Suspense, lazy } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import 'leaflet/dist/leaflet.css'
import './index.css'
import './install.js'
import { EventProvider } from './event.jsx'
import Start from './citizen/Start.jsx'
import Consent from './citizen/Consent.jsx'
import Privacy from './citizen/Privacy.jsx'
import Taste from './citizen/Taste.jsx'
import PickDest from './citizen/PickDest.jsx'
import Home from './citizen/Home.jsx'
import Mine from './citizen/Mine.jsx'
import Events from './citizen/Events.jsx'
import StoreDetail from './citizen/StoreDetail.jsx'
import HoldPage from './citizen/HoldPage.jsx'
import QueuePage from './citizen/QueuePage.jsx'
// 사장님·행정 화면은 손님 휴대폰이 처음에 받지 않게 따로 나눠 필요할 때 받는다
const Merchant = lazy(() => import('./merchant/Merchant.jsx'))
const Owner = lazy(() => import('./merchant/Owner.jsx'))
const AdminLogin = lazy(() => import('./admin/AdminLogin.jsx'))
const Dashboard = lazy(() => import('./admin/Dashboard.jsx'))
const Sites = lazy(() => import('./admin/Sites.jsx'))
const Stores = lazy(() => import('./admin/Stores.jsx'))

/** 화면을 그리다 오류가 나도 하얀 화면 대신 안내와 다시 불러오기 버튼을 보여 준다 */
class Crash extends Component {
  constructor(p) { super(p); this.state = { error: null } }
  static getDerivedStateFromError(error) { return { error } }
  render() {
    if (!this.state.error) return this.props.children
    return (
      <div style={{ padding: '48px 24px', textAlign: 'center' }}>
        <p className="sign tarp" style={{ fontSize: 22, marginBottom: 12 }}>달빛거리</p>
        <p className="sub" style={{ marginBottom: 20 }}>화면을 여는 중 문제가 생겼어요. 다시 불러와 주세요.</p>
        <button className="btn" style={{ width: 'auto', padding: '0 24px' }} onClick={() => { window.location.href = '/' }}>다시 불러오기</button>
        <p className="small sub" style={{ marginTop: 16 }}>{String(this.state.error?.message ?? '')}</p>
      </div>
    )
  }
}

// 새 버전이 깔리면 바로 새 화면으로 바꾼다(안 하면 휴대폰에 저장된 옛 화면이 다음에 열 때까지 남는다)
const sw = navigator.serviceWorker
if (sw?.controller) sw.addEventListener('controllerchange', () => window.location.reload(), { once: true })
// 앱을 켜 둔 채 다시 돌아왔을 때도 새 버전이 있는지 본다
document.addEventListener('visibilitychange', () => {
  if (sw && !document.hidden) sw.getRegistration().then((r) => r?.update()).catch(() => {})
})

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <Crash>
    <BrowserRouter>
      <EventProvider>
        <Suspense fallback={<p className="pad sub">불러오는 중이에요</p>}>
        <Routes>
          <Route path="/" element={<Start />} />
          <Route path="/consent" element={<Consent />} />
          <Route path="/privacy" element={<Privacy />} />
          <Route path="/taste" element={<Taste />} />
          <Route path="/pick" element={<PickDest />} />
          <Route path="/route/:stationId" element={<Navigate to="/pick" replace />} />
          <Route path="/home" element={<Home />} />
          <Route path="/list/:group" element={<Navigate to="/home" replace />} />
          <Route path="/mine" element={<Mine />} />
          <Route path="/events" element={<Events />} />
          <Route path="/wait" element={<Navigate to="/home" replace />} />
          <Route path="/recs" element={<Navigate to="/home" replace />} />
          <Route path="/store/:storeId" element={<StoreDetail />} />
          <Route path="/hold" element={<HoldPage />} />
          <Route path="/visit/:code" element={<HoldPage />} />
          <Route path="/queue" element={<QueuePage />} />
          <Route path="/m/:token" element={<Merchant />} />
          <Route path="/owner" element={<Owner />} />
          <Route path="/admin/login" element={<AdminLogin />} />
          <Route path="/admin" element={<Dashboard />} />
          <Route path="/admin/sites" element={<Sites />} />
          <Route path="/admin/stores" element={<Stores />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
        </Suspense>
      </EventProvider>
    </BrowserRouter>
    </Crash>
  </StrictMode>,
)
