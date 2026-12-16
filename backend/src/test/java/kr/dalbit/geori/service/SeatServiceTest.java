package kr.dalbit.geori.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import kr.dalbit.geori.domain.Booking;
import org.junit.jupiter.api.Test;

class SeatServiceTest {
  @Test
  void bookingKeepsTableUntil20MinutesLate() {
    Booking b = new Booking();
    b.bookAtMin = 1290; // 21:30
    assertTrue(SeatService.keepsTable(b, 1200));
    assertTrue(SeatService.keepsTable(b, 1309));
    assertFalse(SeatService.keepsTable(b, 1310)); // 안 오면 자리를 푼다
    b.visitedAt = LocalDateTime.now();
    assertFalse(SeatService.keepsTable(b, 1200)); // 왔으면 빈 테이블 수에서 이미 빠졌다
    b.visitedAt = null;
    b.cancelledAt = LocalDateTime.now();
    assertFalse(SeatService.keepsTable(b, 1200));
  }
}
