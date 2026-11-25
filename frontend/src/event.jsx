import { clock } from './citizen/parts.jsx'
import { createContext, useContext } from 'react'
import { NavLink, useLocation } from 'react-router-dom'
import { citizen, usePoll } from './api.js'
import { IconHome, IconSeat, IconTicket, IconTrain } from './icons.jsx'

// 현재 행사와 (시연 중이면) 가상 시각을 2초마다 받아 모든 화면이 같이 쓴다
const EventContext = createContext(null)

export function EventProvider({ children }) {
  const [ev, error] = usePoll(() => citizen.get('/events/current'), 2000)
  return <EventContext.Provider value={{ ev, error }}>{children}</EventContext.Provider>
}

export function useEvent() {
  return useContext(EventContext)
}

/** 시연 행사일 때 화면 맨 위에 가상 시각을 보여 준다. */
export function SimBar() {
  const { ev } = useEvent()
  if (!ev || ev.mode !== 'simulation') return null
  return (
    <div className="simbar" role="status">
      시연 {clock(ev.nowText)}{ev.simPaused ? ' 멈춤' : ` ${ev.simSpeed}배속`}
    </div>
  )
}

function TabBar() {
  const { pathname } = useLocation()
  const on = (paths) => 'tab' + (paths.some((p) => pathname.startsWith(p)) ? ' on' : '')
  return (
    <nav className="tabbar" aria-label="주요 메뉴">
      <NavLink to="/home" className={on(['/home', '/store'])}><IconHome /><span>홈</span></NavLink>
      <NavLink to="/events" className={on(['/events'])}><IconTicket /><span>서울 행사</span></NavLink>
      <NavLink to="/mine" className={on(['/mine', '/hold', '/queue'])}><IconSeat /><span>내 자리</span></NavLink>
      <NavLink to="/pick" className={on(['/pick'])}><IconTrain /><span>집 방향</span></NavLink>
    </nav>
  )
}

/** 휴대폰 화면 틀. tabs를 주면 아래 탭 막대를 붙인다. */
function OfflineBar() {
  const { error } = useEvent() ?? {}
  if (!error) return null
  return <div className="offlinebar" role="alert">{error.code === 'NETWORK' ? '서버에 연결하는 중이에요. 쉬던 서버가 깨어나는 데 1분쯤 걸릴 수 있어요' : error.message}</div>
}

export function Phone({ children, tabs = false }) {
  return (
    <div className={'phone' + (tabs ? ' with-tabs' : '')}>
      <OfflineBar />
      <SimBar />
      {children}
      {tabs && <TabBar />}
    </div>
  )
}
