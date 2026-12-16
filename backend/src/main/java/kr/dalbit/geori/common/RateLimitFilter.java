package kr.dalbit.geori.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청 횟수 제한. 기기 번호는 저장소를 지우면 새로 생기므로, 한 곳(IP)에서 새 기기를 마구 만들어 테이블을 묶어 두는 일을 막는다.
 * 행사장에서는 통신사 공유 IP 뒤에 사람이 많이 몰리므로 IP 한도는 넉넉히, 기기 한도는 빡빡하게 둔다.
 * shortcut: 서버 한 대의 메모리에만 센다. 서버를 여러 대로 늘리면 Redis 같은 공유 저장소로 옮긴다.
 */
@Component
@Order(2)
public class RateLimitFilter extends OncePerRequestFilter {
  /** 이름 → [한도, 창 길이(초)] */
  static final Map<String, int[]> RULES = Map.of(
      "ip", new int[] {6000, 60},       // 모든 API, IP 하나당 1분에 6000번(한 대가 1분에 45번쯤 새로 고쳐서, 같은 와이파이 130대까지)
      "hold-ip", new int[] {60, 60},    // 자리 맡기·줄 서기, IP 하나당 1분에 60번
      "hold-dev", new int[] {6, 60},    // 자리 맡기·줄 서기, 기기 하나당 1분에 6번
      "consent-ip", new int[] {300, 3600}); // 새 기기 등록(동의), IP 하나당 1시간에 300번

  private final Map<String, long[]> windows = new ConcurrentHashMap<>();

  /** 창 안의 횟수를 하나 늘리고, 한도를 넘었으면 false */
  public boolean allow(String rule, String key, long nowSec) {
    int[] r = RULES.get(rule);
    if (windows.size() > 100_000) windows.clear(); // 아무 값이나 넣어 메모리를 채우는 것 방지
    long[] w = windows.compute(rule + ":" + key, (k, v) -> v == null || nowSec - v[0] >= r[1] ? new long[] {nowSec, 1} : new long[] {v[0], v[1] + 1});
    return w[1] <= r[0];
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest req) {
    return !req.getRequestURI().startsWith("/api/v1/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
    long now = System.currentTimeMillis() / 1000;
    String ip = req.getRemoteAddr(); // forward-headers-strategy=framework: 프록시 뒤의 실제 손님 주소
    String path = req.getRequestURI();
    boolean post = "POST".equals(req.getMethod());
    boolean seat = post && (path.endsWith("/holds") || path.endsWith("/queue"));
    String dev = req.getHeader("X-Device-Id");
    boolean ok = allow("ip", ip, now)
        && (!seat || allow("hold-ip", ip, now))
        && (!seat || dev == null || allow("hold-dev", dev, now))
        && (!(post && path.endsWith("/consents")) || allow("consent-ip", ip, now));
    if (!ok) {
      res.setStatus(429);
      res.setContentType("application/json;charset=UTF-8");
      res.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"요청이 너무 많아요. 잠시 뒤 다시 해 주세요\"}");
      return;
    }
    chain.doFilter(req, res);
  }
}
