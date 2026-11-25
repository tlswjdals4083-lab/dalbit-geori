package kr.encore.alley.api;

import static org.junit.jupiter.api.Assertions.*;

import kr.encore.alley.common.ApiException;
import org.junit.jupiter.api.Test;

class MerchantApiTest {
  @Test
  void parseHhmm() {
    assertEquals(23 * 60 + 30, MerchantApi.parseHhmm("23:30"));
    assertEquals(25 * 60, MerchantApi.parseHhmm("01:00")); // 자정 넘으면 서비스일 기준 25:00
    for (String bad : new String[] {"23:99", "30:00", "2330", "", null})
      assertThrows(ApiException.class, () -> MerchantApi.parseHhmm(bad), String.valueOf(bad));
  }
}
