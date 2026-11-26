package kr.encore.alley.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import kr.encore.alley.common.Util;
import kr.encore.alley.domain.*;
import kr.encore.alley.domain.Repos.*;
import org.springframework.stereotype.Service;

/**
 * 행사장 주변(F-C06, 분산): 행사장에서 가장 가까운 역부터 0~2정거장 안의 역, 역마다 인파 단계, 나가는 시각별 역 붐빔 어림.
 * "바로 앞은 붐비니 두 정거장 더 가자"를 고를 수 있게 하는 것이 목적이다.
 */
@Service
public class AreaService {
  public static final int MAX_HOPS = 2;
  /** 역 근처로 보는 거리(m) */
  public static final double NEAR_M = 600;
  static final String[] LEVEL = {"", "여유", "보통", "약간 붐빔", "붐빔"};
  /**
   * 나가는 시각(종료 기준 분)별 행사장 앞 역 대기 어림(분).
   * shortcut: 2026 불꽃축제 여의도역 승차 2.9배를 보고 정한 가정값이다. 역별 시간대 승하차 자료가 생기면 그것으로 바꾼다.
   */
  static final int[] LEAVE_AT = {-30, -15, 0, 15, 30, 60};
  static final int[] LEAVE_WAIT = {0, 3, 25, 20, 10, 3};

  public record Spot(String name, int hop, double lat, double lng, int rank, String level, String source, int stores) {}

  public record Slot(String at, int offsetMin, int waitMin, int rank, boolean now) {}

  private final SubwayRouteService subway;
  private final StationRepo stations;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final SeatService seats;
  private final SeoulDataService seoul;
  /** 서울 도시데이터에 없는 장소 이름(1시간 동안 다시 묻지 않음) */
  private final Map<String, Instant> noCityData = new ConcurrentHashMap<>();
  /** 역별 0~2정거장 목록(노선망은 서버가 도는 동안 바뀌지 않으니 한 번만 센다. 목록은 8초마다 불린다) */
  private final Map<String, List<SubwayRouteService.Near>> nearCache = new ConcurrentHashMap<>();

  public AreaService(SubwayRouteService subway, StationRepo stations, StoreRepo stores, StoreDayRepo days, SeatService seats, SeoulDataService seoul) {
    this.subway = subway;
    this.stations = stations;
    this.stores = stores;
    this.days = days;
    this.seats = seats;
    this.seoul = seoul;
  }

  /** 등록 행사의 행사장 역 이름 */
  public String venueStation(Event e) {
    return stations.findById(e.originStationId).map(s -> s.name)
        .orElseGet(() -> subway.nearestName(e.venueLat, e.venueLng, 1000));
  }

  /** 지점에서 1km 안의 가장 가까운 역 이름(없으면 null) */
  public String stationAt(double lat, double lng) {
    return subway.nearestName(lat, lng, 1000);
  }

  /** 0~2정거장 역들. 노선망 자료가 없으면 행사장 역 하나만. */
  public List<SubwayRouteService.Near> near(String station, double lat, double lng) {
    if (station == null) return List.of();
    List<SubwayRouteService.Near> l = nearCache.computeIfAbsent(station, k -> subway.within(k, MAX_HOPS));
    if (l.isEmpty()) nearCache.remove(station); // 노선망을 아직 못 읽었을 때는 다음에 다시 센다
    return l.isEmpty() ? List.of(new SubwayRouteService.Near(station, 0, lat, lng)) : l;
  }

  /** 가게가 몇 정거장 역 근처인지(그 역에 등록됐거나 600m 안). 아니면 -1 */
  public static int hopOf(Store s, List<SubwayRouteService.Near> near, Map<Long, String> stationNames) {
    String own = stationNames.get(s.stationId);
    // 가게가 등록된 역이 주변 역이면 그 역 기준(출구 안내가 그 역 출구라서)
    for (SubwayRouteService.Near n : near) if (n.name().equals(own)) return n.hop();
    int best = -1;
    for (SubwayRouteService.Near n : near)
      if (Util.meters(n.lat(), n.lng(), s.lat, s.lng) <= NEAR_M && (best < 0 || n.hop() < best)) best = n.hop();
    return best;
  }

