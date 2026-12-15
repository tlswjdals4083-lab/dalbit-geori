package kr.dalbit.geori;

import static org.junit.jupiter.api.Assertions.*;

import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.StoreDay;
import java.util.Map;
import kr.dalbit.geori.api.CitizenApi;
import kr.dalbit.geori.service.RecommendService;
import kr.dalbit.geori.service.SeatService;
import org.junit.jupiter.api.Test;

/** 스프링 없이 도는 규칙 테스트: 미리 맡기 한도, 가게 QR 값. */
class RulesTest {
  @Test
  void preHoldMax() {
    StoreDay d = new StoreDay();
    d.freeTables = 0;
    assertEquals(0, SeatService.preHoldMax(d));
    d.freeTables = 5;
    assertEquals(2, SeatService.preHoldMax(d)); // 안 정하면 절반
    d.freeTables = 1;
    assertEquals(1, SeatService.preHoldMax(d)); // 최소 1
    d.freeTables = 4;
    d.preHoldMax = 9;
    assertEquals(4, SeatService.preHoldMax(d)); // 빈 테이블보다 많을 수 없음
  }

  @Test
  void fullStoreStaysOpenForWaiting() {
    var s = new kr.dalbit.geori.domain.Store();
    s.active = true;
    s.verifyStatus = "verified";
    StoreDay d = new StoreDay();
    d.reply = "accept";
    var now = java.time.LocalDateTime.of(2026, 9, 5, 22, 0);
    d.pausedUntil = now.plusMinutes(30); // 사장님이 "지금 꽉 찼어요"
    assertTrue(SeatService.open(s, d, now)); // 목록에 남고 줄을 설 수 있다
    assertTrue(SeatService.paused(d, now));
    assertFalse(SeatService.paused(d, now.plusMinutes(30))); // 30분 뒤 다시 빈자리 안내
  }

  @Test
  void storeQrIsUnguessable() {
    String a = Util.storeQr(7L), b = Util.storeQr(7L);
    assertTrue(a.startsWith("S7-"));
    assertNotEquals(a, b);
    assertTrue(a.matches("[A-Za-z0-9_-]+")); // 주소에 그대로 넣을 수 있는 글자만
  }

  @Test
  void stayUntilLeavesTenMinutesForLastTrain() {
    var dest = new kr.dalbit.geori.domain.Station();
    dest.id = 2L;
    dest.lastTrainMin = 24 * 60 + 30; // 00:30 막차
    var s = new kr.dalbit.geori.domain.Store();
    s.stationId = 1L;
    s.walkMin = 5;
    s.lastOrderMin = 25 * 60;
    assertEquals(24 * 60 + 15, RecommendService.stayUntilMin(s, dest)); // 00:30 - 5분 - 여유 10분
    s.stationId = 2L; // 내리는 역 근처면 라스트오더까지
    assertEquals(25 * 60, RecommendService.stayUntilMin(s, dest));
  }

  @Test
  void waitTipAndSpreadPerk() {
    var e = new kr.dalbit.geori.domain.Event();
    e.serviceDate = java.time.LocalDate.of(2026, 9, 5);
    e.scheduledEnd = e.serviceDate.atTime(21, 30);
    e.mode = "simulation";
    var before = e.serviceDate.atTime(21, 0); // 종료 30분 전
    var tip = kr.dalbit.geori.service.AreaService.waitTip(e, before, 5, 25 * 60);
    assertEquals(25, tip.baseWait()); // 끝나고 바로 역으로 가면 25분
    assertEquals("22:30", tip.leaveAt()); // 종료 60분 뒤 나서면
    assertEquals(3, tip.leaveWait());
    assertNull(kr.dalbit.geori.service.AreaService.waitTip(e, before, 5, 22 * 60)); // 막차 전에 못 머물면 안 줌
    assertNull(kr.dalbit.geori.service.AreaService.waitTip(e, e.serviceDate.atTime(22, 40), 5, 25 * 60)); // 역이 한산해지면 안 줌
    var after = e.serviceDate.atTime(21, 35);
    assertNull(kr.dalbit.geori.service.AreaService.spreadPerk(e, after, 0)); // 행사장 앞은 혜택 없음
    assertEquals("음식 10% 더", kr.dalbit.geori.service.AreaService.spreadPerk(e, after, 1));
    assertEquals("음료 1잔 서비스", kr.dalbit.geori.service.AreaService.spreadPerk(e, after, 2));
    assertNull(kr.dalbit.geori.service.AreaService.spreadPerk(e, e.serviceDate.atTime(20, 0), 2)); // 아직 안 붐빔
  }

