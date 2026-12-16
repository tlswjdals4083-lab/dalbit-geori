import { clock } from './citizen/parts.jsx'
import { createContext, useContext, useEffect, useState } from 'react'
import { NavLink, useLocation } from 'react-router-dom'
import { citizen, joinedStore, usePoll } from './api.js'
import { IconHome, IconSeat, IconTicket, IconTrain } from './icons.jsx'

// 참가 중인 행사와 (시연 중이면) 가상 시각을 2초마다 받아 모든 화면이 같이 쓴다.
// 서울 행사(등록 안 됨)를 골랐거나 아직 안 골랐으면 ev는 첫 등록 행사다(자리 맡기 화면들이 쓰는 기본값).
const EventContext = createContext(null)

export function EventProvider({ children }) {
  const { pathname } = useLocation()
  const [joined, setJoinedState] = useState(() => joinedStore.get())
  const id = joined?.type === 'registered' ? joined.eventId : null
  // 사장님 화면은 자체 API로 행사 시각을 받으므로 2초 폴링을 생략한다(행정 대시보드는 여기서 받은 ev로 행사를 정하므로 끄면 안 된다)
  const pollMs = pathname.startsWith('/m/') || pathname === '/owner' ? 0 : 2000
  const [ev, error] = usePoll(() => citizen.get(id ? `/events/current?eventId=${id}` : '/events/current'), pollMs, [id])
  const setJoined = (j) => { joinedStore.set(j); setJoinedState(j) }
  // 서버 DB가 다시 만들어지면(무료 서버 재배포) 기억해 둔 행사가 없어지거나 번호가 다른 행사로 바뀐다 → 다시 고르게 한다
  const stale = id && ((error?.code === 'EVENT_NOT_FOUND') || (ev && ev.eventId === id && joined.name && ev.name !== joined.name))
  useEffect(() => { if (stale) { joinedStore.set(null); setJoinedState(null) } }, [stale])
  return <EventContext.Provider value={{ ev: ev && (!id || ev.eventId === id) ? ev : null, error, joined, setJoined }}>{children}</EventContext.Provider>
}

export function useEvent() {
  return useContext(EventContext)
}

/** 시연 행사일 때 화면 맨 위에 가상 시각을 보여 준다. clock을 주면 그 행사(사장님 화면: 가게 행사), false면 안 보인다. */
export function SimBar({ clock: own }) {
  const { ev: joinedEv, joined } = useEvent()
  const ev = own === undefined ? joinedEv : own
  if (!ev || ev.mode !== 'simulation' || (own === undefined && joined?.type !== 'registered')) return null // 서울 행사나 행사를 고르기 전은 실제 시각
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
      <NavLink to="/events" className={on(['/events'])}><IconTicket /><span>행사</span></NavLink>
      <NavLink to="/mine" className={on(['/mine', '/hold', '/queue'])}><IconSeat /><span>내 자리</span></NavLink>
      <NavLink to="/pick" className={on(['/pick'])}><IconTrain /><span>집 방향</span></NavLink>
    </nav>
  )
}

/** 휴대폰 화면 틀. tabs를 주면 아래 탭 막대를 붙인다. */
function OfflineBar() {
  const { error } = useEvent() ?? {}
  if (!error) return null
  return <div className="offlinebar" role="alert">{error.code === 'NETWORK' ? '서버에 다시 연결하는 중이에요. 계속되면 인터넷 연결을 확인해 주세요' : error.message}</div>
}

export function Phone({ children, tabs = false, clock, className = '' }) {
  return (
    <div className={'phone' + (tabs ? ' with-tabs' : '') + (className && ' ' + className)}>
      <OfflineBar />
      <SimBar clock={clock} />
      {children}
      {tabs && <TabBar />}
    </div>
  )
}
