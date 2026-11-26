import { useEffect, useRef, useState } from 'react'

// 사업장 주소 찾기: 카카오 우편번호 서비스(키 없이 무료). 도로명 주소를 고르고 상세 주소만 직접 쓴다.
// 주소는 t1.kakaocdn.net(예전 t1.daumcdn.net은 2026-11-30에 끝남).
const SRC = 'https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js'
let loading = null
function loadPostcode() {
  if (window.daum?.Postcode) return Promise.resolve()
  if (!loading) {
    loading = new Promise((ok, fail) => {
      const s = document.createElement('script')
      s.src = SRC
      s.async = true
      s.onload = ok
      s.onerror = () => { loading = null; fail(new Error('주소 찾기를 불러오지 못했어요')) }
      document.head.appendChild(s)
    })
  }
  return loading
}

/** onChange(전체 주소). 도로명 주소를 고르기 전에는 '' */
export default function AddressSearch({ onChange }) {
  const [road, setRoad] = useState('')
  const [detail, setDetail] = useState('')
  const [open, setOpen] = useState(false)
  const [error, setError] = useState(null)
  const box = useRef(null)

  useEffect(() => {
    onChange(road ? `${road}${detail.trim() ? ` ${detail.trim()}` : ''}` : '')
  }, [road, detail]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!open) return
    let cancelled = false
    loadPostcode().then(() => {
      if (cancelled || !box.current) return
      new window.daum.Postcode({
        oncomplete: (d) => {
          setRoad(d.roadAddress || d.jibunAddress || d.address)
          setOpen(false)
        },
        width: '100%',
        height: '100%',
      }).embed(box.current)
    }, (e) => { setError(e.message); setOpen(false) })
    return () => { cancelled = true }
  }, [open])

  return (
    <div className="stack small" style={{ '--gap': '6px' }}>
      <span>사업장 주소</span>
      <div className="row" style={{ gap: 8 }}>
        <input className="field" readOnly value={road} placeholder="주소 찾기를 눌러 골라 주세요" aria-label="사업장 도로명 주소"
          onClick={() => setOpen(true)} style={{ flex: 1 }} />
        <button type="button" className="btn small" onClick={() => setOpen(!open)}>{open ? '닫기' : '주소 찾기'}</button>
      </div>
      {open && <div ref={box} style={{ height: 420, border: '1px solid #B5B9C4', borderRadius: 8, overflow: 'hidden' }} />}
      {road && (
        <input className="field" placeholder="상세 주소 (층, 호수 등, 없으면 비워 두세요)" aria-label="상세 주소" value={detail}
          onChange={(e) => setDetail(e.target.value)} maxLength={60} />
      )}
      {error && <span className="error" role="alert">{error}</span>}
    </div>
  )
}
