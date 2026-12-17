package kr.dalbit.geori.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import kr.dalbit.geori.domain.Event;
import org.junit.jupiter.api.Test;

class SettlementServiceTest {
  private static Event event(long id, String date) {
    Event e = new Event();
    e.id = id;
    e.serviceDate = LocalDate.parse(date);
    return e;
  }

  @Test
  void 손님이_처음_다녀간_행사만_무료() {
    Event a = event(1, "2026-09-05"), b = event(2, "2026-09-05"), c = event(3, "2026-08-01");
    assertTrue(SettlementService.isFirst(a, List.of(a, b)));
    assertFalse(SettlementService.isFirst(b, List.of(a, b)));
    assertTrue(SettlementService.isFirst(b, List.of(b)));
    assertFalse(SettlementService.isFirst(a, List.of(a, c))); // 번호가 늦어도 날짜가 빠르면 먼저
    assertTrue(SettlementService.isFirst(a, List.of())); // 아직 아무도 안 온 가게
  }
}