  @Test
  void endDetectorFindsSurgeWithFallingCrowd() {
    var t = java.time.LocalDateTime.of(2026, 9, 5, 20, 30);
    // 5분마다: 인구는 21:30까지 그대로, 그 뒤 빠지고, 승차는 21:35에 평소의 2배를 넘는다
    int[][] v = {{350000, 300}, {352000, 320}, {355000, 310}, {356000, 330}, {357000, 320}, {358000, 340}, {359000, 330},
        {360000, 350}, {359000, 340}, {358000, 360}, {357000, 350}, {356000, 340}, {355000, 360}, {320000, 900}, {300000, 1200}};
    var rs = new java.util.ArrayList<kr.dalbit.geori.service.EndDetector.Reading>();
    for (int i = 0; i < v.length; i++) rs.add(new kr.dalbit.geori.service.EndDetector.Reading(t.plusMinutes(5L * i), v[i][0], v[i][1]));
    assertEquals(t.plusMinutes(65), kr.dalbit.geori.service.EndDetector.detect(rs, t)); // 21:35
    assertNull(kr.dalbit.geori.service.EndDetector.detect(rs.subList(0, 13), t)); // 급증 전에는 감지 안 함
    // 승차가 뛰어도 인구가 그대로면(행사 중 일시적 이동) 감지하지 않는다
    var steady = new java.util.ArrayList<kr.dalbit.geori.service.EndDetector.Reading>();
    for (int i = 0; i < 6; i++) steady.add(new kr.dalbit.geori.service.EndDetector.Reading(t.plusMinutes(5L * i), 360000, i == 5 ? 1000 : 300));
    assertNull(kr.dalbit.geori.service.EndDetector.detect(steady, t));
  }

  @Test
  void endDetectorOnJamsil1205() {
    // 2026-12-05 잠실 실측(18:52~21:19, 5분 간격): 예전 규칙은 20:32(구간 오르내림)에 감지, 실제 해산은 20:52부터
    var t = java.time.LocalDateTime.of(2026, 12, 5, 18, 52);
    int[][] v = {{3500, 70}, {3500, 80}, {3500, 80}, {3000, 80}, {3000, 80}, {3500, 60}, {3500, 50}, {3500, 60}, {3000, 50},
        {3500, 60}, {3500, 150}, {3500, 150}, {3000, 80}, {3000, 70}, {3000, 60}, {3000, 70}, {3000, 70}, {3000, 60}, {3000, 60},
        {3000, 80}, {3000, 150}, {3000, 150}, {3000, 80}, {3000, 80}, {2500, 250}, {2500, 500}, {2000, 500}, {2000, 400}, {2000, 400}, {1500, 200}};
    var rs = new java.util.ArrayList<kr.dalbit.geori.service.EndDetector.Reading>();
    for (int i = 0; i < v.length; i++) rs.add(new kr.dalbit.geori.service.EndDetector.Reading(t.plusMinutes(5L * i), v[i][0], v[i][1]));
    assertEquals(t.plusMinutes(5L * 24), kr.dalbit.geori.service.EndDetector.detect(rs, t.minusMinutes(2))); // 20:52
  }

  @Test
  void stationWaitScalesByLoad() {
    var st = java.util.List.of(stat("5호선", "여의도", 2.9, false), stat("9호선", "여의도", 1.9, false),
        stat("9호선", "국회의사당", 2.8, false), stat("5호선", "여의나루", 1.1, true));
    var normal = Map.of("5호선|여의도", new int[] {25828, 5425}, "9호선|여의도", new int[] {28321, 5579},
        "9호선|국회의사당", new int[] {15299, 3426}, "5호선|여의나루", new int[] {13820, 1988});
    Double venue = kr.dalbit.geori.service.AreaService.load(st, normal, "여의도");
    assertEquals(25, kr.dalbit.geori.service.AreaService.stationWait(0, venue, venue)); // 행사장 앞 역은 그대로
    assertEquals(30, kr.dalbit.geori.service.AreaService.stationWait(0, venue, kr.dalbit.geori.service.AreaService.load(st, normal, "국회의사당")));
    assertNull(kr.dalbit.geori.service.AreaService.load(st, normal, "여의나루")); // 무정차 노선은 빼서 자료 없음
    assertNull(kr.dalbit.geori.service.AreaService.stationWait(0, venue, null));
  }

