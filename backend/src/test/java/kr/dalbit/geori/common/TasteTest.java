package kr.dalbit.geori.common;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.Map;
import kr.dalbit.geori.service.TasteService;
import org.junit.jupiter.api.Test;

class TasteTest {
  static Map<String, Object> ev(String cat, String title, String start, String end, String time) {
    return Map.of("category", cat, "title", title, "start", start, "end", end, "time", time);
  }

  @Test
  void 장르와_평일주말_시간대로_고른다() {
    LocalDate mon = LocalDate.of(2026, 12, 14); // 월요일
    var weekdayNight = ev("콘서트", "겨울 콘서트", "2026-12-15", "2026-12-15", "19:30");
    assertTrue(TasteService.matches("kpop|저녁|", weekdayNight, mon));
    assertFalse(TasteService.matches("kpop||낮,저녁", weekdayNight, mon)); // 평일 행사인데 주말만 됨
    assertFalse(TasteService.matches("jazz|저녁|", weekdayNight, mon)); // 장르가 다름
    assertTrue(TasteService.matches("jazz||", ev("콘서트", "재즈 나이트", "2026-12-19", "2026-12-19", ""), mon)); // 제목 낱말
    assertTrue(TasteService.matches("festival||낮", ev("축제-문화/예술", "겨울 축제", "2026-12-01", "2026-12-31", "오후 2시"), mon));
    assertFalse(TasteService.matches("festival||밤", ev("축제-문화/예술", "겨울 축제", "2026-12-01", "2026-12-31", "오후 2시"), mon));
  }
}
