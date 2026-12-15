package kr.dalbit.geori.service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import kr.dalbit.geori.common.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import tools.jackson.databind.json.JsonMapper;

/**
 * 걷는 길 경로. 행사장·가게·역처럼 고정된 지점 사이만 계산한다(사람 위치는 보내지 않음).
 * TMAP_APP_KEY가 있으면 T map 보행자 경로(한국 보도 정보), 없으면 OpenStreetMap 공개 보행 경로 서버, 둘 다 안 되면 직선.
 * 같은 구간은 메모리에 저장해 다시 묻지 않는다.
 */
@Service
public class WalkRouteService {
  private static final Logger log = LoggerFactory.getLogger(WalkRouteService.class);
  static final int MAX_CACHE = 5_000;
  static final String FALLBACK_SOURCE = "직선 추정";

  public record Path(List<double[]> points, int meters, int minutes, String source) {}

  private final Map<String, Path> cache = new ConcurrentHashMap<>();
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final JsonMapper json = JsonMapper.builder().build();
  private final String tmapKey;

  public WalkRouteService(@Value("${TMAP_APP_KEY:}") String tmapKey) {
    this.tmapKey = tmapKey == null ? "" : tmapKey.strip();
  }

  /** 자바 기본 HttpClient로 받아 Jackson 3으로 읽는다. */
  @SuppressWarnings("unchecked")
  private Map<String, Object> parse(String body) {
    return json.readValue(body, Map.class);
  }

  static String cacheKey(double fromLat, double fromLng, double toLat, double toLng) {
    return String.format(Locale.ROOT, "%.5f,%.5f>%.5f,%.5f", fromLat, fromLng, toLat, toLng);
  }

  public Path walk(double fromLat, double fromLng, double toLat, double toLng) {
    String key = cacheKey(fromLat, fromLng, toLat, toLng);
    Path cached = cache.get(key);
    if (cached != null) return cached;
    Path computed = compute(fromLat, fromLng, toLat, toLng);
    // 외부 경로 일시 장애로 나온 직선 폴백은 캐시하지 않아 복구 후 바로 실제 경로를 받는다
    if (!FALLBACK_SOURCE.equals(computed.source())) {
      if (cache.size() >= MAX_CACHE) cache.clear();
      cache.put(key, computed);
    }
    return computed;
  }

  private Path compute(double fromLat, double fromLng, double toLat, double toLng) {
    if (!tmapKey.isEmpty()) {
      try { return tmap(fromLat, fromLng, toLat, toLng); } catch (Exception e) { log.warn("T map 경로 실패: {}", e.getMessage()); }
    }
    try { return osm(fromLat, fromLng, toLat, toLng); } catch (Exception e) { log.warn("OSM 경로 실패: {}", e.getMessage()); }
    return straight(fromLat, fromLng, toLat, toLng);
  }

  @SuppressWarnings("unchecked")
  private Path osm(double fLat, double fLng, double tLat, double tLng) {
    String url = String.format(Locale.ROOT,
        "https://routing.openstreetmap.de/routed-foot/route/v1/foot/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
        fLng, fLat, tLng, tLat);
    Map<String, Object> res = parse(send(HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "dalbit-geori-hackathon-demo").GET()));
    Map<String, Object> route = ((List<Map<String, Object>>) res.get("routes")).get(0);
    List<List<Number>> coords = (List<List<Number>>) ((Map<String, Object>) route.get("geometry")).get("coordinates");
    List<double[]> pts = new ArrayList<>();
    for (List<Number> c : coords) pts.add(new double[] {c.get(1).doubleValue(), c.get(0).doubleValue()});
    double m = ((Number) route.get("distance")).doubleValue();
    return new Path(pts, (int) Math.round(m), minutes(m), "OpenStreetMap");
  }

  @SuppressWarnings("unchecked")
  private Path tmap(double fLat, double fLng, double tLat, double tLng) {
    Map<String, Object> body = Map.of("startX", fLng, "startY", fLat, "endX", tLng, "endY", tLat,
        "startName", "출발", "endName", "도착", "reqCoordType", "WGS84GEO", "resCoordType", "WGS84GEO");
    String raw = send(HttpRequest.newBuilder(URI.create("https://apis.openapi.sk.com/tmap/routes/pedestrian?version=1"))
        .header("appKey", tmapKey).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))));
    Map<String, Object> res = parse(raw);
    List<Map<String, Object>> features = (List<Map<String, Object>>) res.get("features");
    List<double[]> pts = new ArrayList<>();
    double meters = 0;
    for (Map<String, Object> f : features) {
      Map<String, Object> props = (Map<String, Object>) f.get("properties");
      if (props != null && props.get("totalDistance") != null) meters = ((Number) props.get("totalDistance")).doubleValue();
      Map<String, Object> g = (Map<String, Object>) f.get("geometry");
      if (!"LineString".equals(g.get("type"))) continue;
      for (List<Number> c : (List<List<Number>>) g.get("coordinates")) pts.add(new double[] {c.get(1).doubleValue(), c.get(0).doubleValue()});
    }
    if (pts.isEmpty()) throw new IllegalStateException("경로 없음");
    return new Path(pts, (int) Math.round(meters), minutes(meters), "T map");
  }

  private String send(HttpRequest.Builder req) {
    try {
      HttpResponse<String> res = http.send(req.timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + res.statusCode());
      return res.body();
    } catch (java.io.IOException | InterruptedException e) {
      throw new IllegalStateException(e.getMessage(), e);
    }
  }

  private Path straight(double fLat, double fLng, double tLat, double tLng) {
    double m = Util.meters(fLat, fLng, tLat, tLng) * 1.3;
    return new Path(List.of(new double[] {fLat, fLng}, new double[] {tLat, tLng}), (int) Math.round(m), minutes(m), FALLBACK_SOURCE);
  }

  /** 분당 67m(시속 4km) */
  static int minutes(double meters) {
    return Math.max(1, (int) Math.ceil(meters / 67.0));
  }
}
