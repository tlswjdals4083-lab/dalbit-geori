import { useCallback, useEffect, useRef, useState } from 'react'
import { FAR_M, distM } from './geo.js'

/**
 * 현위치 훅. 위치는 기기 안에서만 쓰고 서버로 보내지 않는다.
 * - GPS(enableHighAccuracy: true)가 PC·실내에서 타임아웃/실패하면 일반(네트워크·Wi-Fi) 측위로 자동 폴백한다.
 * - 일시적 타임아웃 때 이미 잡힌 좌표를 지우지 않고 유지하며, 권한 거부/비HTTPS/실패 상태를 함께 돌려준다.
 */
export function useMyLocation(fallback = null) {
  const [state, setState] = useState(() => {
    if (typeof window === 'undefined' || !navigator?.geolocation) return { pos: null, status: 'unsupported' }
    if (!window.isSecureContext) return { pos: null, status: 'insecure' }
    return { pos: null, status: 'locating' }
  })
  const [attempt, setAttempt] = useState(0)
  const retry = useCallback(() => setAttempt((a) => a + 1), [])
  const fallbackStarted = useRef(false)

  useEffect(() => {
    if (typeof window === 'undefined' || !navigator?.geolocation) return
    if (!window.isSecureContext) return
    let alive = true
    let watchId = null
    fallbackStarted.current = false
    setState((prev) => ({ pos: prev.pos, status: prev.pos ? 'ok' : 'locating' }))

    const onSuccess = (p) => {
      if (!alive) return
      const next = {
        lat: p.coords.latitude,
        lng: p.coords.longitude,
        accuracy: Number.isFinite(p.coords.accuracy) ? Math.round(p.coords.accuracy) : null,
      }
      setState({ pos: next, status: 'ok' })
    }

    const startWatch = (highAccuracy) => {
      if (!alive) return
      if (watchId != null) navigator.geolocation.clearWatch(watchId)
      watchId = navigator.geolocation.watchPosition(
        onSuccess,
        (err) => {
          if (!alive) return
          // 권한 거부(1): 기존 좌표도 비우고 권한 안내
          if (err?.code === 1) {
            setState({ pos: null, status: 'denied' })
            return
          }
          // 고정밀(GPS)이 PC·실내에서 실패하면 일반(Wi-Fi·네트워크) 측위로 한 번 폴백
          if (highAccuracy && !fallbackStarted.current) {
            fallbackStarted.current = true
            startWatch(false)
            return
          }
          // 이미 잡힌 좌표가 있으면 일시적 오류에 지우지 않는다
          setState((prev) => (prev.pos ? prev : { pos: null, status: err?.code === 3 ? 'timeout' : 'unavailable' }))
        },
        highAccuracy
          ? { enableHighAccuracy: true, maximumAge: 15000, timeout: 8000 }
          : { enableHighAccuracy: false, maximumAge: 60000, timeout: 12000 },
      )
    }

    startWatch(true)
    return () => {
      alive = false
      if (watchId != null) navigator.geolocation.clearWatch(watchId)
    }
  }, [attempt])

  const pos = state.pos
    ? { ...state.pos, label: '현위치', live: true, locStatus: state.status }
    : fallback
      ? { ...fallback, label: '행사장', live: false, locStatus: state.status }
      : null

  return { pos, status: state.status, accuracy: state.pos?.accuracy ?? null, retry }
}

/** 걷는 길의 출발점. 행사장에서도 가게에서도 멀면 행사장 기준으로 보여 준다(집에서 미리 볼 때 "걸어서 75분"이 나오지 않게) */
export function useMyPosition(venue, store) {
  const { pos } = useMyLocation(venue)
  const far = pos?.live && venue && distM(pos, venue) > FAR_M && !(store && distM(pos, store) <= FAR_M)
  return far ? { ...venue, label: '행사장', live: false, locStatus: 'far' } : pos
}
