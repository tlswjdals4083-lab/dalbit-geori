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
  void reserveLinksAreOnlyNaverOrCatchtable() {
    assertEquals("https://booking.naver.com/booking/6/bizes/1", MerchantApi.reserveUrlOf(" https://booking.naver.com/booking/6/bizes/1 "));
    assertEquals("https://naver.me/abc", MerchantApi.reserveUrlOf("https://naver.me/abc"));
    assertEquals("https://app.catchtable.co.kr/ct/shop/x", MerchantApi.reserveUrlOf("https://app.catchtable.co.kr/ct/shop/x"));
    assertNull(MerchantApi.reserveUrlOf("  "));
    for (String bad : new String[] {"http://booking.naver.com/", "https://evil.com/naver.com", "https://naver.com.evil.com/",
        "https://user@booking.naver.com/", "javascript:alert(1)", "https://notcatchtable.co.kr/"})
      assertThrows(ApiException.class, () -> MerchantApi.reserveUrlOf(bad), bad);
    assertEquals("02-123-4567", MerchantApi.phoneOf("02-123-4567"));
    assertNull(MerchantApi.phoneOf(""));
    for (String bad : new String[] {"123", "02-123-4567; x", "+82-2-123-4567"})
      assertThrows(ApiException.class, () -> MerchantApi.phoneOf(bad), bad);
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
}
