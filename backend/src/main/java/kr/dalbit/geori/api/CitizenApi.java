package kr.dalbit.geori.api;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.service.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 시민 API (C1~C20). 회원가입 없이 X-Device-Id(무작위 UUID)로 구분한다. */
@RestController
@RequestMapping("/api/v1")
public class CitizenApi {
  private final EventService events;
  private final SeatService seats;
  private final RecommendService recs;
  private final ConsentService consents;
  private final StationRepo stations;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final TripRepo trips;
  private final HoldRepo holds;
  private final QueueRepo queue;
  private final ActivityRepo acts;
  private final MenuRepo menus;
  private final ReviewRepo reviews;
  private final WalkRouteService walkRoutes;
  private final SeoulDataService seoul;
  private final StationStatRepo stationStats;
  private final SubwayRouteService subway;
  private final LastTrainService lastTrains;
  private final PushSubRepo pushSubs;
  private final BookingRepo bookings;
  private final DayBookingRepo dayBookings;
  private final AreaService area;
  /** 시연 때만 가게 QR 값을 손님 화면에 내려 "QR 찍기(시연)" 버튼을 쓴다. 실제 운영에선 가게에 가서 찍어야 한다. */
  @org.springframework.beans.factory.annotation.Value("${app.demo-links:true}")
  boolean demoLinks;

  public CitizenApi(EventService events, SeatService seats, RecommendService recs, ConsentService consents,
      StationRepo stations, StoreRepo stores, StoreDayRepo days, TripRepo trips, HoldRepo holds,
      QueueRepo queue, ActivityRepo acts, MenuRepo menus, ReviewRepo reviews, WalkRouteService walkRoutes, SeoulDataService seoul, StationStatRepo stationStats, SubwayRouteService subway, LastTrainService lastTrains, PushSubRepo pushSubs, BookingRepo bookings, AreaService area, DayBookingRepo dayBookings) {
    this.dayBookings = dayBookings;
    this.pushSubs = pushSubs;
    this.bookings = bookings;
    this.area = area;
    this.subway = subway;
    this.lastTrains = lastTrains;
    this.events = events;
    this.seats = seats;
    this.recs = recs;
    this.consents = consents;
    this.stations = stations;
    this.stores = stores;
    this.days = days;
    this.trips = trips;
    this.holds = holds;
    this.queue = queue;
    this.acts = acts;
    this.menus = menus;
    this.reviews = reviews;
    this.walkRoutes = walkRoutes;
    this.seoul = seoul;
    this.stationStats = stationStats;
  }

  static String device(String id) {
    if (!Util.isUuid(id)) throw ApiException.bad("BAD_DEVICE_ID", "기기 ID 형식이 아니에요");
    return id;
  }

  // ---------- 동의 (C1~C3) ----------

  @GetMapping("/policies/current")
  public Map<String, Object> policies() {
    return Map.of("version", ConsentService.VERSION, "citizen", ConsentService.CITIZEN_DOCS,
        "merchant", ConsentService.MERCHANT_DOCS);
  }

  public record ConsentReq(List<ConsentService.Item> items) {}

  @PostMapping("/consents")
  @Transactional
  public Map<String, Object> consent(@RequestHeader("X-Device-Id") String dev, @RequestBody ConsentReq req) {
    consents.record("device", device(dev), req.items(), ConsentService.CITIZEN_DOCS);
    return Map.of("ok", true);
  }

  @GetMapping("/consents/me")
  public Map<String, Object> myConsent(@RequestHeader("X-Device-Id") String dev) {
    return Map.of("required", consents.hasRequired("device", device(dev), ConsentService.CITIZEN_DOCS),
        "version", ConsentService.VERSION);
  }

  /** 내 기록 지우기 (F-C16): 경로, 홀드, 대기, 활동 기록을 지우고 철회 기록만 남긴다. */
  @DeleteMapping("/me")
  @Transactional
  public Map<String, Object> deleteMe(@RequestHeader("X-Device-Id") String dev) {
    String d = device(dev);
    trips.deleteByDeviceId(d);
    holds.deleteByDeviceId(d);
    queue.deleteByDeviceId(d);
    acts.deleteByDeviceId(d);
    reviews.deleteByDeviceId(d);
    bookings.deleteByDeviceId(d);
    dayBookings.deleteByDeviceId(d);
    pushSubs.deleteByDeviceId(d);
    consents.withdrawCitizen(d);
    return Map.of("ok", true);
  }

  // ---------- 행사와 역 (C4~C6) ----------

  /** 추천 동선이 타는 덜 붐비는 역(시연값). 실제로는 동선 API가 정한다. */
  static final Map<String, Object> CALM_BOARD = Map.of("name", "여의나루", "lat", 37.5271, "lng", 126.9329);

  /** 행사마다 덜 붐비는 탈 역: 여의도는 여의나루, 다른 행사는 1정거장 역 중 첫 번째(없으면 행사장 역) */
  Map<String, Object> calmBoard(Event e) {
    String origin = area.venueStation(e);
    if ("여의도".equals(origin)) return CALM_BOARD;
    return area.near(origin, e.venueLat, e.venueLng).stream().filter(n -> n.hop() == 1).findFirst()
        .or(() -> area.near(origin, e.venueLat, e.venueLng).stream().findFirst())
        .map(n -> Map.<String, Object>of("name", n.name(), "lat", n.lat(), "lng", n.lng())).orElse(CALM_BOARD);
  }

  @GetMapping("/events/current")
  public Map<String, Object> current(@RequestParam(required = false) Long eventId) {
    Event e = eventId == null ? events.current() : events.get(eventId);
    Map<String, Object> m = status(e);
    stations.findById(e.originStationId).ifPresent(o -> m.put("originStation", Map.of("name", o.name, "lat", o.lat, "lng", o.lng, "lineColor", o.lineColor)));
    m.put("calmBoard", calmBoard(e));
    Map<String, Object> live = seoul.city(e.cityArea);
    if (!live.isEmpty()) {
      Map<String, Object> l = new LinkedHashMap<>();
      for (String k : List.of("area", "congest", "time", "temp", "rainMsg", "pm10", "alerts")) l.put(k, live.get(k));
      m.put("live", l);
    }
    return m;
  }

