import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { citizen, joinedStore, role } from '../api.js'
import { Phone, useEvent } from '../event.jsx'
import { IconChart, IconPerson, IconShop } from '../icons.jsx'
import { useInstall } from '../install.js'

// 앱 첫 화면: 손님인지 사장님인지 고른다. 한 번 고르면 기억해서 다음부터는 바로 그 화면으로.
export default function Start() {
  const { ev } = useEvent()
  const nav = useNavigate()
  const [choose, setChoose] = useState(false)
  const [canInstall, install] = useInstall()

  async function goCitizen() {
    role.set('citizen')
    try {
      const c = await citizen.get('/consents/me')
      nav(!c.required ? '/consent' : joinedStore.get() ? '/home' : '/events', { replace: true })
    } catch {
      nav('/consent', { replace: true })
    }
  }

  useEffect(() => {
    const r = role.get()
    if (r === 'merchant' && role.token()) nav(`/m/${role.token()}`, { replace: true })
    else if (r === 'citizen') { if (ev) goCitizen() }
    else setChoose(true)
  }, [ev?.eventId]) // eslint-disable-line react-hooks/exhaustive-deps

  if (!choose) return <Phone><main className="pad"><p className="sub">불러오는 중이에요</p></main></Phone>

  return (
    <Phone>
      <main className="pad stack" style={{ '--gap': '0', justifyContent: 'center', minHeight: '80dvh' }}>
        <div className="stack" style={{ '--gap': '8px', marginBottom: 36 }}>
          <span className="sign tarp" style={{ fontSize: 40, lineHeight: 1.1 }}>달빛거리</span>
          <p className="sub" style={{ fontSize: 16 }}>행사 끝나고, 집 가는 길에 한잔</p>
        </div>
        <div className="stack" style={{ '--gap': '12px' }}>
          <button className="rolecard" onClick={goCitizen}>
            <span className="rolecard-icon" style={{ background: 'var(--peach)', color: 'var(--tarp)' }}><IconPerson size={28} /></span>
            <span className="stack" style={{ '--gap': '2px', flex: 1, textAlign: 'left' }}>
              <b style={{ fontSize: 18 }}>손님으로 시작</b>
              <span className="small sub">빈자리 있는 식당 찾기</span>
            </span>
          </button>
          <button className="rolecard" onClick={() => nav('/owner')}>
            <span className="rolecard-icon" style={{ background: '#E6E8F2', color: 'var(--navy)' }}><IconShop size={28} /></span>
            <span className="stack" style={{ '--gap': '2px', flex: 1, textAlign: 'left' }}>
              <b style={{ fontSize: 18 }}>사장님으로 시작</b>
              <span className="small sub">오늘 손님 받기, 빈 테이블 알리기</span>
            </span>
          </button>
          <button className="rolecard" onClick={() => nav('/admin')}>
            <span className="rolecard-icon" style={{ background: 'var(--wash)', color: 'var(--sub)' }}><IconChart size={28} /></span>
            <span className="stack" style={{ '--gap': '2px', flex: 1, textAlign: 'left' }}>
              <b style={{ fontSize: 18 }}>행정 화면 둘러보기</b>
              <span className="small sub">로그인 없이 행사 집계 보기</span>
            </span>
          </button>
        </div>
        {canInstall && (
          <button className="btn ghost" style={{ marginTop: 28 }} onClick={install}>휴대폰에 앱으로 설치</button>
        )}
      </main>
    </Phone>
  )
}