  /** 가게의 주변 역 이름: 등록된 역이 주변 역이면 그 역, 아니면 그 정거장 수의 가장 가까운 역 */
  public static String stopOf(Store s, List<SubwayRouteService.Near> near, Map<Long, String> stationNames, int hop) {
    String own = stationNames.get(s.stationId);
    if (near.stream().anyMatch(n -> n.name().equals(own))) return own;
    return near.stream().filter(n -> n.hop() == hop)
        .filter(n -> n.name().equals(own) || Util.meters(n.lat(), n.lng(), s.lat, s.lng) <= NEAR_M)
        .min(Comparator.comparingDouble(n -> n.name().equals(own) ? -1 : Util.meters(n.lat(), n.lng(), s.lat, s.lng)))
        .map(SubwayRouteService.Near::name).orElse(own);
  }

  /** 시연 행사의 인파 어림: 종료 기준 분(m)과 정거장 수로. 종료 직후 행사장 앞이 가장 붐빈다. */
  public static int modelRank(long m, int hop) {
    int[] r;
    if (m < -30) r = new int[] {2, 1, 1};
    else if (m < 0) r = new int[] {3, 2, 1};
    else if (m < 40) r = new int[] {4, 3, 2};
    else if (m < 90) r = new int[] {3, 2, 1};
    else r = new int[] {1, 1, 1};
    return r[Math.min(hop, 2)];
  }

  /** 등록 행사의 주변 역과 인파 */
  public List<Spot> spots(Event e) {
    LocalDateTime now = EventService.now(e);
    LocalDateTime end = e.endedAt != null ? e.endedAt : e.scheduledEnd;
    long m = Duration.between(end, now).toMinutes();
    return build(near(venueStation(e), e.venueLat, e.venueLng), e, now, m);
  }

  /** 서울 행사(등록 안 됨)의 주변 역과 인파: 실시간 도시데이터가 있는 역만 단계가 붙는다. */
  public List<Spot> spots(double lat, double lng) {
    String st = stationAt(lat, lng);
    return build(near(st, lat, lng), null, null, 0);
  }

  private List<Spot> build(List<SubwayRouteService.Near> near, Event e, LocalDateTime now, long m) {
    Map<Long, String> names = new HashMap<>();
    stations.findAll().forEach(s -> names.put(s.id, s.name));
    List<Store> all = stores.findAll().stream().filter(s -> s.active && "verified".equals(s.verifyStatus)).toList();
    List<Spot> out = new ArrayList<>();
    for (SubwayRouteService.Near n : near) {
      List<Store> here = all.stream().filter(s -> hopOf(s, near, names) == n.hop() && stopOf(s, near, names, n.hop()).equals(n.name())).toList();
      int rank;
      String source;
      if (e != null && "simulation".equals(e.mode)) {
        rank = Math.min(4, modelRank(m, n.hop()) + (full(e, here, now) ? 1 : 0));
        source = "시연 예상 + 앱 이용";
      } else {
        Map<String, Object> c = city(n.name() + "역");
        rank = c.isEmpty() ? 0 : SeoulDataService.congestRank(String.valueOf(c.get("congest")));
        source = c.isEmpty() ? "자료 없음" : "서울시 실시간 도시데이터";
        if (e != null && full(e, here, now)) rank = Math.max(rank, 3);
      }
      out.add(new Spot(n.name(), n.hop(), n.lat(), n.lng(), rank, rank > 0 ? LEVEL[rank] : "", source, here.size()));
    }
    return out;
  }

  /** 그 역 근처 등록 가게의 자리가 80% 넘게 찼나 */
  private boolean full(Event e, List<Store> here, LocalDateTime now) {
    int free = 0, avail = 0;
    for (Store s : here) {
      StoreDay d = days.findByEventIdAndStoreId(e.id, s.id).orElse(null);
      if (d == null || d.freeTables <= 0) continue;
      free += d.freeTables;
      avail += seats.available(e, d, now);
    }
    return free > 0 && avail <= free * 0.2;
  }

