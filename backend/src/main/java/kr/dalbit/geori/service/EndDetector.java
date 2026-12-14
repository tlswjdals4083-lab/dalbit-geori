package kr.dalbit.geori.service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import kr.dalbit.geori.domain.Event;
import kr.dalbit.geori.domain.Repos.EventRepo;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 행사 종료 감지(기획안 3-1). 실시간 행사의 행사장 도시데이터를 5분마다 모아, 주변 역 최근 10분 승차가 급증하면서
 * 장소 인구가 최고치에서 내려오는 첫 시각을 "감지 시각"으로 남긴다. 종료 처리는 하지 않고, 행정 화면에서 예정·실제 종료와
 * 견줘 감지 규칙을 검증하는 데 쓴다. 5분 단위 과거 도시데이터는 공개되지 않아, 검증은 실제 행사를 돌리며 쌓는다.
 */
@Service
public class EndDetector {
  public record Reading(LocalDateTime at, int people, int boardings10) {}

  /** 승차가 앞선 30분 평균의 이 배수 이상이면 급증 */
  static final double SURGE = 2.0;
  /** 장소 인구가 최고치의 이 비율 아래면 빠지기 시작 */
  static final double DROP = 0.9;

  private final EventRepo events;
  private final SeoulDataService seoul;
  private final Map<Long, List<Reading>> series = new ConcurrentHashMap<>();

  public EndDetector(EventRepo events, SeoulDataService seoul) {
    this.events = events;
    this.seoul = seoul;
  }

  /** 순수 규칙: notBefore 이후 처음으로 급증 + 인구 감소가 함께 보인 시각. 없으면 null. */
  public static LocalDateTime detect(List<Reading> rs, LocalDateTime notBefore) {
    int peak = 0, low = Integer.MAX_VALUE;
    for (int i = 0; i < rs.size(); i++) {
      Reading r = rs.get(i);
      peak = Math.max(peak, r.people());
      double sum = 0;
      int n = 0;
      for (int j = i - 1; j >= 0 && !rs.get(j).at().isBefore(r.at().minusMinutes(30)); j--) {
        sum += rs.get(j).boardings10();
        n++;
      }
      // 인구는 500명 단위 구간이라 행사 중에도 한 칸씩 오르내린다(12/5 잠실: 3,000↔3,500). 그동안 본 적 없는 최저치여야 빠지는 것으로 본다.
      boolean newLow = r.people() < low;
      low = Math.min(low, r.people());
      if (n < 2 || r.at().isBefore(notBefore)) continue;
      double avg = sum / n;
      if (avg > 0 && r.boardings10() >= SURGE * avg && r.people() <= DROP * peak && newLow) return r.at();
    }
    return null;
  }

  /** 5분마다: 실시간 행사 중 예정 종료 1시간 전부터 2시간 뒤까지만 모은다(도시데이터 호출 수를 아끼려고). */
  @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
  @Transactional
  public void poll() {
    for (Event e : events.findAll()) {
      if (!"live".equals(e.mode) || e.scheduledEnd == null || e.cityArea == null) continue;
      LocalDateTime now = EventService.now(e);
      if (now.isBefore(e.scheduledEnd.minusMinutes(60)) || now.isAfter(e.scheduledEnd.plusMinutes(120))) continue;
      Map<String, Object> c = seoul.city(e.cityArea);
      int people = num(c.get("pplMax")), board = num(c.get("sub10On"));
      if (people == 0 && board == 0) continue;
      List<Reading> l = series.computeIfAbsent(e.id, k -> Collections.synchronizedList(new ArrayList<>()));
      l.add(new Reading(now, people, board));
      if (l.size() > 60) l.remove(0);
      if (e.detectedAt == null) e.detectedAt = detect(new ArrayList<>(l), e.scheduledEnd.minusMinutes(60));
    }
  }

  public List<Reading> readings(Long eventId) {
    return new ArrayList<>(series.getOrDefault(eventId, List.of()));
  }

  /** 시간을 다시 정하면 이전 기록은 버린다 */
  public void clear(Long eventId) {
    series.remove(eventId);
  }

  static int num(Object o) {
    try {
      return o == null ? 0 : (int) Double.parseDouble(String.valueOf(o));
    } catch (NumberFormatException ex) {
      return 0;
    }
  }
}
