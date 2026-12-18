package kr.dalbit.geori.common;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class UtilTest {
  @Test
  void 달빛야장_근처_상품권_가게만_달빛상품권() {
    assertEquals("건대맛의거리", Util.moonMarket(37.539287, 127.067945, "활기찬,서울사랑상품권"));
    assertNull(Util.moonMarket(37.539287, 127.067945, "활기찬"), "상품권 가맹점이 아니면 안 됨");
    assertNull(Util.moonMarket(37.539287, 127.067945, null));
    assertNull(Util.moonMarket(37.5665, 126.9780, "서울사랑상품권"), "달빛야장에서 멀면 안 됨");
  }
}
