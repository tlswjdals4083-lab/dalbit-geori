/** 서울 범위의 간이 거리(m) */
export const distM = (a, b) => Math.hypot((b.lng - a.lng) * 88200, (b.lat - a.lat) * 111000)

/** 위치를 모를 때 지도 가운데(서울시청) */
export const SEOUL = { lat: 37.5665, lng: 126.978 }
