import { useEffect, useState } from 'react'

// 크롬이 "앱 설치"를 띄울 수 있을 때 보내는 이벤트를 붙잡아 두었다가, 화면의 설치 버튼으로 연다.
// 이미 설치해 앱으로 연 경우(standalone)에는 버튼을 숨긴다. iPhone Safari는 이 이벤트가 없어 버튼이 안 뜬다.
let deferred = null
const listeners = new Set()
const notify = () => listeners.forEach((f) => f())

if (typeof window !== 'undefined') {
  window.addEventListener('beforeinstallprompt', (e) => {
    e.preventDefault()
    deferred = e
    notify()
  })
  window.addEventListener('appinstalled', () => {
    deferred = null
    notify()
  })
}

function standalone() {
  try {
    return window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true
  } catch {
    return false
  }
}

/** [설치할 수 있나, 설치 창 열기] */
export function useInstall() {
  const [, force] = useState(0)
  useEffect(() => {
    const f = () => force((n) => n + 1)
    listeners.add(f)
    return () => listeners.delete(f)
  }, [])
  const can = !!deferred && !standalone()
  async function install() {
    if (!deferred) return
    const e = deferred
    deferred = null
    notify()
    try {
      await e.prompt()
    } catch {
      /* 사용자가 닫음 */
    }
  }
  return [can, install]
}
