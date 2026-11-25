import { Component, StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import 'leaflet/dist/leaflet.css'
import './index.css'
import './install.js'
import { EventProvider } from './event.jsx'
import Start from './citizen/Start.jsx'
import Consent from './citizen/Consent.jsx'
import Privacy from './citizen/Privacy.jsx'
import PickDest from './citizen/PickDest.jsx'
import Home from './citizen/Home.jsx'
import Mine from './citizen/Mine.jsx'
import SeoulEvents from './citizen/SeoulEvents.jsx'
import StoreDetail from './citizen/StoreDetail.jsx'
import HoldPage from './citizen/HoldPage.jsx'
import QueuePage from './citizen/QueuePage.jsx'
import Merchant from './merchant/Merchant.jsx'
import Owner from './merchant/Owner.jsx'
import AdminLogin from './admin/AdminLogin.jsx'
import Dashboard from './admin/Dashboard.jsx'
import Sites from './admin/Sites.jsx'
import Stores from './admin/Stores.jsx'

/** 화면을 그리다 오류가 나도 하얀 화면 대신 안내와 다시 불러오기 버튼을 보여 준다 */
class Crash extends Component {
  constructor(p) { super(p); this.state = { error: null } }
  static getDerivedStateFromError(error) { return { error } }
  render() {
    if (!this.state.error) return this.props.children
    return (
      <div style={{ padding: '48px 24px', textAlign: 'center' }}>
        <p className="sign tarp" style={{ fontSize: 22, marginBottom: 12 }}>앵콜골목</p>
        <p className="sub" style={{ marginBottom: 20 }}>화면을 여는 중 문제가 생겼어요. 다시 불러와 주세요.</p>
        <button className="btn" style={{ width: 'auto', padding: '0 24px' }} onClick={() => { window.location.href = '/' }}>다시 불러오기</button>
        <p className="small sub" style={{ marginTop: 16 }}>{String(this.state.error?.message ?? '')}</p>
      </div>
    )
  }
}

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <Crash>
    <BrowserRouter>
      <EventProvider>
        <Routes>
          <Route path="/" element={<Start />} />
          <Route path="/consent" element={<Consent />} />
          <Route path="/privacy" element={<Privacy />} />
          <Route path="/pick" element={<PickDest />} />
          <Route path="/route/:stationId" element={<Navigate to="/pick" replace />} />
          <Route path="/home" element={<Home />} />
          <Route path="/list/:group" element={<Navigate to="/home" replace />} />
          <Route path="/mine" element={<Mine />} />
          <Route path="/events" element={<SeoulEvents />} />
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
      </EventProvider>
    </BrowserRouter>
    </Crash>
  </StrictMode>,
)
