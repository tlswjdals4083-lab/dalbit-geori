package kr.encore.alley;

import static org.junit.jupiter.api.Assertions.*;

import kr.encore.alley.common.Util;
import kr.encore.alley.domain.StoreDay;
import java.util.Map;
import kr.encore.alley.api.CitizenApi;
import kr.encore.alley.service.RecommendService;
import kr.encore.alley.service.SeatService;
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
    var s = new kr.encore.alley.domain.Store();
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
    var dest = new kr.encore.alley.domain.Station();
    dest.id = 2L;
    dest.lastTrainMin = 24 * 60 + 30; // 00:30 막차
    var s = new kr.encore.alley.domain.Store();
    s.stationId = 1L;
    s.walkMin = 5;
    s.lastOrderMin = 25 * 60;
    assertEquals(24 * 60 + 15, RecommendService.stayUntilMin(s, dest)); // 00:30 - 5분 - 여유 10분
    s.stationId = 2L; // 내리는 역 근처면 라스트오더까지
    assertEquals(25 * 60, RecommendService.stayUntilMin(s, dest));
  }

  @Test
  void waitTipAndSpreadPerk() {
    var e = new kr.encore.alley.domain.Event();
    e.serviceDate = java.time.LocalDate.of(2026, 9, 5);
    e.scheduledEnd = e.serviceDate.atTime(21, 30);
    e.mode = "simulation";
    var before = e.serviceDate.atTime(21, 0); // 종료 30분 전
    var tip = kr.encore.alley.service.AreaService.waitTip(e, before, 5, 25 * 60);
    assertEquals(25, tip.baseWait()); // 끝나고 바로 역으로 가면 25분
    assertEquals("22:30", tip.leaveAt()); // 종료 60분 뒤 나서면
    assertEquals(3, tip.leaveWait());
    assertNull(kr.encore.alley.service.AreaService.waitTip(e, before, 5, 22 * 60)); // 막차 전에 못 머물면 안 줌
    assertNull(kr.encore.alley.service.AreaService.waitTip(e, e.serviceDate.atTime(22, 40), 5, 25 * 60)); // 역이 한산해지면 안 줌
    var after = e.serviceDate.atTime(21, 35);
    assertNull(kr.encore.alley.service.AreaService.spreadPerk(e, after, 0)); // 행사장 앞은 혜택 없음
    assertEquals("음식 10% 더", kr.encore.alley.service.AreaService.spreadPerk(e, after, 1));
    assertEquals("음료 1잔 서비스", kr.encore.alley.service.AreaService.spreadPerk(e, after, 2));
    assertNull(kr.encore.alley.service.AreaService.spreadPerk(e, e.serviceDate.atTime(20, 0), 2)); // 아직 안 붐빔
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
    var m = BackendApplication.jdbcFromDatabaseUrl("postgresql://alley:p%40ss:w0rd@dpg-abc-a/encore_db");
    assertEquals("jdbc:postgresql://dpg-abc-a:5432/encore_db", m.get("spring.datasource.url"));
    assertEquals("alley", m.get("spring.datasource.username"));
    assertEquals("p@ss:w0rd", m.get("spring.datasource.password"));
    assertEquals("jdbc:postgresql://h:6543/d", BackendApplication.jdbcFromDatabaseUrl("postgres://u:p@h:6543/d").get("spring.datasource.url"));
    assertTrue(BackendApplication.jdbcFromDatabaseUrl(null).isEmpty());
  }
}