  public static Map<String, Object> status(Event e) {
    LocalDateTime now = EventService.now(e);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("eventId", e.id);
    m.put("name", e.name);
    m.put("venue", e.venueName);
    m.put("venueLat", e.venueLat);
    m.put("venueLng", e.venueLng);
    m.put("serviceDate", e.serviceDate.toString());
    m.put("mode", e.mode);
    m.put("now", now.truncatedTo(ChronoUnit.SECONDS).toString());
    m.put("nowText", EventService.hhmm(e, now));
    m.put("scheduledEnd", EventService.hhmm(e, e.scheduledEnd));
    m.put("scheduledStart", EventService.hhmm(e, e.scheduledStart));
    // 행정 화면의 시간 입력칸용(초 없이)
    m.put("startAt", e.scheduledStart == null ? null : e.scheduledStart.truncatedTo(ChronoUnit.MINUTES).toString());
    m.put("endAt", e.scheduledEnd == null ? null : e.scheduledEnd.truncatedTo(ChronoUnit.MINUTES).toString());
    m.put("started", e.scheduledStart == null || !now.isBefore(e.scheduledStart));
    m.put("detectedAt", EventService.hhmm(e, e.detectedAt));
    m.put("perkTest", e.perkTest);
    m.put("ended", e.endedAt != null);
    m.put("endedAt", EventService.hhmm(e, e.endedAt));
    m.put("endSource", e.endSource);
    m.put("simSpeed", e.simSpeed);
    m.put("simPaused", e.simPaused);
    m.put("ticketUrl", e.ticketUrl);
    m.put("simOriginAt", e.simOriginAt == null ? null : e.simOriginAt.toString());
    m.put("phase", EventsApi.phase(e)); // upcoming이면 손님 화면이 미리 예약 모드
    return m;
  }

  /** estimated: 서울시 역 정보로 자동으로 넣은 역이라 막차가 어림값이다(화면에 "어림"으로 표시) */
  /** lastTrainReal: 서울시 역 시간표로 계산한 실제 막차. lastTrainArrive: 그 막차로 내릴 역에 닿는 시각 */
  public record StationDto(Long id, String name, String line, String lineColor, double lat, double lng, String lastTrain, boolean estimated,
      boolean lastTrainReal, String lastTrainArrive) {}

  static StationDto dto(Station s) {
    return new StationDto(s.id, s.name, s.line, s.lineColor, s.lat, s.lng, s.lastTrainMin == 0 ? null : Util.hhmm(s.lastTrainMin), Boolean.TRUE.equals(s.estimated),
        String.valueOf(s.lastTrainSource).startsWith("timetable"), s.lastTrainArriveMin == null ? null : Util.hhmm(s.lastTrainArriveMin));
  }

  /** 지하철 구간 이름: "5호선 광화문 방향" 또는 "5호선 → 2호선, 왕십리에서 갈아타기" */
  String rideLabel(String boardName, double bLat, double bLng, Station dest, Station origin) {
    SubwayRouteService.Route r = lastTrains.preferredRoute(boardName, bLat, bLng, dest.name, dest.lat, dest.lng);
    if (r.segments().isEmpty() || !r.source().startsWith("서울시")) return origin.line + " " + dest.name + " 방향";
    List<LastTrainService.Leg> legs = LastTrainService.legs(r.segments()); // 9호선 → 9호선(연장)처럼 이름만 바뀌는 곳은 갈아타기가 아니다
    if (legs.size() == 1) return legs.get(0).line().replaceAll("\\(.*\\)", "") + " " + dest.name + " 방향";
    List<String> lines = legs.stream().map(l -> l.line().replaceAll("\\(.*\\)", "")).toList();
    List<String> at = legs.stream().skip(1).map(LastTrainService.Leg::from).toList();
    return String.join(" → ", lines) + ", " + String.join("·", at) + "에서 갈아타기";
  }

  @GetMapping("/events/{eventId}/stations")
  public List<StationDto> stations(@PathVariable Long eventId) {
    Event e = events.get(eventId);
    return stations.findAll().stream().filter(s -> !s.id.equals(e.originStationId)).map(CitizenApi::dto).toList();
  }

  /**
   * 고정된 두 지점(행사장·가게·역) 사이 걷는 길. 아무 좌표나 받으면 부를 때마다 T map 한도를 쓰고 서버 캐시가 끝없이
   * 커지므로, 두 끝이 모두 이 지점들 30m 안일 때만 찾는다.
   */
  @GetMapping("/route/walk")
  public Map<String, Object> walk(@RequestParam double fromLat, @RequestParam double fromLng, @RequestParam double toLat, @RequestParam double toLng) {
    if (!knownPoint(fromLat, fromLng) || !knownPoint(toLat, toLng))
      throw ApiException.bad("UNKNOWN_POINT", "행사장·가게·역 사이의 길만 찾을 수 있어요");
    WalkRouteService.Path r = walkRoutes.walk(fromLat, fromLng, toLat, toLng);
    return Map.of("points", r.points(), "meters", r.meters(), "minutes", r.minutes(), "source", r.source());
  }

  boolean knownPoint(double lat, double lng) {
    if (events.all().stream().anyMatch(e -> Util.meters(lat, lng, e.venueLat, e.venueLng) < 30)
        || Util.meters(lat, lng, (double) CALM_BOARD.get("lat"), (double) CALM_BOARD.get("lng")) < 30) return true;
    return stores.findAll().stream().anyMatch(s -> Util.meters(lat, lng, s.lat, s.lng) < 30)
        || stations.findAll().stream().anyMatch(s -> Util.meters(lat, lng, s.lat, s.lng) < 30);
  }

  /** 지도에서 누른 곳의 가장 가까운 역 (F-C02). 좌표는 저장하지 않는다(R-21). */
  @GetMapping("/places/nearest-station")
  public Map<String, Object> nearest(@RequestParam double lat, @RequestParam double lng, @RequestParam Long eventId) {
    Event e = events.get(eventId);
    List<Map<String, Object>> list = stations.findAll().stream()
        .filter(s -> !s.id.equals(e.originStationId))
        .sorted(Comparator.comparingDouble(s -> Util.meters(lat, lng, s.lat, s.lng)))
        .limit(3)
        .map(s -> Map.<String, Object>of("station", dto(s), "meters", Math.round(Util.meters(lat, lng, s.lat, s.lng))))
        .toList();
    if ((long) list.get(0).get("meters") > 2000)
      throw ApiException.notFound("NO_STATION_NEARBY", "2km 안에 이용할 수 있는 역이 없어요. 역 이름으로 찾아 주세요");
    return Map.of("primary", list.get(0), "alternatives", list.subList(1, list.size()));
  }

  // ---------- 동선과 귀갓길 (C7~C9) ----------

  public record RouteReq(Long destinationStationId, String routeKind) {}

