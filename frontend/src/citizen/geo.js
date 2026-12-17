/** 서울 범위의 간이 거리(m) */
export const distM = (a, b) => Math.hypot((b.lng - a.lng) * 88200, (b.lat - a.lat) * 111000)

/** 행사장에서 이보다 멀면(1~2정거장 밖) 지도와 걷는 길을 내 위치 대신 행사장 기준으로 보여 준다(m) */
export const FAR_M = 3000

/** 위치를 모를 때 지도 가운데(서울시청) */
export const SEOUL = { lat: 37.5665, lng: 126.978 }
