import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { citizen } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconBack, IconSeat } from '../icons.jsx'

// 내 자리 탭: 맡아 둔 자리나 줄 선 가게가 있으면 그 화면으로, 없으면 빈 화면
export default function Mine() {
  const { ev } = useEvent()
  const nav = useNavigate()
  const [empty, setEmpty] = useState(false)

  useEffect(() => {
    if (!ev) return
    ;(async () => {
      const [h, q] = await Promise.all([
        citizen.get(`/events/${ev.eventId}/holds/me`).catch(() => null),
        citizen.get(`/events/${ev.eventId}/queue/me`).catch(() => null),
      ])
      if (h?.status === 'held') return nav('/hold', { replace: true })
      if (q?.status === 'waiting' || q?.status === 'offered') return nav('/queue', { replace: true })
      if (h?.status === 'visited') return nav('/hold', { replace: true })
      setEmpty(true)
    })()
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps

  return (
    <Phone tabs>
      <header className="topbar">
        <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
        <h1 style={{ fontSize: 18 }}>내 자리</h1>
        <span style={{ width: 40 }} />
      </header>
      <main className="pad stack" style={{ '--gap': '14px', alignItems: 'center', justifyContent: 'center', textAlign: 'center' }}>
        {empty && (
          <>
            <span className="cat-icon" style={{ background: 'var(--wash)', color: 'var(--sub)' }}><IconSeat size={30} /></span>
            <b style={{ fontSize: 18 }}>맡아 둔 자리가 없어요</b>
            <Link to="/home" className="btn small" style={{ width: 'auto' }}>가게 둘러보기</Link>
          </>
        )}
      </main>
    </Phone>
  )
}
