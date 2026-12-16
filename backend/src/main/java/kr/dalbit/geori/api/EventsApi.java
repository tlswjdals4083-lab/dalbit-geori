package kr.dalbit.geori.api;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.service.*;
import org.springframework.web.bind.annotation.*;

/**
 * 행사 고르기와 행사장 주변(분산). 등록 행사는 자리 맡기까지 되고, 서울 문화행사는 주변 맛집과 인파만 본다.
 */
@RestController
@RequestMapping("/api/v1")
public class EventsApi {
  private final EventService events;
  private final SeoulEventsApi seoulEvents;
  private final AreaService area;
  private final StoreRepo stores;
  private final StationRepo stations;
  private final ReviewRepo reviews;

  public EventsApi(EventService events, SeoulEventsApi seoulEvents, AreaService area, StoreRepo stores, StationRepo stations, ReviewRepo reviews) {
    this.events = events;
    this.seoulEvents = seoulEvents;
    this.area = area;
    this.stores = stores;
    this.stations = stations;
    this.reviews = reviews;
  }

  /** 행사 목록: 등록 행사(진행 중 → 예정 → 끝남)와 서울 문화행사(좌표 있는 것). q로 이름·장소 검색. */
  @GetMapping("/events")
  public Map<String, Object> list(@RequestParam(defaultValue = "") String q) {
    String k = q.strip();
    if (k.length() > 40) throw ApiException.bad("BAD_QUERY", "검색어는 40자까지예요");
    List<Map<String, Object>> reg = new ArrayList<>();
    for (Event e : events.all()) {
      if (!k.isEmpty() && !(e.name.contains(k) || e.venueName.contains(k))) continue;
      Map<String, Object> m = CitizenApi.status(e);
      m.put("phase", phase(e));
      reg.add(m);
    }
    Map<String, Integer> order = Map.of("ongoing", 0, "upcoming", 1, "ended", 2);
    reg.sort(Comparator.comparingInt(m -> order.get((String) m.get("phase"))));
    List<Map<String, Object>> seoul = seoulEvents.load().stream()
        .filter(e -> e.get("lat") != null && e.get("lng") != null)
        .filter(e -> k.isEmpty() || String.valueOf(e.get("title")).contains(k) || String.valueOf(e.get("place")).contains(k))
        .limit(60).toList();
    return Map.of("registered", reg, "seoul", seoul);
  }

  /** 진행 중: 시작했고 끝난 지 90분이 안 됨(끝나고도 골목에 머무는 시간). 예정: 아직 시작 전. */
  static String phase(Event e) {
    LocalDateTime now = EventService.now(e);
    if (e.endedAt != null && Duration.between(e.endedAt, now).toMinutes() > 90) return "ended";
    if (e.serviceDate.isAfter(now.toLocalDate())) return "upcoming";
    return "ongoing";
  }

  /** 등록 행사의 행사장 주변: 0~2정거장 역과 인파, 나가는 시각별 역 붐빔 어림 */
  @GetMapping("/events/{eventId}/area")
  public Map<String, Object> eventArea(@PathVariable Long eventId) {
    Event e = events.get(eventId);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("venueStation", area.venueStation(e));
    m.put("spots", area.spots(e));
    m.put("leave", e.endedAt == null || Duration.between(e.endedAt, EventService.now(e)).toMinutes() <= 60
        ? AreaService.leave(e, EventService.now(e)) : List.of());
    m.put("leaveNote", "지난 대형 행사(2026 불꽃축제 때 여의도역 승차가 평소의 2.9배)를 기준으로 본 어림이에요");
    return m;
  }

  /** 행사를 고르기 전 지도: 서울 주요 장소의 지금 인파. 손님 위치는 받지 않는다. */
  @GetMapping("/places/crowd")
  public List<AreaService.Crowd> crowd() {
    return area.crowds();
  }

  /** 서울 행사(등록 안 됨)의 주변: 역과 실시간 도시데이터 인파 */
  @GetMapping("/places/area")
  public Map<String, Object> placeArea(@RequestParam double lat, @RequestParam double lng) {
    seoulBounds(lat, lng);
    List<AreaService.Spot> spots = area.spots(lat, lng);
    return Map.of("venueStation", spots.isEmpty() ? "" : spots.get(0).name(), "spots", spots, "leave", List.of());
  }

  /** 서울 행사 주변 등록 가게(읽기만): 자리 맡기는 등록 행사에서만 된다 */
  @GetMapping("/places/stores")
  public List<Map<String, Object>> placeStores(@RequestParam double lat, @RequestParam double lng) {
    seoulBounds(lat, lng);
    List<SubwayRouteService.Near> near = area.near(subwayNearest(lat, lng), lat, lng);
    Map<Long, String> names = new HashMap<>();
    stations.findAll().forEach(s -> names.put(s.id, s.name));
    List<Map<String, Object>> out = new ArrayList<>();
    for (Store s : stores.findAll()) {
      if (!s.active || !"verified".equals(s.verifyStatus)) continue;
      int hop = AreaService.hopOf(s, near, names);
      if (hop < 0) continue;
      String stop = AreaService.stopOf(s, near, names, hop);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("storeId", s.id);
      m.put("name", s.name);
      m.put("category", s.category);
      m.put("group", CitizenApi.groupOf(s.category));
      m.put("photo", CitizenApi.firstPhoto(s));
      m.put("hop", hop);
      m.put("stop", stop);
      m.put("where", Util.exitLabel(stop, s.exitName));
      m.put("lat", s.lat);
      m.put("lng", s.lng);
      m.put("walkMin", s.walkMin);
      m.put("avgPrice", s.avgPrice);
      m.put("benefit", s.benefitHidden ? null : s.benefitText);
      m.put("rating", Math.round(reviews.avgRating(s.id) * 10) / 10.0);
      m.put("reviewCount", reviews.countByStoreId(s.id));
      m.put("status", "info");
      out.add(m);
    }
    out.sort(Comparator.comparingInt((Map<String, Object> m) -> (int) m.get("hop")).thenComparing(m -> (String) m.get("stop")));
    return out;
  }

  private String subwayNearest(double lat, double lng) {
    return area.stationAt(lat, lng);
  }

  static void seoulBounds(double lat, double lng) {
    if (lat < 37.4 || lat > 37.72 || lng < 126.76 || lng > 127.19) throw ApiException.bad("OUT_OF_AREA", "서울 안의 행사만 볼 수 있어요");
  }
}
