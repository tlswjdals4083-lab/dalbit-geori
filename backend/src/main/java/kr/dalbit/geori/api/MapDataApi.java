package kr.dalbit.geori.api;

import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.service.SubwayRouteService;
import org.springframework.web.bind.annotation.*;

/** 지도용 자료: 지하철 노선을 따라가는 길 */
@RestController
@RequestMapping("/api/v1")
public class MapDataApi {
  private final SubwayRouteService subway;
  private final kr.dalbit.geori.service.LastTrainService lastTrains;

  public MapDataApi(SubwayRouteService subway, kr.dalbit.geori.service.LastTrainService lastTrains) {
    this.lastTrains = lastTrains;
    this.subway = subway;
  }

  @GetMapping("/route/subway")
  public Map<String, Object> subway(@RequestParam String from, @RequestParam double fromLat, @RequestParam double fromLng,
      @RequestParam String to, @RequestParam double toLat, @RequestParam double toLng) {
    if (from.length() > 30 || to.length() > 30) throw ApiException.bad("BAD_STATION", "역 이름을 확인해 주세요");
    SubwayRouteService.Route r = lastTrains.preferredRoute(from, fromLat, fromLng, to, toLat, toLng);
    return Map.of("segments", r.segments(), "stops", r.stops(), "transfers", r.transfers(), "source", r.source());
  }

}
