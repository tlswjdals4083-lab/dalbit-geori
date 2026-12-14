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
