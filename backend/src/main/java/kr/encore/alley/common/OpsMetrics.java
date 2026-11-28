package kr.encore.alley.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 운영 지표: 최근 60분의 분당 요청·오류·응답 시간, 느린 API, 최근 서버 오류. 행정 대시보드의 "운영 상태"가 읽는다.
 * shortcut: 서버 메모리에만 두어 재시작하면 비워진다. 운영 단계에서는 로그 수집 서비스로 보낸다.
 */
@Component
@Order(1)
public class OpsMetrics extends OncePerRequestFilter {
  private static final Logger log = LoggerFactory.getLogger(OpsMetrics.class);
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  static final int MINUTES = 60;
  /** 이보다 오래 걸린 응답은 느린 응답으로 센다(ms) */
  static final long SLOW_MS = 1000;

  /** 분 → [요청, 4xx, 5xx, 걸린 시간 합(ms), 느린 응답] */
  private final Map<Long, long[]> perMinute = new ConcurrentHashMap<>();
  /** API(숫자 id는 {id}로) → [요청, 걸린 시간 합, 가장 오래 걸린 시간, 5xx] */
  private final Map<String, long[]> perRoute = new ConcurrentHashMap<>();
  private final Deque<Map<String, Object>> errors = new ArrayDeque<>();
  private final Instant startedAt = Instant.now();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest req) {
    return !req.getRequestURI().startsWith("/api/v1/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
    long t0 = System.nanoTime();
    String route = req.getMethod() + " " + req.getRequestURI().replaceAll("/\\d+", "/{id}").replaceAll("/m/[^/]+", "/m/{token}");
    Throwable fail = null;
    try {
      chain.doFilter(req, res);
    } catch (IOException | ServletException | RuntimeException ex) {
      fail = ex;
      throw ex;
    } finally {
      record(route, fail != null ? 500 : res.getStatus(), (System.nanoTime() - t0) / 1_000_000, fail);
    }
  }

  void record(String route, int status, long ms, Throwable fail) {
    long minute = System.currentTimeMillis() / 60_000;
    long[] m = perMinute.computeIfAbsent(minute, k -> new long[5]);
    synchronized (m) {
      m[0]++;
      if (status >= 400 && status < 500) m[1]++;
      if (status >= 500) m[2]++;
      m[3] += ms;
      if (ms >= SLOW_MS) m[4]++;
    }
    perMinute.keySet().removeIf(k -> k < minute - MINUTES);
    if (perRoute.size() < 500) { // 경로를 마구 만들어 메모리를 채우는 것 방지
      long[] r = perRoute.computeIfAbsent(route, k -> new long[4]);
      synchronized (r) {
        r[0]++;
        r[1] += ms;
        r[2] = Math.max(r[2], ms);
        if (status >= 500) r[3]++;
      }
    }
    if (status >= 500) {
      String why = fail == null ? "" : fail.getClass().getSimpleName() + (fail.getMessage() == null ? "" : ": " + fail.getMessage());
      log.warn("서버 오류 {} {} {}", status, route, why);
      synchronized (errors) {
        errors.addFirst(Map.of("at", LocalTime.now(SEOUL).truncatedTo(ChronoUnit.SECONDS).toString(), "route", route, "status", status,
            "message", why.length() > 200 ? why.substring(0, 200) : why));
        while (errors.size() > 20) errors.removeLast();
      }
    }
  }

  /** 행정 화면용 요약 */
  public Map<String, Object> snapshot() {
    long now = System.currentTimeMillis() / 60_000;
    long req = 0, c4 = 0, c5 = 0, ms = 0, slow = 0, last5 = 0, last5err = 0;
    List<Map<String, Object>> series = new ArrayList<>();
    for (long k = now - MINUTES + 1; k <= now; k++) {
      long[] m = perMinute.getOrDefault(k, new long[5]);
      req += m[0]; c4 += m[1]; c5 += m[2]; ms += m[3]; slow += m[4];
      if (k > now - 5) { last5 += m[0]; last5err += m[2]; }
      series.add(Map.of("minute", k - now, "requests", m[0], "errors", m[2]));
    }
    List<Map<String, Object>> routes = new ArrayList<>();
    perRoute.forEach((k, r) -> routes.add(Map.of("route", k, "count", r[0], "avgMs", r[0] == 0 ? 0 : r[1] / r[0], "maxMs", r[2], "errors", r[3])));
    routes.sort(Comparator.comparingLong((Map<String, Object> r) -> (long) r.get("avgMs")).reversed());
    List<Map<String, Object>> errs;
    synchronized (errors) { errs = new ArrayList<>(errors); }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("upMinutes", ChronoUnit.MINUTES.between(startedAt, Instant.now()));
    out.put("requests", req);
    out.put("clientErrors", c4);
    out.put("serverErrors", c5);
    out.put("avgMs", req == 0 ? 0 : ms / req);
    out.put("slow", slow);
    // 최근 5분 서버 오류가 요청의 5%를 넘으면 경고(사람이 먼저 알아채게)
    out.put("alert", last5 >= 20 && last5err * 20 > last5 ? "최근 5분 서버 오류가 " + last5err + "건이에요" : null);
    out.put("series", series);
    out.put("slowRoutes", routes.subList(0, Math.min(5, routes.size())));
    out.put("recentErrors", errs);
    return out;
  }
}
