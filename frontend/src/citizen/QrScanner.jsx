import { useEffect, useRef, useState } from 'react'
import jsQR from 'jsqr'

// 앱 안에서 가게 계산대 QR 찍기. 휴대폰 기본 카메라로 찍으면 다른 브라우저가 열려 내 자리를 못 찾는 일이 있어서,
// 이 화면 안에서 카메라를 켜고 읽는다. 크롬은 내장 BarcodeDetector, 없으면(아이폰 사파리) jsQR로 읽는다.

/** QR 내용에서 가게 코드만: "https://…/visit/S12-abc…" 또는 "S12-abc…" */
export function storeCode(text) {
  const t = String(text ?? '').trim()
  const m = t.match(/\/visit\/([^/?#]+)/)
  const code = m ? decodeURIComponent(m[1]) : t
  return /^S\d+-[A-Za-z0-9_-]{6,}$/.test(code) ? code : null
}

export default function QrScanner({ onCode, onClose }) {
  const video = useRef(null)
  const [error, setError] = useState(null)
  const [bad, setBad] = useState(false)
  // 부르는 화면이 1초마다 다시 그려져도 카메라를 다시 켜지 않게 콜백은 ref로 들고 있는다
  const done = useRef(onCode)
  done.current = onCode

  useEffect(() => {
    let stream = null, timer = null, stopped = false
    const canvas = document.createElement('canvas')
    const ctx = canvas.getContext('2d', { willReadFrequently: true })
    let detector = 'BarcodeDetector' in window ? new window.BarcodeDetector({ formats: ['qr_code'] }) : null

    async function read() {
      const v = video.current
      if (stopped || !v || v.readyState < 2) return
      let text = null
      try {
        if (detector) {
          const r = await detector.detect(v).catch(() => null)
          if (r) text = r[0]?.rawValue ?? null
          else detector = null // 내장 인식기가 있어도 못 쓰는 기기: 다음 장부터 jsQR로
        } else {
          const w = Math.min(640, v.videoWidth), h = Math.round(v.videoHeight * (w / v.videoWidth))
          canvas.width = w
          canvas.height = h
          ctx.drawImage(v, 0, 0, w, h)
          text = jsQR(ctx.getImageData(0, 0, w, h).data, w, h)?.data ?? null
        }
      } catch { /* 한 장 못 읽으면 다음 장 */ }
      if (!text || stopped) return // 앞 장에서 이미 읽었으면 두 번 보내지 않는다
      const code = storeCode(text)
      if (code) { stopped = true; done.current(code) } else setBad(true)
    }

    async function start() {
      if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
        setError('이 브라우저에서는 카메라를 쓸 수 없어요. 주소가 https인지 확인해 주세요')
        return
      }
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } }, audio: false })
        if (stopped) {
          stream.getTracks().forEach((t) => t.stop())
          return
        }
        video.current.srcObject = stream
        await video.current.play()
        timer = setInterval(read, 250)
      } catch (e) {
        setError(e?.name === 'NotAllowedError' ? '카메라 권한이 꺼져 있어요. 브라우저 설정에서 이 사이트의 카메라를 허용해 주세요' : '카메라를 켜지 못했어요')
      }
    }
    start()
    return () => {
      stopped = true
      clearInterval(timer)
      stream?.getTracks().forEach((t) => t.stop())
    }
  }, [])

  return (
    <div className="qrscan" role="dialog" aria-label="가게 QR 찍기">
      <div className="qrscan-view">
        <video ref={video} playsInline muted />
        <span className="qrscan-frame" aria-hidden="true" />
      </div>
      <p style={{ color: '#fff', textAlign: 'center', margin: '14px 20px' }}>
        {error ?? (bad ? '달빛거리 가게 QR이 아니에요. 계산대의 QR을 비춰 주세요' : '계산대에 있는 가게 QR을 네모 안에 비춰 주세요')}
      </p>
      <button className="btn ghost" style={{ margin: '0 20px', width: 'calc(100% - 40px)' }} onClick={onClose}>닫기</button>
    </div>
  )
}
