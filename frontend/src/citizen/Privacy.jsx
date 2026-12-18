import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ask } from '../ask.js'
import { citizen } from '../api.js'
import { Phone } from '../event.jsx'
import { IconBack } from '../icons.jsx'

// 개인정보 처리방침과 "내 기록 지우기" (F-C16)
export default function Privacy() {
  const nav = useNavigate()
  const [done, setDone] = useState(false)

  async function wipe() {
    if (!await ask('자리 맡기, 대기, 고른 역 기록을 모두 지울까요? 되돌릴 수 없어요.')) return
    await citizen.del('/me')
    setDone(true)
  }

  return (
    <Phone>
      <header className="topbar">
        <button className="iconbtn" aria-label="뒤로" onClick={() => (window.history.state?.idx > 0 ? nav(-1) : nav('/'))}><IconBack /></button>
        <h1 style={{ fontSize: 18 }}>개인정보 처리방침</h1>
        <span style={{ width: 40 }} />
      </header>
      <main className="pad stack" style={{ '--gap': '16px' }}>
        <p className="small">달빛거리는 회원가입 없이 쓰는 서비스예요. 이 휴대폰에 붙인 무작위 기기 번호, 고른 내릴 역, 자리 맡기·예약·방문·대기 기록만 저장해요.</p>
        <p className="small">가는 길을 그릴 때 휴대폰의 현재 위치를 쓸 수 있지만, 휴대폰 안에서만 계산하고 서버로 보내거나 저장하지 않아요. 지도에서 누른 위치도 저장하지 않아요. 기록은 아래 '내 기록 지우기'를 누르면 바로 지우고, 동의·철회 기록만 남겨요. 행사 90일 뒤 자동으로 지우는 기능은 실제 운영 전에 넣을 예정이에요.</p>
        <p className="small sub">시연판 문서예요. 실제 운영 전에 법률 검토를 받아 바꿀 예정이에요.</p>
        {done ? (
          <p className="note warm" role="status">기록을 지웠어요. 다시 쓰려면 처음 화면에서 동의해 주세요.</p>
        ) : (
          <button className="btn ghost" onClick={wipe}>내 기록 지우기</button>
        )}
        {done && <button className="btn" onClick={() => nav('/consent', { replace: true })}>처음으로</button>}
      </main>
    </Phone>
  )
}
