package kr.dalbit.geori.api;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import kr.dalbit.geori.service.EventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/**
 * 서울 행사 한눈에 보기: 서울시 문화행사 정보(culturalEventInfo, 일반 인증키)에서
 * 진행 중이거나 60일 안에 시작하는 축제·공연을 골라 보여 주고, 예매 링크로 넘긴다. 1시간 캐시.
 */
@RestController
@RequestMapping("/api/v1/seoul-events")
public class SeoulEventsApi {
  private static final Logger log = LoggerFactory.getLogger(SeoulEventsApi.class);

  /** 수만 명이 모이는 큰 장소(대형 표시와 정렬에만 쓴다) */
  static final List<String> BIG_PLACES = List.of("잠실", "올림픽", "KSPO", "체조경기장", "고척", "상암", "월드컵경기장",
      "여의도", "한강공원", "광화문", "서울광장", "청계", "노들섬", "뚝섬", "DDP", "동대문디자인플라자", "인스파이어", "코엑스");

  private final String key;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final JsonMapper json = JsonMapper.builder().build();
  private volatile List<Map<String, Object>> cache = List.of();
  private volatile Instant cachedAt = Instant.EPOCH;

  public SeoulEventsApi(@Value("${SEOUL_API_KEY:}") String key) {
    this.key = key == null ? "" : key.strip();
  }

  @GetMapping
  public Map<String, Object> list(@RequestParam(defaultValue = "all") String type) {
    List<Map<String, Object>> all = load();
    List<Map<String, Object>> out = all.stream().filter(e -> switch (type) {
      case "big" -> (boolean) e.get("big");
      case "festival" -> ((String) e.get("category")).startsWith("축제");
      case "show" -> !((String) e.get("category")).startsWith("축제");
      default -> true;
    }).toList();
    return Map.of("count", out.size(), "events", out, "source", "서울시 문화행사 정보", "updatedAt", cachedAt.toString());
  }

  /** 받아 둔 목록(없으면 새로 받는다) */
  public List<Map<String, Object>> cached() {
    return cache.isEmpty() ? load() : cache;
  }

  @SuppressWarnings("unchecked")
  public synchronized List<Map<String, Object>> load() {
    if (key.isEmpty()) return List.of();
    if (cachedAt.isAfter(Instant.now().minusSeconds(3600)) && !cache.isEmpty()) return cache;
    LocalDate today = LocalDate.now(EventService.SEOUL), until = today.plusDays(60);
    List<Map<String, Object>> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    try {
      for (int from = 1; from <= 3000; from += 1000) {
        String url = "http://openapi.seoul.go.kr:8088/" + key + "/json/culturalEventInfo/" + from + "/" + (from + 999) + "/";
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build(),
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        Map<String, Object> root = (Map<String, Object>) ((Map<String, Object>) json.readValue(res.body(), Map.class)).get("culturalEventInfo");
        if (root == null) break;
        for (Map<String, Object> r : (List<Map<String, Object>>) root.get("row")) {
          String cat = s(r.get("CODENAME"));
          boolean festival = cat.startsWith("축제"), show = List.of("콘서트", "뮤지컬/오페라", "클래식", "국악").contains(cat);
          if (!festival && !show) continue;
          LocalDate start = date(r.get("STRTDATE")), end = date(r.get("END_DATE"));
          if (start == null || end == null || end.isBefore(today) || start.isAfter(until)) continue;
          String title = s(r.get("TITLE"));
          if (!seen.add(title + start)) continue;
          String place = s(r.get("PLACE"));
          String org = s(r.get("ORG_LINK")), home = s(r.get("HMPG_ADDR"));
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("title", title);
          m.put("category", cat);
          m.put("place", place);
          m.put("gu", s(r.get("GUNAME")));
          m.put("start", start.toString());
          m.put("end", end.toString());
          m.put("dateText", s(r.get("DATE")));
          m.put("time", s(r.get("PRO_TIME")));
          double[] coord = seoulCoord(num(r.get("LAT")), num(r.get("LOT")));
          m.put("lat", coord == null ? null : coord[0]);
          m.put("lng", coord == null ? null : coord[1]);
          m.put("free", "무료".equals(s(r.get("IS_FREE"))));
          m.put("fee", s(r.get("USE_FEE")));
          m.put("image", s(r.get("MAIN_IMG")));
          m.put("ticketUrl", org.startsWith("http") ? org : null);
          m.put("infoUrl", home.startsWith("http") ? home : null);
          m.put("big", BIG_PLACES.stream().anyMatch(place::contains));
          m.put("ongoing", !start.isAfter(today));
          out.add(m);
        }
        if (from + 999 >= ((Number) root.get("list_total_count")).intValue()) break;
      }
    } catch (Exception e) {
      log.warn("문화행사 불러오기 실패: {}", e.getMessage());
      return cache;
    }
    // 대형 → 진행 중 → 시작일 순
    out.sort(Comparator.comparing((Map<String, Object> m) -> !(boolean) m.get("big"))
        .thenComparing(m -> !(boolean) m.get("ongoing"))
        .thenComparing(m -> (String) m.get("start")));
    cache = out;
    cachedAt = Instant.now();
    log.info("서울 행사 {}건 불러옴", out.size());
    return out;
  }

  static String s(Object o) {
    return o == null ? "" : String.valueOf(o).strip();
  }

  static Double num(Object o) {
    try { return Double.valueOf(s(o)); } catch (Exception e) { return null; }
  }

  /** 서울권 좌표 검증(위도 36.8~38.2, 경도 126.2~127.8). LAT/LOT이 뒤바뀐 행은 자동 보정한다. */
  public static double[] seoulCoord(Double lat, Double lng) {
    if (lat == null || lng == null) return null;
    if (isSeoulLat(lat) && isSeoulLng(lng)) return new double[] {lat, lng};
    if (isSeoulLat(lng) && isSeoulLng(lat)) return new double[] {lng, lat};
    return null;
  }

  private static boolean isSeoulLat(double v) {
    return v >= 36.8 && v <= 38.2;
  }

  private static boolean isSeoulLng(double v) {
    return v >= 126.2 && v <= 127.8;
  }

  static LocalDate date(Object o) {
    String v = s(o);
    return v.length() >= 10 ? LocalDate.parse(v.substring(0, 10)) : null;
  }
}