  static kr.dalbit.geori.domain.StationStat stat(String line, String name, double ratio, boolean blocked) {
    var s = new kr.dalbit.geori.domain.StationStat();
    s.line = line;
    s.station = name;
    s.ratio = ratio;
    s.blocked = blocked;
    return s;
  }

  @Test
  void perkTestSplitsDevicesInHalf() {
    var e = new kr.dalbit.geori.domain.Event();
    int hidden = 0;
    for (int i = 0; i < 1000; i++) if (kr.dalbit.geori.service.AreaService.perkHidden(e, java.util.UUID.randomUUID().toString())) hidden++;
    assertEquals(0, hidden); // 꺼져 있으면 모두 혜택을 본다
    e.perkTest = true;
    for (int i = 0; i < 1000; i++) if (kr.dalbit.geori.service.AreaService.perkHidden(e, java.util.UUID.randomUUID().toString())) hidden++;
    assertTrue(hidden > 420 && hidden < 580, "절반쯤: " + hidden);
    String d = java.util.UUID.randomUUID().toString();
    assertEquals(kr.dalbit.geori.service.AreaService.perkHidden(e, d), kr.dalbit.geori.service.AreaService.perkHidden(e, d)); // 같은 기기는 늘 같은 묶음
  }

  @Test
  void rateLimitPerDevice() {
    var f = new kr.dalbit.geori.common.RateLimitFilter();
    long now = 1_000_000;
    for (int i = 0; i < 6; i++) assertTrue(f.allow("hold-dev", "d1", now));
    assertFalse(f.allow("hold-dev", "d1", now)); // 1분에 7번째는 막힘
    assertTrue(f.allow("hold-dev", "d2", now)); // 다른 기기는 따로
    assertTrue(f.allow("hold-dev", "d1", now + 60)); // 1분 지나면 다시
  }

  @Test
  void exposureCap() {
    assertFalse(RecommendService.crowded(5, 2)); // 남은 2팀 x 3 = 6명까지
    assertTrue(RecommendService.crowded(6, 2));
    assertTrue(RecommendService.crowded(0, 0));
    assertEquals(0, CitizenApi.listRank(Map.of("status", "open", "crowded", false)));
    assertEquals(1, CitizenApi.listRank(Map.of("status", "open", "crowded", true)));
    assertEquals(2, CitizenApi.listRank(Map.of("status", "queue")));
    assertEquals(3, CitizenApi.listRank(Map.of("status", "closed")));
  }

  @Test
  void renderDatabaseUrlBecomesJdbc() {
    var m = BackendApplication.jdbcFromDatabaseUrl("postgresql://alley:p%40ss:w0rd@dpg-abc-a/dalbit_db");
    assertEquals("jdbc:postgresql://dpg-abc-a:5432/dalbit_db", m.get("spring.datasource.url"));
    assertEquals("alley", m.get("spring.datasource.username"));
    assertEquals("p@ss:w0rd", m.get("spring.datasource.password"));
    assertEquals("jdbc:postgresql://h:6543/d", BackendApplication.jdbcFromDatabaseUrl("postgres://u:p@h:6543/d").get("spring.datasource.url"));
    assertTrue(BackendApplication.jdbcFromDatabaseUrl(null).isEmpty());
  }

  @Test
  void seoulCoordValidatesAndFixesSwappedLatLng() {
    assertArrayEquals(new double[] {37.5665, 126.978}, kr.dalbit.geori.api.SeoulEventsApi.seoulCoord(37.5665, 126.978));
    assertArrayEquals(new double[] {37.5665, 126.978}, kr.dalbit.geori.api.SeoulEventsApi.seoulCoord(126.978, 37.5665));
    assertNull(kr.dalbit.geori.api.SeoulEventsApi.seoulCoord(0.0, 0.0));
    assertNull(kr.dalbit.geori.api.SeoulEventsApi.seoulCoord(null, 126.978));
  }
}
