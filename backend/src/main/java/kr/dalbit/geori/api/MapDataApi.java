package kr.dalbit.geori.api;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.service.SeoulDataService;
import kr.dalbit.geori.service.SubwayRouteService;
import org.springframework.web.bind.annotation.*;

/** 지도용 자료: 행사장 주변 실시간 혼잡 원, 지하철 노선을 따라가는 길 */
@RestController
@RequestMapping("/api/v1")
public class MapDataApi {
  /** 여의도 행사장 주변에서 실시간 도시데이터가 나오는 곳: 장소명, 보여줄 이름, 중심, 반경(m) */
  record Zone(String area, String label, double lat, double lng, int radius) {}
  static final List<Zone> ZONES = List.of(
      new Zone("여의도한강공원", "여의도한강공원", 37.5284, 126.9330, 550),
      new Zone("여의도", "여의도 업무지구", 37.5219, 126.9245, 600),
      new Zone("여의서로", "여의서로", 37.5303, 126.9178, 350),
      new Zone("영등포 타임스퀘어", "영등포 타임스퀘어", 37.5171, 126.9033, 400),
      new Zone("노량진", "노량진", 37.5133, 126.9426, 450),
      new Zone("노들섬", "노들섬", 37.5176, 126.9583, 300),
      new Zone("용산역", "용산역", 37.5299, 126.9648, 450),
      new Zone("이촌한강공원", "이촌한강공원", 37.5175, 126.9720, 500));

  private final SeoulDataService seoul;
  private final SubwayRouteService subway;
  private final kr.dalbit.geori.service.LastTrainService lastTrains;

  public MapDataApi(SeoulDataService seoul, SubwayRouteService subway, kr.dalbit.geori.service.LastTrainService lastTrains) {
    this.lastTrains = lastTrains;
    this.seoul = seoul;
    this.subway = subway;
  }

  /** 장소마다 5분 캐시라 자주 불러도 서울시 API를 매번 부르지 않는다 */
  @GetMapping("/map/congestion")
  public Map<String, Object> congestion() {
    List<CompletableFuture<Map<String, Object>>> jobs = ZONES.stream().map(z -> CompletableFuture.supplyAsync(() -> {
      Map<String, Object> c = seoul.city(z.area());
      Object lvl = c.get("congest");
      if (lvl == null || String.valueOf(lvl).isBlank()) return (Map<String, Object>) null;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("name", z.label());
      m.put("lat", z.lat());
      m.put("lng", z.lng());
      m.put("radius", z.radius());
      m.put("level", lvl);
      m.put("rank", SeoulDataService.congestRank(String.valueOf(lvl)));
      m.put("pplMin", c.get("pplMin"));
      m.put("pplMax", c.get("pplMax"));
      m.put("time", c.get("time"));
      return m;
    })).toList();
    List<Map<String, Object>> zones = jobs.stream().map(CompletableFuture::join).filter(Objects::nonNull).toList();
    return Map.of("zones", zones, "source", "서울시 실시간 도시데이터");
  }

  @GetMapping("/route/subway")
  public Map<String, Object> subway(@RequestParam String from, @RequestParam double fromLat, @RequestParam double fromLng,
      @RequestParam String to, @RequestParam double toLat, @RequestParam double toLng) {
    if (from.length() > 30 || to.length() > 30) throw ApiException.bad("BAD_STATION", "역 이름을 확인해 주세요");
    SubwayRouteService.Route r = lastTrains.preferredRoute(from, fromLat, fromLng, to, toLat, toLng);
    return Map.of("segments", r.segments(), "stops", r.stops(), "transfers", r.transfers(), "source", r.source());
  }

}
