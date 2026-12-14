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
