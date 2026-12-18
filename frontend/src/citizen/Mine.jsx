import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { ask } from '../ask.js'
import { citizen } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconBack, IconSeat } from '../icons.jsx'
import { clock } from './parts.jsx'
import QrScanner from './QrScanner.jsx'
import { dayLabel } from './DayBook.jsx'

// 내 자리 탭: 맡아 둔 자리나 줄 선 가게가 있으면 그 화면으로, 없으면 빈 화면
export default function Mine() {
  const { ev } = useEvent()
  const nav = useNavigate()
  const [empty, setEmpty] = useState(false)
  const [books, setBooks] = useState([]) // 행사 전에 미리 예약해 둔 가게
  const [dayBooks, setDayBooks] = useState([]) // 행사 없는 날도 포함한 날짜 예약
  useEffect(() => { citizen.get('/daybook/me').then(setDayBooks).catch(() => {}) }, [])
  const [scan, setScan] = useState(null) // QR로 방문 확인할 예약
  const { state } = useLocation() // 휴대폰 카메라로 예약한 가게 QR을 찍고 온 경우의 결과
  const [msg, setMsg] = useState(state?.msg ?? null)
  const load = () => citizen.get(`/events/${ev.eventId}/prebook/me`).then((b) => { setBooks(b); return b }).catch(() => [])

  useEffect(() => {
    if (!ev) return
    ;(async () => {
      const [b, h, q] = await Promise.all([
        load(),
        citizen.get(`/events/${ev.eventId}/holds/me`).catch(() => null),
        citizen.get(`/events/${ev.eventId}/queue/me`).catch(() => null),
      ])
      if (state?.msg) return setEmpty(true)
      if (h?.status === 'held') return nav('/hold', { replace: true })
      if (q?.status === 'waiting' || q?.status === 'offered') return nav('/queue', { replace: true })
      // 다른 가게에 다녀왔어도 아직 안 간 예약이 있으면 여기서 QR을 찍게 남는다
      if (h?.status === 'visited' && !b.some((x) => !x.visited && !x.cancelled)) return nav('/hold', { replace: true })
      setEmpty(true)
    })()
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps

  async function visit(code) {
    const b = scan
    setScan(null)
    try {
      await citizen.post(`/events/${ev.eventId}/prebook/${b.storeId}/visit`, { qrCode: code })
      setMsg(`${b.name} 방문을 확인했어요`)
      load()
    } catch (e) {
      setMsg(e.message)
    }
  }

  async function cancel(b) {
    if (!await ask(`${b.name} 예약을 취소할까요?`)) return
    try {
      await citizen.del(`/events/${ev.eventId}/prebook/${b.storeId}`)
      setMsg(`${b.name} 예약을 취소했어요`)
      load()
    } catch (e) {
      setMsg(e.message)
    }
  }

  return (
    <Phone tabs>
      <header className="topbar">
        <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')}><IconBack /></button>
        <h1 style={{ fontSize: 18 }}>내 자리</h1>
        <span style={{ width: 40 }} />
      </header>
      <main className="pad stack" style={{ '--gap': '14px', alignItems: 'center', justifyContent: 'center', textAlign: 'center' }}>
        {dayBooks.length > 0 && (
          <section className="stack" style={{ '--gap': '10px', width: '100%', textAlign: 'left' }}>
            <b style={{ fontSize: 17 }}>날짜 예약</b>
            {dayBooks.map((b) => (
              <Link key={b.bookingId} to={`/store/${b.storeId}`} className="note row" style={{ gap: 8, color: 'inherit', textDecoration: 'none' }}>
                <span><b>{b.name}</b> {dayLabel(b.date)} {clock(b.bookAt)}, {b.partySize}명<br /><span className="small sub">예약 번호 D{b.bookingId}</span></span>
                {b.cancelled ? <span className="small sub">가게 사정으로 취소됐어요</span> : <span className="badge good">확정</span>}
              </Link>
            ))}
          </section>
        )}
        {books.length > 0 && (
          <section className="stack" style={{ '--gap': '10px', width: '100%', textAlign: 'left' }}>
            <b style={{ fontSize: 17 }}>미리 예약한 가게</b>
            {books.map((b) => (
              <div key={b.storeId} className="note row" style={{ gap: 8 }}>
                <span><b>{b.name}</b> {clock(b.bookAt)}, {b.partySize}명<br /><span className="small sub">예약 번호 {b.bookingId}</span></span>
                {b.cancelled ? <span className="small sub">가게 사정으로 취소됐어요</span>
                  : b.visited ? <span className="badge good">방문 확인</span>
                  : ev?.phase === 'upcoming' ? <button className="mini soft" onClick={() => cancel(b)}>취소</button>
                  : <button className="mini soft" onClick={() => setScan(b)}>도착하면 QR 찍기</button>}
              </div>
            ))}
            {ev?.phase === 'upcoming' && books.some((b) => !b.cancelled) && <span className="small sub">행사 날 가게에 도착하면 여기서 계산대 QR을 찍어 주세요.</span>}
          </section>
        )}
        {msg && <span className="small" role="status">{msg}</span>}
        {empty && books.length === 0 && dayBooks.length === 0 && (
          <>
            <span className="cat-icon" style={{ background: 'var(--wash)', color: 'var(--sub)' }}><IconSeat size={30} /></span>
            <b style={{ fontSize: 18 }}>맡아 둔 자리나 예약이 없어요</b>
            <Link to="/home" className="btn small" style={{ width: 'auto' }}>가게 둘러보기</Link>
          </>
        )}
      </main>
      {scan && <QrScanner onCode={visit} onClose={() => setScan(null)} />}
    </Phone>
  )
}