  /**
   * 동선 후보 (F-C03, F-S09). ODsay 연결 전까지는 역 데이터로 두 가지를 계산한다: 덜 붐비는 역으로 걸어가는 추천 동선,
   * 가장 가까운 역에서 타는 가장 빠른 동선.
   */
  @PostMapping("/events/{eventId}/routes")
  public Map<String, Object> routes(@PathVariable Long eventId, @RequestBody RouteReq req) {
    Event e = events.get(eventId);
    Station dest = stations.findById(req.destinationStationId())
        .orElseThrow(() -> ApiException.notFound("STATION_NOT_FOUND", "역을 찾을 수 없어요"));
    Station origin = stations.findById(e.originStationId).orElseThrow();
    Map<String, Board> b = boards(e);
    List<Map<String, Object>> options = new ArrayList<>();
    for (String kind : List.of("recommended", "fastest")) {
      Board bd = b.get(kind);
      if ("fastest".equals(kind) && bd.name().equals(b.get("recommended").name())) continue; // 같은 역이면 하나로
      int walk = walkRoutes.walk(e.venueLat, e.venueLng, bd.lat(), bd.lng()).minutes();
      int ride = dest.rideMin + (bd.name().equals(origin.name) ? 0 : 1);
      Map<String, Object> o = new LinkedHashMap<>();
      o.put("kind", kind);
      o.put("title", "recommended".equals(kind) ? "추천 동선" : "가장 빠른 동선");
      o.put("totalMin", walk + ride + 5);
      o.put("board", bd.dto());
      o.put("summary", bd.name() + "역까지 걸어서 " + walk + "분" + (bd.congest().isEmpty() ? "" : ", 지금 " + bd.congest()));
      o.put("note", bd.note());
      o.put("legs", List.of(leg("walk", bd.name() + "역까지 걷기", walk, null), leg("subway", rideLabel(bd.name(), bd.lat(), bd.lng(), dest, origin), ride, dest.lineColor), leg("walk", dest.name + "역에서 집까지", 5, null)));
      options.add(o);
    }
    return Map.of("destination", dto(dest), "lastTrain", Util.hhmm(dest.lastTrainMin), "lastTrainEstimated", Boolean.TRUE.equals(dest.estimated), "options", options,
        "source", seoul.enabled() ? "혼잡도: 서울 실시간 도시데이터" : "시연용 계산");
  }

