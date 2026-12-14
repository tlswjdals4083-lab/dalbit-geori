package kr.dalbit.geori.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 서울시 역 시간표(SearchSTNTimeTableByIDService)로 실제 막차를 계산한다.
 *
 * <p>노선망에서 찾은 길(구간마다 타는 역·내리는 역)을 뒤에서부터 거꾸로 맞춘다:
 * 마지막 구간에서 내릴 역까지 실제로 가는 가장 늦은 열차(같은 열차번호가 내릴 역 시간표에도 있는 것)를 고르고,
 * 그 열차를 타려면 갈아타는 역에 {@value #TRANSFER_MIN}분 전까지 도착해야 하니 앞 구간에서 그 시각까지 도착하는 가장 늦은 열차를 고른다.
 * 첫 구간의 출발 시각이 "출발역에서 이 역 방향 막차"다.
 *
 * <p>시간표는 data/timetable/에 저장해 두고 일주일 동안 다시 받지 않는다.
 */
@Service
public class LastTrainService {
  private static final Logger log = LoggerFactory.getLogger(LastTrainService.class);
  static final int TRANSFER_MIN = 4;
  /** 계산 방식이 바뀌면 올려서 다시 계산하게 한다 */
  public static final String SOURCE = "timetable.v5";
  private static final Path CACHE = Path.of("data", "timetable");

  /** 한 열차가 한 역을 지나는 기록. 시각은 서비스일 0시 기준 분(새벽 1시 = 25*60). */
  record Pass(String trainNo, int inout, double arr, double dep, String end) {}
  /** 막차 계산 결과: 출발역 출발, 내릴 역 도착(분), 갈아타는 역 */
  public record Result(int departMin, int arriveMin, List<String> transfers) {}

  private final SeoulDataService seoul;
  private final SubwayRouteService subway;
  /** 시간표 자료가 없는 노선(신림선·공항철도 등). 막차를 계산할 때는 이 노선을 피해 길을 다시 찾는다. */
  private final Set<String> noTimetable = ConcurrentHashMap.newKeySet();
  private final Map<String, Map<String, String>> codes = new ConcurrentHashMap<>(); // 역 이름 → (노선 키 → 역 코드)
  private final Map<String, List<Pass>> tables = new ConcurrentHashMap<>();
  private volatile boolean codesLoaded;
  private volatile boolean apiBlocked;

  public LastTrainService(SeoulDataService seoul, SubwayRouteService subway) {
    this.seoul = seoul;
    this.subway = subway;
  }

  public boolean available() {
    return seoul.enabled() && !apiBlocked;
  }

  public static int weekTag(LocalDate d) {
    return d.getDayOfWeek() == DayOfWeek.SATURDAY ? 2 : d.getDayOfWeek() == DayOfWeek.SUNDAY ? 3 : 1;
  }

  /** "05호선"·"5호선"·"공항철도1호선"·"경의중앙선" 등을 같은 키로 */
  static String lineKey(String s) {
    String l = s.replaceAll("\\(.*\\)", "").strip();
    if (l.matches("0?\\d호선")) return l.replaceFirst("^0", "");
    // 서울시 역 정보는 코레일 구간을 옛 노선 이름으로 쓴다(시간표 쪽은 몇 호선)
    switch (l) {
      case "경부선", "경인선", "경원선", "장항선" -> { return "1호선"; }
      case "일산선" -> { return "3호선"; }
      case "과천선", "안산선", "진접선" -> { return "4호선"; }
      case "별내선" -> { return "8호선"; }
      case "중앙선" -> { return "경의중앙"; }
      case "수도권 광역급행철도" -> { return "GTX-A"; }
      default -> { }
    }
    if (l.contains("신분당")) return "신분당";
    if (l.contains("공항")) return "공항철도";
    if (l.contains("경의")) return "경의중앙";
    if (l.contains("우이")) return "우이신설";
    if (l.contains("김포")) return "김포골드";
    if (l.contains("수인") || l.contains("분당")) return "수인분당";
    return l;
  }

  private synchronized void loadCodes() {
    if (codesLoaded) return;
    for (Map<String, Object> r : seoul.stationCodes()) {
      String name = SubwayRouteService.norm(String.valueOf(r.get("STATION_NM")));
      codes.computeIfAbsent(name, k -> new ConcurrentHashMap<>()).put(lineKey(String.valueOf(r.get("LINE_NUM"))), String.valueOf(r.get("STATION_CD")));
    }
    codesLoaded = !codes.isEmpty();
  }

  /**
   * 시간표가 있는 역 코드. 역 건물 ID(=역 코드)를 먼저 쓰고, 그 코드에 시간표가 없으면
   * (서울역의 경부선 1001처럼) 같은 이름·같은 노선의 다른 코드를 쓴다.
   */
  private String code(String id, String station, String line, int week) {
    List<String> cand = new ArrayList<>();
    if (id != null && !id.isBlank()) cand.add(id);
    Map<String, String> m = codes.get(SubwayRouteService.norm(station));
    if (m != null) {
      String c = m.get(lineKey(line));
      if (c != null && !cand.contains(c)) cand.add(c);
    }
    for (String c : cand) if (!passes(c, week).isEmpty()) return c;
    return null;
  }

  static double minutes(Object hms) {
    String s = String.valueOf(hms);
    if (s.length() < 5 || s.startsWith("00:00:00")) return -1;
    String[] p = s.split(":");
    try {
      int h = Integer.parseInt(p[0]);
      if (h < 4) h += 24; // 새벽 0~3시는 전날 서비스일의 24~27시
      return h * 60 + Integer.parseInt(p[1]) + (p.length > 2 ? Integer.parseInt(p[2]) / 60.0 : 0);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  /** 한 역의 양방향 시간표(파일에 있으면 파일에서) */
  List<Pass> passes(String code, int week) {
    String k = code + "_" + week;
    List<Pass> got = tables.get(k);
    if (got != null) return got;
    Path f = CACHE.resolve(k + ".csv");
    try {
      // shortcut: 시간표는 1년에 몇 번만 바뀌어 90일 동안 파일을 그대로 쓴다. 개편이 있으면 data/timetable을 지우고 다시 켠다.
      if (Files.exists(f) && Files.getLastModifiedTime(f).toInstant().isAfter(java.time.Instant.now().minus(java.time.Duration.ofDays(90)))) {
        List<Pass> out = new ArrayList<>();
        for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
          String[] c = line.split(",", -1);
          if (c.length == 5) out.add(new Pass(c[0], Integer.parseInt(c[1]), Double.parseDouble(c[2]), Double.parseDouble(c[3]), c[4]));
        }
        tables.put(k, out);
        return out;
      }
    } catch (IOException | NumberFormatException ignored) {
    }
    List<Pass> out = new ArrayList<>();
    try {
      fetchInto(out, code, week);
    } catch (IllegalStateException e) {
      if (Files.exists(f)) { // 받기 실패(해외 서버에서 막힘 등): 오래된 파일이라도 쓴다
        List<Pass> old = readFile(f);
        tables.put(k, old);
        return old;
      }
      throw e;
    }
    if (out.isEmpty() && Files.exists(f)) {
      List<Pass> old = readFile(f);
      tables.put(k, old);
      return old;
    }
    tables.put(k, out);
    try {
      Files.createDirectories(CACHE);
      StringBuilder sb = new StringBuilder();
      for (Pass p : out) sb.append(p.trainNo()).append(',').append(p.inout()).append(',').append(p.arr()).append(',').append(p.dep()).append(',').append(p.end()).append('\n');
      Files.writeString(f, sb, StandardCharsets.UTF_8);
    } catch (IOException e) {
      log.debug("시간표를 파일에 못 남겼어요: {}", e.getMessage());
    }
    return out;
  }

  private static List<Pass> readFile(Path f) {
    List<Pass> out = new ArrayList<>();
    try {
      for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
        String[] c = line.split(",", -1);
        if (c.length == 5) out.add(new Pass(c[0], Integer.parseInt(c[1]), Double.parseDouble(c[2]), Double.parseDouble(c[3]), c[4]));
      }
    } catch (IOException | NumberFormatException ignored) {
    }
    return out;
  }

  private void fetchInto(List<Pass> out, String code, int week) {
    for (int inout = 1; inout <= 2; inout++) {
      for (Map<String, Object> r : seoul.timetable(code, week, inout)) {
        double arr = minutes(r.get("ARRIVETIME")), dep = minutes(r.get("LEFTTIME"));
        if (dep < 0) dep = arr;
        if (arr < 0) arr = dep;
        if (dep < 0) continue;
        out.add(new Pass(String.valueOf(r.get("TRAIN_NO")), inout, arr, dep, String.valueOf(r.get("SUBWAYENAME")).replace(",", " ")));
      }
    }
  }

  /** 한 구간(같은 노선)에서 타는 역 출발 → 내릴 역 도착 쌍. 같은 열차번호로 맞춘다. 늦게 출발하는 순. */
  List<double[]> rides(Leg l, int week) {
    String cf = code(l.fromId(), l.from(), l.line(), week), ct = code(l.toId(), l.to(), l.line(), week);
    if (cf == null || ct == null) return List.of();
    List<Pass> a = passes(cf, week), b = passes(ct, week);
    // 운영사가 다른 구간(코레일·서울교통공사)은 상행·하행 표기가 엇갈릴 수 있어 열차번호로만 맞춘다
    Map<String, List<Pass>> atTo = new HashMap<>();
    for (Pass p : b) atTo.computeIfAbsent(p.trainNo(), k -> new ArrayList<>()).add(p);
    List<double[]> out = new ArrayList<>();
    for (Pass p : a) {
      for (Pass q : atTo.getOrDefault(p.trainNo(), List.of())) {
        if (q.arr() > p.dep() && q.arr() - p.dep() < 150) { out.add(new double[] {p.dep(), q.arr()}); break; }
      }
    }
    out.sort((x, y) -> Double.compare(y[0], x[0]));
    return out;
  }

  /** 시간표로 볼 한 구간: 노선 이름만 바뀌는 곳(9호선 → 9호선 연장)은 갈아타지 않으니 하나로 합친다. */
  public record Leg(String line, List<String> stations, List<String> ids) {
    public String from() { return stations.get(0); }
    public String to() { return stations.get(stations.size() - 1); }
    String fromId() { return ids.isEmpty() ? null : ids.get(0); }
    String toId() { return ids.isEmpty() ? null : ids.get(ids.size() - 1); }
    Leg sub(int a, int b) {
      return new Leg(line, stations.subList(a, b + 1), ids.isEmpty() ? List.of() : ids.subList(a, b + 1));
    }
  }

  public static List<Leg> legs(List<SubwayRouteService.Segment> segs) {
    List<Leg> out = new ArrayList<>();
    for (SubwayRouteService.Segment sg : segs) {
      Leg cur = new Leg(sg.line(), sg.stations(), sg.ids());
      if (!out.isEmpty()) {
        Leg prev = out.get(out.size() - 1);
        if (lineKey(prev.line()).equals(lineKey(cur.line()))) {
          List<String> st = new ArrayList<>(prev.stations()), ids = new ArrayList<>(prev.ids());
          int skip = cur.from().equals(prev.to()) ? 1 : 0;
          st.addAll(cur.stations().subList(skip, cur.stations().size()));
          if (!ids.isEmpty() && !cur.ids().isEmpty()) ids.addAll(cur.ids().subList(Math.min(skip, cur.ids().size()), cur.ids().size()));
          else ids = new ArrayList<>();
          out.set(out.size() - 1, new Leg(prev.line(), st, ids));
          continue;
        }
      }
      out.add(cur);
    }
    return out;
  }

  private static double[] latest(List<double[]> rides, double deadline) {
    for (double[] r : rides) if (r[1] <= deadline) return r;
    return null;
  }

  private static List<String> idsOf(String a, String b) {
    return a == null || b == null ? List.of() : List.of(a, b);
  }

  /**
   * 시간표가 없는 노선의 역(신림선·우이신설선 등) 막차 어림: 그 노선으로 갈아타는 역까지의 실제 막차에서
   * {@value #UNKNOWN_LINE_MARGIN}분을 뺀다. 갈아타는 역까지도 못 맞추면 null.
   */
  public Integer estimateViaBoundary(String fromName, double fromLat, double fromLng, String toName, double toLat, double toLng, int week) {
    if (!available()) return null;
    SubwayRouteService.Route r = subway.route(fromName, fromLat, fromLng, toName, toLat, toLng);
    if (r.segments().isEmpty() || !r.source().startsWith("서울시")) return null;
    for (Leg l : legs(r.segments())) {
      if (!noTimetable.contains(lineKey(l.line()))) continue;
      if (l.from().equals(SubwayRouteService.norm(fromName))) return null;
      SubwayRouteService.Route toBoundary = subway.route(fromName, fromLat, fromLng, l.from(), 0, 0, line -> !noTimetable.contains(lineKey(line)));
      Result x = lastTrain(toBoundary, week);
      return x == null ? null : x.departMin() - UNKNOWN_LINE_MARGIN;
    }
    return null;
  }

  static final int UNKNOWN_LINE_MARGIN = 10;

  /**
   * 화면에 보여 줄 길: 막차를 계산한 길과 같게, 시간표가 없는 노선(신림선 등)은 되도록 피한다.
   * 그 노선으로만 갈 수 있는 역이면 원래 길.
   */
  public SubwayRouteService.Route preferredRoute(String fromName, double fromLat, double fromLng, String toName, double toLat, double toLng) {
    if (!noTimetable.isEmpty()) {
      SubwayRouteService.Route r = subway.route(fromName, fromLat, fromLng, toName, toLat, toLng, line -> !noTimetable.contains(lineKey(line)));
      if (!r.segments().isEmpty() && r.source().startsWith("서울시")) return r;
    }
    return subway.route(fromName, fromLat, fromLng, toName, toLat, toLng);
  }

  /**
   * from역에서 to역까지 실제 막차. 시간표가 없는 노선을 지나는 길이면 그 노선을 빼고 길을 다시 찾는다.
   * 내릴 역이 그런 노선에만 있으면 null(어림값을 쓴다).
   */
  public Result lastTrain(String fromName, double fromLat, double fromLng, String toName, double toLat, double toLng, int week) {
    if (!available()) return null;
    loadCodes();
    for (int tries = 0; tries < 6; tries++) {
      SubwayRouteService.Route r = subway.route(fromName, fromLat, fromLng, toName, toLat, toLng, line -> !noTimetable.contains(lineKey(line)));
      if (r.segments().isEmpty() || !r.source().startsWith("서울시")) return null;
      boolean learned = false;
      for (Leg l : legs(r.segments())) {
        // 1~9호선은 역 하나가 비어도 노선 전체를 빼지 않는다(그 역만 실패로 둔다)
        String key = lineKey(l.line());
        if (!key.matches("\\d호선") && code(l.fromId(), l.from(), l.line(), week) == null && code(l.toId(), l.to(), l.line(), week) == null) {
          learned |= noTimetable.add(key);
        }
      }
      if (!learned) return lastTrain(r, week);
    }
    return null;
  }

  /** 노선망의 길로 막차를 계산한다. 시간표가 없거나 이을 수 없으면 null. */
  public Result lastTrain(SubwayRouteService.Route route, int week) {
    if (!available() || route.segments().isEmpty() || !route.source().startsWith("서울시")) return null;
    try {
      loadCodes();
      if (!codesLoaded) return null;
      List<Leg> legs = legs(route.segments());
      double deadline = Double.MAX_VALUE;
      double arriveFinal = -1;
      double depart = -1;
      List<String> transfers = new ArrayList<>();
      for (int i = legs.size() - 1; i >= 0; i--) {
        Leg l = legs.get(i);
        double[] pick = latest(rides(l, week), deadline);
        if (pick == null) {
          // 한 열차로 못 가는 구간(2호선 지선, 6호선 응암 순환, 3호선 일산선 경계 등): 같은 노선의 다른 역에서 갈아탄다
          double[] best = null;
          String via = null;
          for (String[] x : subway.stationsOfLine(line -> lineKey(line).equals(lineKey(l.line())))) {
            if (x[0].equals(l.from()) || x[0].equals(l.to())) continue;
            double[] tail = latest(rides(new Leg(l.line(), List.of(x[0], l.to()), idsOf(x[1], l.toId())), week), deadline);
            if (tail == null) continue;
            double[] head = latest(rides(new Leg(l.line(), List.of(l.from(), x[0]), idsOf(l.fromId(), x[1])), week), tail[0] - TRANSFER_MIN);
            if (head != null && (best == null || head[0] > best[0])) { best = new double[] {head[0], tail[1]}; via = x[0]; }
          }
          if (best == null) return null;
          pick = best;
          transfers.add(0, via);
        }
        if (i == legs.size() - 1) arriveFinal = pick[1];
        depart = pick[0];
        deadline = pick[0] - TRANSFER_MIN;
        if (i > 0) transfers.add(0, l.from());
      }
      return new Result((int) Math.floor(depart), (int) Math.ceil(arriveFinal), transfers);
    } catch (IllegalStateException e) {
      if (!String.valueOf(e.getMessage()).contains("시간표 호출 오류")) return null; // 잠깐 끊긴 것: 이 역만 건너뛴다
      // 호출 한도 초과 등: 이번 실행에서는 더 부르지 않는다
      apiBlocked = true;
      log.warn("역 시간표를 더 받지 못했어요({}). 남은 역은 어림값을 써요", e.getMessage());
      return null;
    }
  }
}
