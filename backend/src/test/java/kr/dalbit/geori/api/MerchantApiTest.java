package kr.dalbit.geori.api;

import static org.junit.jupiter.api.Assertions.*;

import kr.dalbit.geori.common.ApiException;
import org.junit.jupiter.api.Test;

class MerchantApiTest {
  @Test
  void parseHhmm() {
    assertEquals(23 * 60 + 30, MerchantApi.parseHhmm("23:30"));
    assertEquals(25 * 60, MerchantApi.parseHhmm("01:00")); // 자정 넘으면 서비스일 기준 25:00
    for (String bad : new String[] {"23:99", "30:00", "2330", "", null})
      assertThrows(ApiException.class, () -> MerchantApi.parseHhmm(bad), String.valueOf(bad));
  }

  @Test
  void storeFollowsTheEventItIsNear() {
    kr.dalbit.geori.domain.Event yeouido = new kr.dalbit.geori.domain.Event(), ddp = new kr.dalbit.geori.domain.Event();
    yeouido.id = 1L;
    ddp.id = 2L;
    var all = java.util.List.of(yeouido, ddp);
    assertEquals(ddp, MerchantApi.closest(all, e -> e == ddp ? 0 : -1).orElseThrow()); // DDP 앞 가게는 첫 행사(여의도)가 아니라 DDP
    assertEquals(ddp, MerchantApi.closest(all, e -> e == ddp ? 1 : 2).orElseThrow()); // 둘 다 가까우면 더 가까운 쪽
    assertEquals(yeouido, MerchantApi.closest(all, e -> 1).orElseThrow()); // 같으면 먼저 등록된 행사
    assertTrue(MerchantApi.closest(all, e -> -1).isEmpty()); // 어느 행사장 주변도 아니면 없음(→ 첫 행사)
  }

  @Test
  void keywordsComeFromTheList() {
    assertEquals("조용한,재즈", MerchantApi.keywordsOf(java.util.List.of("재즈", "조용한", "재즈"))); // 목록 순서, 중복 없이
    assertEquals("", MerchantApi.keywordsOf(java.util.List.of()));
    assertThrows(ApiException.class, () -> MerchantApi.keywordsOf(java.util.List.of("시끄러운")));
    assertThrows(ApiException.class, () -> MerchantApi.keywordsOf(java.util.List.of("조용한", "활기찬"))); // 분위기는 하나만
    var s = new kr.dalbit.geori.domain.Store();
    assertTrue(MerchantApi.keywordList(s).isEmpty());
    s.keywords = "활기찬,7080 음악";
    assertEquals(java.util.List.of("활기찬", "7080 음악"), MerchantApi.keywordList(s));
  }

  @Test
  void bookSlotsStopBeforeLastOrder() {
    var s = new kr.dalbit.geori.domain.Store();
    s.lastOrderMin = 23 * 60 + 30;
    assertEquals(java.util.List.of(1270, 1300, 1330, 1360), PreBookApi.slots(1270, s));
    s.lastOrderMin = 1330;
    assertEquals(java.util.List.of(1270, 1300), PreBookApi.slots(1270, s)); // 라스트오더 30분 전까지
    s.lastOrderMin = 1290;
    assertTrue(PreBookApi.slots(1270, s).isEmpty());
    // 사장님이 정한 시간대: 22:30~23:00이면 추천이 21:10이어도 22:30부터, 23:00까지만
    s.lastOrderMin = 25 * 60;
    s.preBookFrom = 22 * 60 + 30;
    s.preBookUntil = 23 * 60;
    assertEquals(java.util.List.of(1350, 1380), PreBookApi.slots(1270, s));
    assertEquals(0, PreBookApi.teams(new kr.dalbit.geori.domain.Store())); // 안 정한 가게는 안 받음
  }

  @Test
  void bookAtIsAfterTheEventEndsRoundedTo10() {
    var e = new kr.dalbit.geori.domain.Event();
    e.serviceDate = java.time.LocalDate.of(2026, 12, 24);
    e.scheduledEnd = e.serviceDate.atTime(21, 0);
    e.venueLat = 37.5725;
    e.venueLng = 126.9769;
    var s = new kr.dalbit.geori.domain.Store();
    s.lat = 37.5725;
    s.lng = 126.9769; // 행사장 바로 앞: 걷기 1분 + 5분 → 21:06 → 21:10
    assertEquals(21 * 60 + 10, PreBookApi.bookAtMin(e, s, -1));
    s.walkMin = 4; // 집 가는 길 3번째 역: 21:00 + 10 + 9 + 4 + 5 = 21:28 → 21:30
    assertEquals(21 * 60 + 30, PreBookApi.bookAtMin(e, s, 2));
  }

  @Test
  void onlyRealImagesAreAccepted() {
    byte[] jpg = new byte[16];
    jpg[0] = (byte) 0xFF; jpg[1] = (byte) 0xD8;
    assertTrue(MerchantApi.looksLikeImage(jpg, "image/jpeg"));
    assertFalse(MerchantApi.looksLikeImage(jpg, "image/png")); // 형식과 내용이 다르면 거절
    assertFalse(MerchantApi.looksLikeImage("<svg onload=1>".getBytes(), "image/jpeg"));
    assertTrue(MerchantApi.PHOTO_URL.matcher("/api/v1/photos/12").matches());
    assertFalse(MerchantApi.PHOTO_URL.matcher("https://evil.example/a.jpg").matches());
  }

  @Test
  void dayBookSlotsAfterMidnightKeepTonight() {
    var s = new kr.dalbit.geori.domain.Store();
    s.lastOrderMin = 23 * 60 + 30; // 받는 시각은 18:00~23:00
    var today = java.time.LocalDate.of(2026, 12, 19);
    // 새벽 1시 반: 아직 전날 밤이라 오늘 저녁 시각이 모두 남는다
    assertEquals(11, DayBookApi.slots(s, today, today, java.time.LocalTime.of(1, 30)).size());
    // 저녁 8시: 8시 반 넘는 시각만
    assertEquals(21 * 60, (int) DayBookApi.slots(s, today, today, java.time.LocalTime.of(20, 0)).get(0));
    // 내일은 시각과 상관없이 전부
    assertEquals(11, DayBookApi.slots(s, today.plusDays(1), today, java.time.LocalTime.of(22, 0)).size());
  }
}