  /** 타는 역 후보. 가장 빠른 = 출발역, 추천 = 지금 덜 붐비고 무정차가 아닌 역 */
  public record Board(String name, double lat, double lng, String congest, String note) {
    Map<String, Object> dto() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("name", name);
      m.put("lat", lat);
      m.put("lng", lng);
      m.put("congest", congest);
      m.put("note", note);
      return m;
    }
  }

  Map<String, Board> boards(Event e) {
    Station origin = stations.findById(e.originStationId).orElseThrow();
    String oc = String.valueOf(seoul.city(e.originCityArea).getOrDefault("congest", ""));
    String cc = String.valueOf(seoul.city(e.cityArea).getOrDefault("congest", ""));
    Board fast = new Board(origin.name, origin.lat, origin.lng, oc, null);
    Map<String, Object> cb = calmBoard(e);
    String calmName = (String) cb.get("name");
    // 역별 승하차 자료에 무정차로 표시된 역은 행사 시간(19~22시)에 추천하지 않는다
    int hour = EventService.now(e).getHour();
    boolean calmBlocked = hour >= 19 && hour < 22 && stationStats.findByEventIdOrderByRatioDesc(e.id).stream()
        .anyMatch(st -> st.blocked && st.station.equals(calmName));
    Board calm = new Board(calmName, (double) cb.get("lat"), (double) cb.get("lng"), cc, null);
    Board rec;
    if (calmBlocked) rec = new Board(fast.name(), fast.lat(), fast.lng(), oc, calmName + "역은 22시까지 무정차라 " + fast.name() + "역에서 타요");
    else if (SeoulDataService.congestRank(cc) > SeoulDataService.congestRank(oc)) rec = new Board(fast.name(), fast.lat(), fast.lng(), oc, calmName + " 쪽이 더 붐벼서 " + fast.name() + "역을 추천해요");
    else rec = calm;
    return Map.of("recommended", rec, "fastest", fast);
  }

  private static Map<String, Object> leg(String mode, String label, int min, String color) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("mode", mode);
    m.put("label", label);
    m.put("minutes", min);
    m.put("color", color);
    return m;
  }

  /** 행사 예매 버튼을 눌렀다는 것만 센다(기기·위치는 남기지 않는다) */
  @PostMapping("/events/{eventId}/ticket-click")
  public Map<String, Object> ticketClick(@PathVariable Long eventId) {
    events.ticketClick(eventId);
    return Map.of("ok", true);
  }

  @PostMapping("/events/{eventId}/trips")
  @Transactional
  public Map<String, Object> createTrip(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @RequestBody RouteReq req) {
    String d = device(dev);
    consents.requireCitizen(d);
    Event e = events.get(eventId);
    Station dest = stations.findById(req.destinationStationId())
        .orElseThrow(() -> ApiException.notFound("STATION_NOT_FOUND", "역을 찾을 수 없어요"));
    Trip t = new Trip();
    t.eventId = e.id;
    t.deviceId = d;
    t.destStationId = dest.id;
    t.routeKind = "fastest".equals(req.routeKind()) ? "fastest" : "recommended";
    Board bd = boards(e).get(t.routeKind);
    t.boardName = bd.name();
    t.boardLat = bd.lat();
    t.boardLng = bd.lng();
    t.createdAt = EventService.now(e);
    trips.save(t);
    return tripDto(t, dest);
  }

  @GetMapping("/events/{eventId}/trips/me")
  public Map<String, Object> myTrip(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    Event e = events.get(eventId);
    Trip t = recs.trip(e, device(dev));
    Station s = stations.findById(t.destStationId).orElseThrow();
    return tripDto(t, s);
  }

  Map<String, Object> tripDto(Trip t, Station dest) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("tripId", t.id);
    m.put("destination", dto(dest));
    m.put("lastTrain", Util.hhmm(dest.lastTrainMin));
    m.put("lastTrainEstimated", Boolean.TRUE.equals(dest.estimated));
    m.put("lastTrainReal", String.valueOf(dest.lastTrainSource).startsWith("timetable"));
    m.put("lastTrainArrive", dest.lastTrainArriveMin == null ? null : Util.hhmm(dest.lastTrainArriveMin));
    m.put("routeKind", t.routeKind == null ? "recommended" : t.routeKind);
    if (t.boardName != null) m.put("board", Map.of("name", t.boardName, "lat", t.boardLat, "lng", t.boardLng));
    return m;
  }

  @GetMapping("/events/{eventId}/recommendations")
  public RecommendService.Result recommend(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    return recs.recommend(events.get(eventId), device(dev));
  }

  // ---------- 업종별 가게 목록 (홈 아이콘 → 목록) ----------

  /** 홈 화면 아이콘 묶음: 업종 값 → 묶음 키 */
  static final Map<String, String[]> GROUPS = new LinkedHashMap<>();
  static {
    GROUPS.put("meat", new String[] {"고깃집", "고깃집", "닭갈비"});
    GROUPS.put("bar", new String[] {"술집", "호프", "포차"});
    GROUPS.put("fish", new String[] {"횟집", "횟집"});
    GROUPS.put("korean", new String[] {"한식", "한식"});
    GROUPS.put("snack", new String[] {"분식", "분식"});
  }

  static String groupOf(String category) {
    for (var g : GROUPS.entrySet())
      for (int i = 1; i < g.getValue().length; i++) if (g.getValue()[i].equals(category)) return g.getKey();
    return "etc";
  }

  @GetMapping("/events/{eventId}/categories")
  public List<Map<String, Object>> categories(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    List<Map<String, Object>> list = storeCards(events.get(eventId), dev, "all", false);
    List<Map<String, Object>> out = new ArrayList<>();
    out.add(Map.of("key", "all", "label", "전체", "open", list.stream().filter(c -> !"closed".equals(c.get("status"))).count()));
    for (var g : GROUPS.entrySet()) {
      long open = list.stream().filter(c -> g.getKey().equals(c.get("group")) && !"closed".equals(c.get("status"))).count();
      out.add(Map.of("key", g.getKey(), "label", g.getValue()[0], "open", open));
    }
    return out;
  }

  @GetMapping("/events/{eventId}/stores")
  public List<Map<String, Object>> storeList(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId,
      @RequestParam(defaultValue = "all") String group) {
    return storeCards(events.get(eventId), dev, group, true);
  }

  /** 목록 맨 위에서 노출로 세는 바로 입장 가게 수 */
  static final int LIST_EXPOSED = 5;

  /**
   * 목록 카드: 위치, 거리, 걸어서 몇 분, 웨이팅 여부, 1인 평균 금액. 바로 들어갈 수 있는 곳 → (붐빔) → 대기 → 오늘 쉼 순.
   * 행사가 끝난 뒤에는 노출 상한(R-06)을 넘은 가게를 붐빔으로 표시해 뒤로 보내고, 맨 위 가게들을 노출로 기록한다.
   */
  List<Map<String, Object>> storeCards(Event e, String dev, String group, boolean recordExposure) {
    LocalDateTime now = EventService.now(e);
    Optional<Station> dest = recentTrip(e, dev);
    Station origin = stations.findById(e.originStationId).orElseThrow();
    // 집 방향을 정했으면 고른 동선의 타는 역을 정하고, 행사장 → 타는 역 걷는 길 주변 가게만 남긴다
    Optional<Trip> myTrip = Util.isUuid(dev) ? trips.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, dev) : Optional.empty();
    double[] board = myTrip.filter(t -> t.boardLat != null).map(t -> new double[] {t.boardLat, t.boardLng})
        .orElseGet(() -> myTrip.map(t -> "fastest".equals(t.routeKind)).orElse(false) ? new double[] {origin.lat, origin.lng}
            : new double[] {(double) calmBoard(e).get("lat"), (double) calmBoard(e).get("lng")});
    List<Station> allStations = stations.findAll();
    Map<Long, String> stationNames = new HashMap<>();
    allStations.forEach(s -> stationNames.put(s.id, s.name));
    // 행사장 주변: 행사장 역에서 0~2정거장 역 근처(분산). 집 가는 길: 타는 역 다음부터 내리는 역까지 지나는 모든 역(가는 순서대로)
    List<SubwayRouteService.Near> near = area.near(area.venueStation(e), e.venueLat, e.venueLng);
    RouteStops route = dest.map(d -> routeStops(myTrip.map(t -> t.boardName).orElse(origin.name), board, d, origin))
        .orElse(new RouteStops(List.of(), Set.of()));
    List<String> stops = route.names();
    // 행사장 → 집 노선 순서: 행사장 역, (추천 동선이면) 걸어가서 타는 역, 그다음 지나는 역들, 내리는 역
    List<String> seq = new ArrayList<>();
    if (dest.isPresent()) {
      seq.add(area.venueStation(e));
      myTrip.map(t -> t.boardName).filter(b -> !seq.contains(b)).ifPresent(seq::add);
      stops.stream().filter(n -> !seq.contains(n)).forEach(seq::add);
    }
    List<Station> stopStations = allStations.stream().filter(st -> stops.contains(st.name)).toList(); // 역이 많아져도 거리 계산은 이 역들만
    boolean pre = "upcoming".equals(EventsApi.phase(e)); // 행사 전: 자리 대신 미리 예약
    Map<Long, String> signature = new HashMap<>(); // 가게별 대표 메뉴(안주 취향으로 고르는 손님용)
    menus.findAll().stream().filter(x -> x.signature).forEach(x -> signature.putIfAbsent(x.storeId, x.name));
    List<Map<String, Object>> out = new ArrayList<>();
    for (Store s : stores.findAll()) {
      if (!s.active || !"verified".equals(s.verifyStatus)) continue; // 인증 전 가게는 손님에게 안 보임
      int hop = AreaService.hopOf(s, near, stationNames);
      int stop = hop >= 0 ? -1 : stopIndex(s, stops, stationNames, stopStations);
      // 사장님 시험가게: 1은 어느 행사든 행사장 앞, 2는 어느 집 방향이든 내리는 역에 둔다(시연용)
      if ("venue".equals(s.demoPlace)) { hop = 0; stop = -1; }
      if ("home".equals(s.demoPlace)) { hop = -1; stop = stops.isEmpty() ? -1 : stops.size() - 1; }
      boolean atOrigin = hop >= 0;
      boolean atHome = stop >= 0;
      if (!atOrigin && !atHome) continue;
      String g = groupOf(s.category);
      if (!"all".equals(group) && !group.equals(g)) continue;
      StoreDay d = days.findByEventIdAndStoreId(e.id, s.id).orElse(null);
      boolean open = SeatService.open(s, d, now);
      int avail = open ? seats.bookable(e, d, now) : 0;
      int waiting = seats.waitingCount(e, s.id);
      String status = pre ? "reserve" : !open ? "closed" : avail > 0 ? "open" : d.queueOpen ? "queue" : "closed";
      boolean crowded = "open".equals(status) && e.endedAt != null
          && RecommendService.crowded(acts.recentViewers(e.id, s.id, now.minusMinutes(RecommendService.VIEW_WINDOW_MIN), dev), avail);
      String stopName = s.demoPlace != null ? (atHome ? stops.get(stop) : area.venueStation(e))
          : atHome ? stops.get(stop) : AreaService.stopOf(s, near, stationNames, hop);
      long meters = s.demoPlace != null ? s.walkMin * 67L : Math.round(allStations.stream().filter(st -> st.name.equals(stopName))
          .mapToDouble(st -> Util.meters(st.lat, st.lng, s.lat, s.lng)).min().orElse(0));
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("storeId", s.id);
      m.put("name", s.name);
      m.put("category", s.category);
      m.put("group", g);
      m.put("photo", firstPhoto(s));
      m.put("keywords", MerchantApi.keywordList(s));
      m.put("signatureMenu", signature.get(s.id));
      m.put("nearHome", atHome);
      // along: venue(행사장 주변) / pass(지나는 역) / transfer(갈아타는 역) / home(내리는 역), stop: 그 역 이름, stopIndex: 가는 순서
      m.put("along", !atHome ? (hop == 0 ? "venue" : "walk") : stop == stops.size() - 1 ? "home" : route.transfers().contains(stopName) ? "transfer" : "pass");
      // routeOrder: 노선 위 몇 번째 역 근처인지(-1: 노선에서 벗어남·집 방향 전). getOff: 지하철을 타고 가서 내릴 역(걸어가면 null)
      m.put("routeOrder", seq.indexOf(stopName));
      m.put("getOff", atHome ? stopName : null);
      m.put("stop", stopName);
      m.put("stopIndex", atHome ? stop : hop - 10); // 행사장 주변(정거장 순) → 집 가는 길(가는 순)
      m.put("hop", hop);
      m.put("where", Util.exitLabel(stopName, s.exitName));
      m.put("distanceM", meters);
      m.put("lat", s.lat); // 지도에 가게 점(가게 위치는 공개 정보)
      m.put("lng", s.lng);
      m.put("walkMin", s.walkMin);
      m.put("status", status);
      m.put("availableTables", avail);
      m.put("crowded", crowded);
      m.put("waitingTeams", waiting);
      m.put("waitMin", (waiting + 1) * SeatService.MIN_PER_TEAM);
      m.put("avgPrice", s.avgPrice);
      m.put("benefit", s.benefitHidden ? null : s.benefitText);
      m.put("goodPrice", s.goodPrice);
      m.put("moonMarket", Util.moonMarket(s.lat, s.lng, s.keywords));
      m.put("rating", Math.round(reviews.avgRating(s.id) * 10) / 10.0);
      m.put("reviewCount", reviews.countByStoreId(s.id));
      dest.ifPresent(st -> m.put("stayUntil", Util.hhmm(recs.stayUntil(e, s, st))));
      if (pre) {
        List<Integer> slots = PreBookApi.slots(PreBookApi.bookAtMin(e, s, atHome ? stop : -1), s);
        m.put("bookAt", slots.isEmpty() ? null : Util.hhmm(slots.get(0)));
        m.put("bookSlots", slots.stream().map(Util::hhmm).toList());
        m.put("preBook", PreBookApi.teams(s) > 0 && !slots.isEmpty()); // 받는 시간대에 갈 수 있는 시각이 없으면 예약 버튼을 안 보인다
        m.put("bookLeft", Math.max(0, PreBookApi.teams(s) - bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, s.id).size()));
      }
      if (!atHome && !pre) {
        int limit = dest.map(st -> recs.stayUntil(e, s, st)).orElse(s.lastOrderMin);
        // 행사장 앞 역에서 타는 가게만(1~2정거장 가게는 그 역에서 타서 행사장 앞 줄을 안 선다)
        if (hop == 0) m.put("waitTip", AreaService.waitTip(e, now, s.walkMin, limit));
        m.put("perk", AreaService.spreadPerk(e, now, hop, dev));
      }
      out.add(m);
    }
    out.sort(Comparator.comparingInt(CitizenApi::listRank)
        .thenComparingInt(m -> (int) m.get("stopIndex"))
        .thenComparingLong(m -> (long) m.get("distanceM")));
    if (recordExposure && e.endedAt != null && Util.isUuid(dev)) {
      LocalDateTime since = now.minusMinutes(RecommendService.VIEW_WINDOW_MIN);
      out.stream().filter(m -> listRank(m) == 0).limit(LIST_EXPOSED).forEach(m -> {
        Long id = (Long) m.get("storeId");
        // 목록은 8초마다 다시 불러서, 같은 기기는 10분에 한 번만 센다
        if (!acts.existsByEventIdAndStoreIdAndDeviceIdAndTypeAndAtAfter(e.id, id, dev, "exposure", since))
          seats.act(e, now, "exposure", id, dev);
      });
    }
    return out;
  }

  /** 집 가는 길의 역들(가는 순서, 마지막이 내리는 역)과 그중 갈아타는 역 */
  record RouteStops(List<String> names, Set<String> transfers) {}

  /** 타는 역 다음 역부터 내리는 역까지 지나는 모든 역. 경로를 못 찾으면 내리는 역만. */
  RouteStops routeStops(String boardName, double[] board, Station dest, Station origin) {
    List<String> out = new ArrayList<>();
    Set<String> transfers = new HashSet<>();
    SubwayRouteService.Route r = lastTrains.preferredRoute(boardName, board[0], board[1], dest.name, dest.lat, dest.lng);
    List<LastTrainService.Leg> legs = LastTrainService.legs(r.segments());
    for (int i = 0; i < legs.size(); i++) {
      List<String> st = legs.get(i).stations();
      out.addAll(st.subList(0, st.size() - 1)); // 구간의 마지막 역은 다음 구간의 첫 역이거나 내리는 역
      if (i > 0) transfers.add(legs.get(i).from());
    }
    out.add(dest.name);
    out.removeIf(n -> n.equals(origin.name) || n.equals(boardName));
    return new RouteStops(out.stream().distinct().toList(), transfers);
  }

  /** 가게가 집 가는 길 몇 번째 역 근처인지(그 역에 붙은 가게이거나 600m 안). 아니면 -1 */
  static int stopIndex(Store s, List<String> stops, Map<Long, String> stationNames, List<Station> all) {
    String own = stationNames.get(s.stationId);
    for (int i = stops.size() - 1; i >= 0; i--) { // 같은 가게가 두 역에 걸치면 집에 가까운 쪽
      String n = stops.get(i);
      if (n.equals(own) || all.stream().anyMatch(st -> st.name.equals(n) && Util.meters(st.lat, st.lng, s.lat, s.lng) <= AreaService.NEAR_M)) return i;
    }
    return -1;
  }

  /** 바로 입장 0, 바로 입장이지만 붐빔 1, 대기 2, 쉼 3 */
  public static int listRank(Map<String, Object> m) {
    return switch ((String) m.get("status")) {
      case "open" -> Boolean.TRUE.equals(m.get("crowded")) ? 1 : 0;
      case "queue" -> 2;
      default -> 3;
    };
  }

  static String firstPhoto(Store s) {
    return s.photoUrls == null || s.photoUrls.isBlank() ? null : s.photoUrls.split(",")[0].strip();
  }

  // ---------- 가게, 홀드, 대기 (C10~C20) ----------

  /** 서울 행사(등록 안 됨) 주변 가게 상세: 행사 없이 가게 정보·메뉴·리뷰만. 자리 맡기는 등록 행사에서만, 예약은 날짜 예약으로 */
  @GetMapping("/places/stores/{storeId}")
  public Map<String, Object> placeStore(@PathVariable Long storeId) {
    Store s = stores.findById(storeId).filter(x -> x.active && "verified".equals(x.verifyStatus)).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("storeId", s.id);
    m.put("name", s.name);
    m.put("category", s.category);
    m.put("intro", s.intro);
    m.put("keywords", MerchantApi.keywordList(s));
    m.put("lat", s.lat);
    m.put("lng", s.lng);
    Optional<Station> near = stations.findById(s.stationId);
    m.put("where", near.map(st -> Util.exitLabel(st.name, s.exitName) + "에서 걸어서 " + s.walkMin + "분").orElse("걸어서 " + s.walkMin + "분"));
    near.ifPresent(st -> m.put("station", Map.of("name", st.name, "lat", st.lat, "lng", st.lng)));
    m.put("lastOrder", Util.hhmm(s.lastOrderMin));
    m.put("benefit", s.benefitHidden ? null : s.benefitText);
    m.put("group", groupOf(s.category));
    m.put("goodPrice", s.goodPrice);
    m.put("moonMarket", Util.moonMarket(s.lat, s.lng, s.keywords));
    m.put("bookOpen", PreBookApi.teams(s) > 0);
    m.put("upcoming", true); // 화면은 '행사 전'처럼: 정보와 날짜 예약만
    m.put("ended", false);
    m.put("seoul", true);
    m.put("rating", Math.round(reviews.avgRating(s.id) * 10) / 10.0);
    m.put("reviewCount", reviews.countByStoreId(s.id));
    m.put("reviews", reviews.findTop20ByStoreIdOrderByIdDesc(s.id).stream().map(r -> {
      Map<String, Object> rm = new LinkedHashMap<>();
      rm.put("rating", r.rating);
      rm.put("text", r.text);
      rm.put("date", r.createdAt.atZone(EventService.SEOUL).toLocalDate().toString());
      rm.put("demo", r.demo);
      return rm;
    }).toList());
    m.put("avgPrice", s.avgPrice);
    m.put("photos", s.photoUrls == null || s.photoUrls.isBlank() ? List.of() : Arrays.stream(s.photoUrls.split(",")).map(String::strip).toList());
    m.put("menus", menus.findByStoreIdOrderBySortOrderAsc(s.id).stream().map(x -> {
      Map<String, Object> mm = new LinkedHashMap<>();
      mm.put("name", x.name);
      mm.put("description", x.description);
      mm.put("price", x.price);
      mm.put("signature", x.signature);
      mm.put("photoUrl", x.photoUrl);
      return mm;
    }).toList());
    return m;
  }

  @GetMapping("/events/{eventId}/stores/{storeId}")
  public Map<String, Object> store(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @PathVariable Long storeId) {
    Event e = events.get(eventId);
    Store s = stores.findById(storeId).filter(x -> "verified".equals(x.verifyStatus)).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
    boolean upcoming = "upcoming".equals(EventsApi.phase(e));
    // 다가오는 행사는 아직 응답 전이라 그날 기록이 없다: 가게 정보만 보여 준다(자리 맡기는 행사 날에)
    StoreDay d = days.findByEventIdAndStoreId(e.id, s.id).orElseGet(() -> {
      if (!upcoming) throw ApiException.notFound("STORE_NOT_FOUND", "오늘 참여하지 않는 가게예요");
      StoreDay x = new StoreDay();
      x.eventId = e.id;
      x.storeId = s.id;
      return x;
    });
    LocalDateTime now = EventService.now(e);
    Station origin = stations.findById(e.originStationId).orElseThrow();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("storeId", s.id);
    m.put("name", s.name);
    m.put("category", s.category);
    m.put("intro", s.intro);
    m.put("keywords", MerchantApi.keywordList(s));
    m.put("lat", s.lat);
    m.put("lng", s.lng);
    m.put("where", Util.exitLabel(stations.findById(s.stationId).map(x -> x.name).orElse(origin.name), s.exitName) + "에서 걸어서 " + s.walkMin + "분");
    m.put("open", SeatService.open(s, d, now));
    m.put("availableTables", seats.bookable(e, d, now));
    m.put("holdingTeams", seats.activeHolds(e, s.id, now));
    m.put("waitingTeams", seats.waitingCount(e, s.id));
    m.put("queueOpen", d.queueOpen);
    m.put("lastOrder", Util.hhmm(s.lastOrderMin));
    m.put("benefit", s.benefitHidden ? null : s.benefitText);
    m.put("repliedAt", EventService.hhmm(e, d.repliedAt));
    Optional<Station> trip = recentTrip(e, dev);
    trip.ifPresent(dest -> {
      int until = recs.stayUntil(e, s, dest);
      m.put("stayUntil", Util.hhmm(until));
      m.put("stayNote", Objects.equals(s.stationId, dest.id) ? "집 근처라 막차 걱정 없음"
          : "그때 나서면 " + dest.name + " 방향 막차 " + Util.hhmm(dest.lastTrainMin) + " 탑승");
    });
    int hop = hopFor(e, s);
    if (hop >= 0) {
      int limit = trip.map(st -> recs.stayUntil(e, s, st)).orElse(s.lastOrderMin);
      if (hop == 0) m.put("waitTip", AreaService.waitTip(e, now, s.walkMin, limit));
      m.put("perk", AreaService.spreadPerk(e, now, hop, dev));
    }
    // 목록과 같은 기준으로: 노선 위 어느 역 근처인지, 지하철로 가면 어느 역에서 내리는지
    storeCards(e, dev, "all", false).stream().filter(c -> s.id.equals(c.get("storeId")) && (int) c.get("routeOrder") >= 0).findFirst().ifPresent(c -> {
      m.put("stop", c.get("stop"));
      m.put("along", c.get("along"));
      m.put("getOff", c.get("getOff"));
    });
    m.put("holdMinutes", SeatService.holdMinutes(e, s));
    m.put("walkFromVenue", SeatService.walkFromVenue(e, s));
    m.put("group", groupOf(s.category));
    m.put("ended", e.endedAt != null);
    m.put("upcoming", upcoming);
    m.put("bookOpen", PreBookApi.teams(s) > 0);
    m.put("goodPrice", s.goodPrice);
    m.put("moonMarket", Util.moonMarket(s.lat, s.lng, s.keywords));
    m.put("preHoldLeft", e.endedAt == null ? Math.max(0, SeatService.preHoldMax(d) - seats.activePreHolds(e, s.id, now)) : 0);
    m.put("confirmMinutes", SeatService.CONFIRM_MIN);
    Station originSt = stations.findById(e.originStationId).orElseThrow();
    Station nearSt = stations.findById(s.stationId).orElse(originSt);
    m.put("station", Map.of("name", nearSt.name, "lat", nearSt.lat, "lng", nearSt.lng));
    // 집 가는 길 중간 역 가게: 타고 가다 그 역에서 내려 먹고 다시 탄다(요금 한 번 더)
    m.put("midway", hop < 0 && s.demoPlace == null && trip.map(dest -> !Objects.equals(s.stationId, dest.id)).orElse(false));
    m.put("rating", Math.round(reviews.avgRating(s.id) * 10) / 10.0);
    m.put("reviewCount", reviews.countByStoreId(s.id));
    m.put("reviews", reviews.findTop20ByStoreIdOrderByIdDesc(s.id).stream().map(r -> {
      Map<String, Object> rm = new LinkedHashMap<>();
      rm.put("rating", r.rating);
      rm.put("text", r.text);
      rm.put("date", r.createdAt.atZone(EventService.SEOUL).toLocalDate().toString());
      rm.put("demo", r.demo);
      return rm;
    }).toList());
    m.put("avgPrice", s.avgPrice);
    m.put("photos", s.photoUrls == null || s.photoUrls.isBlank() ? List.of() : Arrays.stream(s.photoUrls.split(",")).map(String::strip).toList());
    m.put("waitMin", (seats.waitingCount(e, s.id) + 1) * SeatService.MIN_PER_TEAM);
    m.put("menus", menus.findByStoreIdOrderBySortOrderAsc(s.id).stream().map(x -> {
      Map<String, Object> mm = new LinkedHashMap<>();
      mm.put("name", x.name);
      mm.put("description", x.description);
      mm.put("price", x.price);
      mm.put("signature", x.signature);
      mm.put("photoUrl", x.photoUrl);
      return mm;
    }).toList());
    return m;
  }

  /** 가게가 행사장 역에서 몇 정거장 역 근처인지(시험가게 1은 행사장 앞). 아니면 -1 */
  int hopFor(Event e, Store s) {
    if ("venue".equals(s.demoPlace)) return 0;
    if ("home".equals(s.demoPlace)) return -1;
    Map<Long, String> names = new HashMap<>();
    stations.findAll().forEach(st -> names.put(st.id, st.name));
    return AreaService.hopOf(s, area.near(area.venueStation(e), e.venueLat, e.venueLng), names);
  }

  private Optional<Station> recentTrip(Event e, String dev) {
    if (!Util.isUuid(dev)) return Optional.empty();
    return trips.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, dev).flatMap(t -> stations.findById(t.destStationId));
  }

  public record HoldReq(Long storeId, Integer partySize, Boolean replace) {}

  @PostMapping("/events/{eventId}/holds")
  public Map<String, Object> hold(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @RequestBody HoldReq req) {
    Event e = events.get(eventId);
    Hold h = seats.createHold(e, device(dev), req.storeId(), req.partySize() == null ? 2 : req.partySize(), Boolean.TRUE.equals(req.replace()));
    // 맡는 순간의 분산 혜택을 자리에 적어 둔다(나중에 행사장이 한산해져도 약속한 혜택은 그대로)
    h.perk = stores.findById(h.storeId).map(s -> AreaService.spreadPerk(e, EventService.now(e), hopFor(e, s), device(dev))).orElse(null);
    if (h.perk != null) holds.save(h);
    return holdDto(e, h);
  }

  @GetMapping("/events/{eventId}/holds/me")
  public Map<String, Object> myHold(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    Event e = events.get(eventId);
    Hold h = holds.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, device(dev))
        .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "맡아 둔 자리가 없어요"));
    return holdDto(e, h);
  }

  Map<String, Object> holdDto(Event e, Hold h) {
    LocalDateTime now = EventService.now(e);
    Store s = stores.findById(h.storeId).orElseThrow();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("holdId", h.id);
    m.put("storeId", s.id);
    m.put("storeName", s.name);
    m.put("where", Util.exitLabel(stations.findById(s.stationId).map(x -> x.name).orElse(""), s.exitName) + "에서 걸어서 " + s.walkMin + "분");
    m.put("lat", s.lat);
    m.put("lng", s.lng);
    m.put("holdMinutes", SeatService.holdMinutes(e, s));
    m.put("partySize", h.partySize);
    m.put("status", h.status);
    // 행사가 막 끝나 1초 주기 작업이 아직 출발 확인 시각을 정하지 않았으면, 정해질 값(종료 + 5분)을 미리 보여 준다
    LocalDateTime confirmBy = h.confirmBy;
    LocalDateTime expires = h.expiresAt;
    if (h.preHold && h.departedAt == null && e.endedAt != null && confirmBy == null && "held".equals(h.status)) {
      confirmBy = e.endedAt.plusMinutes(SeatService.CONFIRM_MIN);
      if (confirmBy.isBefore(now)) confirmBy = now.plusMinutes(1);
      expires = confirmBy;
    }
    m.put("expiresAt", EventService.hhmm(e, expires));
    m.put("remainingSec", Math.max(0, java.time.Duration.between(now, expires).toSeconds()));
    m.put("simSpeed", "simulation".equals(e.mode) && !e.simPaused ? e.simSpeed : 0);
    m.put("benefit", s.benefitHidden ? null : s.benefitText);
    m.put("perk", h.perk);
    m.put("qrCodeForDemo", demoLinks ? s.qrCode : null);
    m.put("preHold", h.preHold);
    m.put("departed", h.departedAt != null);
    m.put("eventEnded", e.endedAt != null);
    m.put("confirmBy", EventService.hhmm(e, confirmBy));
    m.put("reviewed", reviews.existsByHoldId(h.id));
    return m;
  }

  public record VisitReq(String qrCode) {}

  @PostMapping("/holds/{holdId}/visit")
  public Map<String, Object> visit(@RequestHeader("X-Device-Id") String dev, @PathVariable Long holdId, @RequestBody VisitReq req) {
    Event e = holdEvent(holdId);
    return holdDto(e, seats.visit(e, device(dev), holdId, req.qrCode()));
  }

  @PostMapping("/holds/{holdId}/depart")
  public Map<String, Object> depart(@RequestHeader("X-Device-Id") String dev, @PathVariable Long holdId) {
    Event e = holdEvent(holdId);
    return holdDto(e, seats.depart(e, device(dev), holdId));
  }

  public record ReviewReq(Integer rating, String text) {}

  /** 리뷰는 QR로 방문을 확인한 자리 맡기 한 건당 한 번만 (가짜 리뷰 방지). */
  @PostMapping("/holds/{holdId}/review")
  @Transactional
  public Map<String, Object> review(@RequestHeader("X-Device-Id") String dev, @PathVariable Long holdId, @RequestBody ReviewReq req) {
    String d = device(dev);
    Hold h = holds.findById(holdId).filter(x -> x.deviceId.equals(d))
        .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "방문 기록을 찾을 수 없어요"));
    if (!"visited".equals(h.status)) throw ApiException.conflict("NOT_VISITED", "가게에서 QR을 찍은 뒤에 리뷰를 남길 수 있어요");
    if (reviews.existsByHoldId(h.id)) throw ApiException.conflict("REVIEW_EXISTS", "이미 리뷰를 남겼어요");
    int rating = req.rating() == null ? 0 : req.rating();
    if (rating < 1 || rating > 5) throw ApiException.bad("BAD_RATING", "별점은 1~5점이에요");
    String text = req.text() == null ? "" : req.text().strip();
    if (text.length() > 200) throw ApiException.bad("REVIEW_TOO_LONG", "리뷰는 200자까지 쓸 수 있어요");
    Review r = new Review();
    r.storeId = h.storeId;
    r.eventId = h.eventId;
    r.holdId = h.id;
    r.deviceId = d;
    r.rating = rating;
    r.text = text;
    r.createdAt = java.time.Instant.now();
    reviews.save(r);
    return Map.of("ok", true);
  }

  @DeleteMapping("/holds/{holdId}")
  public Map<String, Object> cancel(@RequestHeader("X-Device-Id") String dev, @PathVariable Long holdId) {
    seats.cancelHold(holdEvent(holdId), device(dev), holdId);
    return Map.of("ok", true);
  }

  @PostMapping("/events/{eventId}/queue")
  public Map<String, Object> joinQueue(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @RequestBody HoldReq req) {
    Event e = events.get(eventId);
    return queueDto(e, seats.joinQueue(e, device(dev), req.storeId(), req.partySize() == null ? 2 : req.partySize()));
  }

  @GetMapping("/events/{eventId}/queue/me")
  public Map<String, Object> myQueue(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    Event e = events.get(eventId);
    QueueEntry q = queue.findFirstByEventIdAndDeviceIdAndStatusInOrderByIdDesc(e.id, device(dev), List.of("waiting", "offered", "accepted", "expired"))
        .orElseThrow(() -> ApiException.notFound("QUEUE_NOT_FOUND", "줄 선 가게가 없어요"));
    return queueDto(e, q);
  }

  Map<String, Object> queueDto(Event e, QueueEntry q) {
    LocalDateTime now = EventService.now(e);
    Store s = stores.findById(q.storeId).orElseThrow();
    List<QueueEntry> line = queue.findByEventIdAndStoreIdAndStatusOrderByIdAsc(e.id, s.id, "waiting");
    int pos = 0;
    for (int i = 0; i < line.size(); i++) if (line.get(i).id.equals(q.id)) pos = i + 1;
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("queueId", q.id);
    m.put("storeId", s.id);
    m.put("storeName", s.name);
    m.put("where", Util.exitLabel(stations.findById(s.stationId).map(x -> x.name).orElse(""), s.exitName) + "에서 걸어서 " + s.walkMin + "분");
    m.put("lat", s.lat);
    m.put("lng", s.lng);
    m.put("holdMinutes", SeatService.holdMinutes(e, s));
    m.put("walkFromVenue", SeatService.walkFromVenue(e, s));
    m.put("status", q.status);
    m.put("position", pos);
    m.put("teamsAhead", Math.max(0, pos - 1));
    // 예상 대기: 내 앞 팀 수 x 팀당 시간에서 이미 기다린 시간을 뺌(최소 1분). 화면은 이 값을 초 단위로 줄여 보여 준다.
    long waited = Math.max(0, java.time.Duration.between(q.createdAt, now).toSeconds());
    long waitSec = Math.max(60, pos * SeatService.MIN_PER_TEAM * 60L - waited);
    m.put("waitMin", (int) Math.ceil(waitSec / 60.0));
    m.put("waitSec", waitSec);
    m.put("simSpeed", "simulation".equals(e.mode) ? (e.simPaused ? 0 : e.simSpeed) : 1);
    m.put("partySize", q.partySize);
    m.put("offerRemainingSec", q.offerExpiresAt == null ? 0 : Math.max(0, java.time.Duration.between(now, q.offerExpiresAt).toSeconds()));
    return m;
  }

  @PostMapping("/queue/{queueId}/accept")
  public Map<String, Object> accept(@RequestHeader("X-Device-Id") String dev, @PathVariable Long queueId) {
    Event e = queueEvent(queueId);
    return holdDto(e, seats.acceptOffer(e, device(dev), queueId));
  }

  @DeleteMapping("/queue/{queueId}")
  public Map<String, Object> leave(@RequestHeader("X-Device-Id") String dev, @PathVariable Long queueId) {
    seats.leaveQueue(queueEvent(queueId), device(dev), queueId);
    return Map.of("ok", true);
  }

  /** 자리·줄 기록이 속한 행사(행사가 여러 개라 기록에서 찾는다). 없으면 첫 행사 → 이어지는 검사가 NOT_FOUND를 낸다. */
  Event holdEvent(Long holdId) {
    return holds.findById(holdId).map(h -> events.get(h.eventId)).orElseGet(events::current);
  }

  Event queueEvent(Long queueId) {
    return queue.findById(queueId).map(q -> events.get(q.eventId)).orElseGet(events::current);
  }
}
