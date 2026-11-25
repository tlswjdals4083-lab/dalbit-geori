package kr.encore.alley;

import static org.junit.jupiter.api.Assertions.*;

import kr.encore.alley.common.Util;
import kr.encore.alley.domain.StoreDay;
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
  void storeQrIsUnguessable() {
    String a = Util.storeQr(7L), b = Util.storeQr(7L);
    assertTrue(a.startsWith("S7-"));
    assertNotEquals(a, b);
    assertTrue(a.matches("[A-Za-z0-9_-]+")); // 주소에 그대로 넣을 수 있는 글자만
  }
}
