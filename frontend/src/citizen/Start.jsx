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
        {/* 심사·시연용 안내: 처음 여는 사람이 3분 안에 세 화면을 써 보게 */}
        <details open className="note" style={{ marginTop: 24, fontSize: 14, lineHeight: 1.55 }}>
          <summary><b>처음이세요? 3분 체험 순서</b></summary>
          <p style={{ margin: '8px 0 0' }}><b>손님</b>{" "}손님으로 시작 → 모두 동의 → '(시연)' 행사의 '이 행사에 왔어요' → 아래 '집 방향'에서 내릴 역 고르기 → 가게를 눌러 자리 맡기</p>
          <p style={{ margin: '8px 0 0' }}><b>사장님</b>{" "}가게 코드 <b>test-03</b>(또는 test-04·05) → 사업자번호 예시 123-45-67891, 주소 '세종대로 175'. 바로 써 보려면 '시연용 가게로 들어가기'</p>
          <p style={{ margin: '8px 0 0' }}><b>구청</b>{" "}행정 화면 둘러보기 → 참여 가게에서 '승인' → 행사 결과에서 방문 집계·정산·AI 보고서</p>
          <p className="small sub" style={{ margin: '8px 0 0' }}>가게·방문·정산 숫자는 시연 데이터예요. AI는 Google Gemini이고, 추후 '모두의 AI'로 바꿀 수 있어요.</p>
          <p className="small sub" style={{ margin: '8px 0 0' }}>다시 쓰기 편하도록 고른 역할·행사·동의를 이 기기에 저장해 둬요. 처음부터 다시 보려면 <b>시크릿 탭</b>으로 접속해 주세요.</p>
        </details>
        {canInstall && (
          <button className="btn ghost" style={{ marginTop: 28 }} onClick={install}>휴대폰에 앱으로 설치</button>
        )}
      </main>
    </Phone>
  )
}
