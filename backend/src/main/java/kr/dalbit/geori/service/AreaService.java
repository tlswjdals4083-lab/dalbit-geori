package kr.dalbit.geori.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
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

  /** waitMin: 지금 이 역으로 가면 대기 어림(분). 행사날 승차 자료가 있는 역만, 없으면 null */
  public record Spot(String name, int hop, double lat, double lng, int rank, String level, String source, int stores, Integer waitMin) {}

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

  private final StationStatRepo stats;
  /** 역별 평소 승차 [하루 평균, 가장 많은 시간대 평균]. 키 = "노선|역" */
  private final Map<String, int[]> normal = loadNormal();

  public AreaService(SubwayRouteService subway, StationRepo stations, StoreRepo stores, StoreDayRepo days, SeatService seats, SeoulDataService seoul,
      StationStatRepo stats) {
    this.stats = stats;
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

  /**
   * 서울 열린데이터 CardSubwayTime(2026년 8월, 역별 시간대 승차) 요약을 읽는다. Docker에서는 data/, 개발 PC에서는 seed/.
   * 이 자료는 한 달 합계라 행사날 시간대를 따로 볼 수 없어서, 역끼리 비교하는 데만 쓴다(loadRatio).
   */
  @SuppressWarnings("unchecked")
  static Map<String, int[]> loadNormal() {
    for (String p : List.of("data/seoul/subway_hourly.json", "seed/seoul/subway_hourly.json")) {
      java.io.File f = new java.io.File(p);
      if (!f.exists()) continue;
      try {
        Map<String, Object> root = tools.jackson.databind.json.JsonMapper.builder().build().readValue(f, Map.class);
        Map<String, int[]> out = new HashMap<>();
        ((Map<String, Map<String, Number>>) root.get("stations")).forEach((k, v) -> out.put(k, new int[] {v.get("day").intValue(), v.get("peak").intValue()}));
        return out;
      } catch (Exception ex) {
        return Map.of();
      }
    }
    return Map.of();
  }

  /**
   * 역 하나의 행사날 부담: 노선마다 (행사날 승차 배수 - 1) × 평소 하루 승차를 더하고, 평소 가장 붐비는 한 시간 승차의 합으로 나눈다.
   * "평소 처리하던 양에 비해 얼마나 더 몰렸나"라서, 행사장 앞 역과 견주면 그 역의 대기가 몇 배인지 어림할 수 있다.
   * 무정차였던 노선은 뺀다. 자료가 없으면 null.
   */
  public static Double load(List<StationStat> st, Map<String, int[]> normal, String station) {
    double extra = 0, cap = 0;
    for (StationStat s : st) {
      if (!s.station.equals(station) || s.blocked) continue;
      int[] n = normal.get(s.line + "|" + s.station);
      if (n == null || n[1] == 0) continue;
      extra += Math.max(0, s.ratio - 1) * n[0];
      cap += n[1];
    }
    return cap == 0 ? null : extra / cap;
  }

  /** 행사장 앞 역 대기(waitAt)를 역별 부담 비율로 나눠 준 대기 어림. 자료가 없는 역은 null. */
  public static Integer stationWait(long m, Double venueLoad, Double stationLoad) {
    if (venueLoad == null || stationLoad == null || venueLoad <= 0) return null;
    return (int) Math.round(waitAt(m) * stationLoad / venueLoad);
  }

  private List<Spot> build(List<SubwayRouteService.Near> near, Event e, LocalDateTime now, long m) {
    Map<Long, String> names = new HashMap<>();
    stations.findAll().forEach(s -> names.put(s.id, s.name));
    List<Store> all = stores.findAll().stream().filter(s -> s.active && "verified".equals(s.verifyStatus)).toList();
    List<StationStat> st = e == null ? List.of() : stats.findByEventIdOrderByRatioDesc(e.id);
    Double venueLoad = e == null ? null : load(st, normal, venueStation(e));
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
      Integer wait = e == null ? null : stationWait(m, venueLoad, load(st, normal, n.name()));
      out.add(new Spot(n.name(), n.hop(), n.lat(), n.lng(), rank, rank > 0 ? LEVEL[rank] : "", source, here.size(), wait));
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

  public record Crowd(String name, double lat, double lng, int rank, String level) {}

  /** 서울 실시간 도시데이터 장소 = 지도에 찍을 역. "역"으로 끝나는 장소는 그 역이다. */
  private static final Map<String, String> PLACES = new LinkedHashMap<>();
  static {
    for (String s : ("가산디지털단지 강남 건대입구 고덕 고속터미널 교대 구로디지털단지 구로 군자 대림 동대문 뚝섬 미아사거리 발산 사당 삼각지 "
        + "서울대입구 선릉 성신여대입구 수유 신도림 신림 양재 역삼 연신내 왕십리 용산 이태원 장지 장한평 천호 충정로 합정 혜화 회기 쌍문 신정네거리 잠실새내 잠실").split(" "))
      PLACES.put(s + "역", s);
    PLACES.putAll(Map.ofEntries(Map.entry("서울역", "서울"), Map.entry("서울식물원·마곡나루역", "마곡나루"), Map.entry("신논현역·논현역", "신논현"),
        Map.entry("신촌·이대역", "신촌"), Map.entry("오목교역·목동운동장", "오목교"), Map.entry("총신대입구(이수)역", "총신대입구"), Map.entry("홍대입구역(2호선)", "홍대입구"),
        Map.entry("여의도", "여의도"), Map.entry("여의도한강공원", "여의나루"), Map.entry("광화문·덕수궁", "광화문"), Map.entry("서촌", "경복궁"),
        Map.entry("인사동", "안국"), Map.entry("익선동", "종로3가"), Map.entry("보신각", "종각"), Map.entry("북창동 먹자골목", "시청"),
        Map.entry("명동 관광특구", "명동"), Map.entry("남대문시장", "회현"), Map.entry("DDP(동대문디자인플라자)", "동대문역사문화공원"),
        Map.entry("DMC(디지털미디어시티)", "디지털미디어시티"), Map.entry("월드컵공원", "월드컵경기장"), Map.entry("김포공항", "김포공항"), Map.entry("노량진", "노량진"),
        Map.entry("가락시장", "가락시장"), Map.entry("압구정로데오거리", "압구정로데오"), Map.entry("성수카페거리", "성수"), Map.entry("서울숲공원", "서울숲"),
        Map.entry("어린이대공원", "어린이대공원"), Map.entry("아차산", "아차산"), Map.entry("잠실종합운동장", "종합운동장"), Map.entry("올림픽공원", "올림픽공원"),
        Map.entry("영등포 타임스퀘어", "영등포"), Map.entry("창동 신경제 중심지", "창동"), Map.entry("청량리 제기동 일대 전통시장", "제기동"), Map.entry("고척돔", "구일")));
  }
  private volatile List<Crowd> crowds = List.of();
  private volatile Instant crowdsAt = Instant.EPOCH;

  /** 서울 주요 장소의 지금 인파(5분 캐시). 손님 위치를 받지 않으려고 전체를 주고, 휴대폰이 가까운 곳만 고른다. */
  public synchronized List<Crowd> crowds() {
    if (crowdsAt.isAfter(Instant.now().minusSeconds(300))) return crowds;
    Map<String, SubwayRouteService.StationInfo> at = new HashMap<>();
    subway.allStations().forEach(s -> at.put(s.name(), s));
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
      List<java.util.concurrent.Future<Crowd>> jobs = new ArrayList<>();
      PLACES.forEach((place, station) -> {
        var s = at.get(station);
        if (s != null) jobs.add(pool.submit(() -> {
          String level = seoul.crowd(place);
          return level.isBlank() ? null : new Crowd(place, s.lat(), s.lng(), SeoulDataService.congestRank(level), level);
        }));
      });
      List<Crowd> out = new ArrayList<>();
      for (var j : jobs) {
        Crowd c = j.get();
        if (c != null) out.add(c);
      }
      crowds = out;
    } catch (Exception e) {
      if (e instanceof InterruptedException) Thread.currentThread().interrupt();
    }
    crowdsAt = Instant.now();
    return crowds;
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

  /** 효과 비교 중 혜택을 보여 주지 않는 묶음: 기기 번호로 반씩 나눈다. 같은 기기는 늘 같은 묶음이다. */
  public static boolean perkHidden(Event e, String device) {
    return e.perkTest && device != null && Math.floorMod(device.hashCode(), 2) == 1;
  }

  /** 기기별 분산 혜택(효과 비교 중이면 절반은 받지 않는다) */
  public static String spreadPerk(Event e, LocalDateTime now, int hop, String device) {
    return perkHidden(e, device) ? null : spreadPerk(e, now, hop);
  }

  /**
   * 분산 혜택: 행사장 앞이 붐빌 때(약간 붐빔 이상) 1~2정거장 가게로 가면 더 주는 혜택. 비용은 상인이 빈 테이블로 낸다(자치구는 방문 1팀당 성과 계약만 낸다는 가정).
   * 붐빔은 종료 기준 시각 모형으로 본다(시연·실시간 같음).
   * shortcut: 혜택 문구가 고정이다. 자치구 예산과 가게별 혜택이 정해지면 행사별 설정으로 바꾼다.
   */
  public static String spreadPerk(Event e, LocalDateTime now, int hop) {
    if (hop < 1) return null;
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