  private Map<String, Object> city(String area) {
    Instant miss = noCityData.get(area);
    if (miss != null && miss.isAfter(Instant.now().minusSeconds(3600))) return Map.of();
    Map<String, Object> c = seoul.city(area);
    if (c.isEmpty() || String.valueOf(c.get("congest")).isBlank()) {
      noCityData.put(area, Instant.now());
      return Map.of();
    }
    return c;
  }

  /** 종료 기준 m분에 행사장 앞 역으로 가면 대기 어림(분) */
  public static int waitAt(long m) {
    if (m > LEAVE_AT[LEAVE_AT.length - 1]) return 0;
    int w = LEAVE_WAIT[0];
    for (int i = 0; i < LEAVE_AT.length; i++) if (LEAVE_AT[i] <= m) w = LEAVE_WAIT[i];
    return w;
  }

  /** 줄 서는 시간 대신 가게에서: 바로 역으로 갈 때 대기와, 가게에 있다가 나설 시각·그때 대기 */
  public record WaitTip(String base, int baseWait, String leaveAt, int leaveWait) {}

  /**
   * 역 대기가 10분 이상일 때만 준다. 나설 시각 = 가게까지 걷고 30분 이상 머문 뒤, 역이 한산해지는 종료 60분 뒤 중 늦은 쪽.
   * 그 시각이 머물 수 있는 마지막 시각(막차·라스트오더)을 넘으면 주지 않는다.
   */
  public static WaitTip waitTip(Event e, LocalDateTime now, int walkMin, int stayUntilMin) {
    LocalDateTime end = e.endedAt != null ? e.endedAt : e.scheduledEnd;
    long m = Duration.between(end, now).toMinutes();
    int base = waitAt(Math.max(m, 0));
    if (base < 10) return null;
    long leave = Math.max(Math.max(m, 0) + walkMin + RecommendService.MIN_STAY, LEAVE_AT[LEAVE_AT.length - 1]);
    int leaveMin = EventService.minutes(e, end.plusMinutes(leave));
    if (leaveMin > stayUntilMin) return null;
    return new WaitTip(m < 0 ? "끝나고 바로 역으로 가면" : "지금 역으로 가면", base, Util.hhmm(leaveMin), waitAt(leave));
  }

  /**
   * 분산 혜택: 행사장 앞이 붐빌 때(약간 붐빔 이상) 1~2정거장 가게로 가면 더 주는 혜택. 비용은 자치구 인파 안전 예산이 낸다는 가정.
   * shortcut: 시연 행사에만 고정 문구로 켠다. 자치구 예산과 가게별 혜택이 정해지면 행사별 설정으로 바꾼다.
   */
  public static String spreadPerk(Event e, LocalDateTime now, int hop) {
    if (!"simulation".equals(e.mode) || hop < 1) return null;
    LocalDateTime end = e.endedAt != null ? e.endedAt : e.scheduledEnd;
    if (modelRank(Duration.between(end, now).toMinutes(), 0) < 3) return null;
    return hop == 1 ? "음식 10% 더" : "음료 1잔 서비스";
  }

  /** 나가는 시각별 행사장 앞 역 대기 어림. 행사가 끝나고 60분이 지나면 빈 목록. */
  public static List<Slot> leave(Event e, LocalDateTime now) {
    LocalDateTime end = e.endedAt != null ? e.endedAt : e.scheduledEnd;
    long m = Duration.between(end, now).toMinutes();
    if (m > LEAVE_AT[LEAVE_AT.length - 1]) return List.of();
    int cur = 0;
    for (int i = 0; i < LEAVE_AT.length; i++) if (LEAVE_AT[i] <= m) cur = i;
    List<Slot> out = new ArrayList<>();
    for (int i = 0; i < LEAVE_AT.length; i++) {
      int w = LEAVE_WAIT[i];
      int rank = w < 3 ? 1 : w < 10 ? 2 : w < 20 ? 3 : 4;
      out.add(new Slot(EventService.hhmm(e, end.plusMinutes(LEAVE_AT[i])), LEAVE_AT[i], w, rank, i == cur));
    }
    return out;
  }
}
