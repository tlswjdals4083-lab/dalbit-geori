package kr.dalbit.geori.service;

import java.util.*;
import kr.dalbit.geori.common.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 지하철 구간을 실제 노선을 따라 그린다. 서울 열린데이터 지하철역 마스터(역 좌표, 노선, 역 번호)로
 * 노선마다 역을 번호 순으로 잇고, 이름이 같은 역끼리는 환승으로 이어 가장 짧은 길을 찾는다.
 * 지선(5호선 마천행, 하남 연장)처럼 번호가 끊기는 곳은 앞쪽 역 중 가장 가까운 역에 붙인다.
 * 자료를 못 받으면 두 역을 직선으로 잇는다.
 */
@Service
public class SubwayRouteService {
  private static final Logger log = LoggerFactory.getLogger(SubwayRouteService.class);
  private static final double TRANSFER_PENALTY_M = 1500; // 환승 한 번 = 1.5km를 더 타는 셈
  static final Map<String, String> COLORS = Map.ofEntries(
      Map.entry("1호선", "#0052A4"), Map.entry("2호선", "#00A84D"), Map.entry("3호선", "#EF7C1C"),
      Map.entry("4호선", "#00A5DE"), Map.entry("5호선", "#996CAC"), Map.entry("6호선", "#CD7C2F"),
      Map.entry("7호선", "#747F00"), Map.entry("8호선", "#E6186C"), Map.entry("9호선", "#BDB092"),
      Map.entry("9호선(연장)", "#BDB092"), Map.entry("신분당선", "#D4003B"), Map.entry("경의중앙선", "#77C4A3"),
      Map.entry("공항철도1호선", "#0090D2"), Map.entry("신림선", "#6789CA"), Map.entry("우이신설선", "#B0CE18"));

  record Node(int i, String name, String line, double lat, double lng, String id) {}
  record Edge(int to, double w) {}
  /** ids: 역 건물 ID(BLDN_ID). 서울시 역 시간표의 역 코드와 같다. */
  public record Segment(String line, String color, List<double[]> points, List<String> stations, List<String> ids) {}
  public record Route(List<Segment> segments, int stops, int transfers, String source) {}

  private final SeoulDataService seoul;
  private volatile List<Node> nodes = List.of();
  private volatile List<List<Edge>> adj = List.of();
  private volatile boolean loaded;

  public SubwayRouteService(SeoulDataService seoul) {
    this.seoul = seoul;
  }

  static String norm(String n) {
    String s = n.replaceAll("\\(.*\\)", "").strip();
    return s.endsWith("역") && s.length() > 2 ? s.substring(0, s.length() - 1) : s;
  }

  private synchronized void load() {
    if (loaded) return;
    try {
      List<Map<String, Object>> rows = new ArrayList<>(seoul.subwayStations());
      if (rows.isEmpty()) return;
      rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("ROUTE"))).thenComparing(r -> String.valueOf(r.get("BLDN_ID"))));
      List<Node> ns = new ArrayList<>();
      for (Map<String, Object> r : rows) {
        try {
          ns.add(new Node(ns.size(), norm(String.valueOf(r.get("BLDN_NM"))), String.valueOf(r.get("ROUTE")),
              Double.parseDouble(String.valueOf(r.get("LAT"))), Double.parseDouble(String.valueOf(r.get("LOT"))), String.valueOf(r.get("BLDN_ID"))));
        } catch (NumberFormatException ignored) {
        }
      }
      List<List<Edge>> g = new ArrayList<>();
      for (int i = 0; i < ns.size(); i++) g.add(new ArrayList<>());
      // 같은 노선: 바로 앞 번호 역과 잇되, 너무 멀면(지선 시작) 앞쪽 역 중 가장 가까운 역과 잇는다
      int first = 0;
      for (int i = 1; i < ns.size(); i++) {
        Node b = ns.get(i);
        if (!ns.get(i - 1).line().equals(b.line())) { first = i; continue; }
        Node a = ns.get(i - 1);
        if (meters(a, b) > 3500) {
          for (int j = first; j < i; j++) if (meters(ns.get(j), b) < meters(a, b)) a = ns.get(j);
        }
        double w = meters(a, b);
        g.get(a.i()).add(new Edge(b.i(), w));
        g.get(b.i()).add(new Edge(a.i(), w));
      }
      // 이름이 같은 역끼리 환승
      Map<String, List<Node>> byName = new HashMap<>();
      for (Node n : ns) byName.computeIfAbsent(n.name(), k -> new ArrayList<>()).add(n);
      for (List<Node> same : byName.values())
        for (Node a : same) for (Node b : same) if (a != b) g.get(a.i()).add(new Edge(b.i(), TRANSFER_PENALTY_M));
      nodes = ns;
      adj = g;
      loaded = true;
      log.info("지하철역 {}곳으로 노선망을 만들었어요", ns.size());
    } catch (Exception e) {
      log.warn("지하철역 자료를 못 받았어요: {}", e.getMessage());
    }
  }

  /** 이름이 같은 역은 하나로 묶은 서울 지하철역 목록(노선 여러 개면 처음 것). 자료를 못 받으면 빈 목록. */
  public record StationInfo(String name, String line, String color, double lat, double lng, List<String> lines) {}

  public List<StationInfo> allStations() {
    load();
    Map<String, List<Node>> byName = new LinkedHashMap<>();
    for (Node n : nodes) byName.computeIfAbsent(n.name(), k -> new ArrayList<>()).add(n);
    List<StationInfo> out = new ArrayList<>();
    for (var en : byName.entrySet()) {
      Node n = en.getValue().get(0);
      List<String> lines = en.getValue().stream().map(Node::line).distinct().toList();
      out.add(new StationInfo(en.getKey(), n.line(), color(n.line()), n.lat(), n.lng(), lines));
    }
    return out;
  }

  /** 정거장 수로 센 가까운 역 하나: 이름, 몇 정거장, 위치 */
  public record Near(String name, int hop, double lat, double lng) {}

  /** 지점에서 maxM 안의 가장 가까운 역 이름. 없으면 null. */
  public String nearestName(double lat, double lng, double maxM) {
    load();
    Node best = null;
    for (Node n : nodes) if (best == null || Util.meters(lat, lng, n.lat(), n.lng()) < Util.meters(lat, lng, best.lat(), best.lng())) best = n;
    return best != null && Util.meters(lat, lng, best.lat(), best.lng()) <= maxM ? best.name() : null;
  }

  /** name역에서 maxHops정거장 안의 역들(가까운 순). 갈아타기는 정거장으로 세지 않는다. */
  public List<Near> within(String name, int maxHops) {
    load();
    List<Node> ns = nodes;
    Map<String, Integer> h = hops(ns, adj, norm(name), maxHops);
    Map<String, Node> first = new HashMap<>();
    for (Node n : ns) first.putIfAbsent(n.name(), n);
    return h.entrySet().stream().sorted(Map.Entry.comparingByValue())
        .map(e -> new Near(e.getKey(), e.getValue(), first.get(e.getKey()).lat(), first.get(e.getKey()).lng())).toList();
  }

  static final java.util.regex.Pattern EXPRESS = java.util.regex.Pattern.compile("GTX|광역급행");

  /** 0-1 너비 우선: 같은 이름 역 사이(갈아타기)는 0, 이웃 역은 1정거장. 결과는 역 이름 → 정거장 수. */
  static Map<String, Integer> hops(List<Node> ns, List<List<Edge>> g, String start, int maxHops) {
    int[] d = new int[ns.size()];
    Arrays.fill(d, Integer.MAX_VALUE);
    Deque<Integer> q = new ArrayDeque<>();
    for (Node n : ns) if (n.name().equals(start)) { d[n.i()] = 0; q.add(n.i()); }
    while (!q.isEmpty()) {
      int u = q.poll();
      for (Edge e : g.get(u)) {
        // GTX처럼 몇 km를 한 번에 가는 급행은 "골목 1~2정거장"이 아니라서 세지 않는다(서울역 → 삼성이 1정거장)
        if (EXPRESS.matcher(ns.get(e.to()).line()).find()) continue;
        int c = ns.get(e.to()).name().equals(ns.get(u).name()) ? 0 : 1;
        if (d[u] + c < d[e.to()] && d[u] + c <= maxHops) {
          d[e.to()] = d[u] + c;
          if (c == 0) q.addFirst(e.to()); else q.addLast(e.to());
        }
      }
    }
    Map<String, Integer> out = new HashMap<>();
    for (Node n : ns) if (d[n.i()] != Integer.MAX_VALUE) out.merge(n.name(), d[n.i()], Math::min);
    return out;
  }

  /** 조건에 맞는 노선의 역들: [이름, 역 ID] */
  public List<String[]> stationsOfLine(java.util.function.Predicate<String> lineMatch) {
    load();
    List<String[]> out = new ArrayList<>();
    for (Node n : nodes) if (lineMatch.test(n.line())) out.add(new String[] {n.name(), n.id()});
    return out;
  }

  /** from역에서 to역까지 노선을 따라가는 길. 노선이 바뀌는 곳마다 구간을 나눈다. */
  public Route route(String fromName, double fromLat, double fromLng, String toName, double toLat, double toLng) {
    return route(fromName, fromLat, fromLng, toName, toLat, toLng, line -> true);
  }

  /** lineOk가 false인 노선은 지나지 않는 길(막차 계산 때 시간표가 없는 노선을 피하려고) */
  public Route route(String fromName, double fromLat, double fromLng, String toName, double toLat, double toLng,
      java.util.function.Predicate<String> lineOk) {
    load();
    String f = norm(fromName), t = norm(toName);
    List<Node> ns = nodes;
    List<Integer> starts = new ArrayList<>();
    Set<Integer> goals = new HashSet<>();
    for (Node n : ns) {
      if (n.name().equals(f)) starts.add(n.i());
      if (n.name().equals(t)) goals.add(n.i());
    }
    if (starts.isEmpty() || goals.isEmpty()) return straight(fromName, fromLat, fromLng, toName, toLat, toLng);
    double[] dist = new double[ns.size()];
    int[] prev = new int[ns.size()];
    Arrays.fill(dist, Double.MAX_VALUE);
    Arrays.fill(prev, -1);
    PriorityQueue<double[]> pq = new PriorityQueue<>(Comparator.comparingDouble(x -> x[0]));
    for (int s : starts) {
      dist[s] = 0;
      pq.add(new double[] {0, s});
    }
    int end = -1;
    while (!pq.isEmpty()) {
      double[] cur = pq.poll();
      int u = (int) cur[1];
      if (cur[0] > dist[u]) continue;
      if (goals.contains(u)) { end = u; break; }
      for (Edge e : adj.get(u)) {
        if (!lineOk.test(ns.get(e.to()).line())) continue;
        double nd = dist[u] + e.w();
        if (nd < dist[e.to()]) {
          dist[e.to()] = nd;
          prev[e.to()] = u;
          pq.add(new double[] {nd, e.to()});
        }
      }
    }
    if (end < 0) return straight(fromName, fromLat, fromLng, toName, toLat, toLng);
    LinkedList<Node> path = new LinkedList<>();
    for (int v = end; v >= 0; v = prev[v]) path.addFirst(ns.get(v));
    // 노선별 구간으로 나눈다(환승은 같은 이름의 역 사이 이동이라 선이 생기지 않는다)
    List<Segment> segs = new ArrayList<>();
    List<double[]> pts = new ArrayList<>();
    List<String> names = new ArrayList<>();
    List<String> ids = new ArrayList<>();
    String line = null;
    int stops = 0;
    for (Node n : path) {
      if (line != null && !line.equals(n.line())) {
        if (pts.size() > 1) segs.add(new Segment(line, color(line), pts, names, ids));
        pts = new ArrayList<>();
        names = new ArrayList<>();
        ids = new ArrayList<>();
      } else if (line != null) stops++;
      line = n.line();
      pts.add(new double[] {n.lat(), n.lng()});
      names.add(n.name());
      ids.add(n.id());
    }
    if (pts.size() > 1) segs.add(new Segment(line, color(line), pts, names, ids));
    if (segs.isEmpty()) return straight(fromName, fromLat, fromLng, toName, toLat, toLng);
    return new Route(segs, stops, segs.size() - 1, "서울시 지하철역 정보");
  }

  private Route straight(String fromName, double fromLat, double fromLng, String toName, double toLat, double toLng) {
    return new Route(List.of(new Segment("", null, List.of(new double[] {fromLat, fromLng}, new double[] {toLat, toLng}),
        List.of(fromName, toName), List.of())), 0, 0, "직선 추정");
  }

  static String color(String line) {
    return COLORS.getOrDefault(line, "#6B7280");
  }

  static double meters(Node a, Node b) {
    double r = 6371000, t = Math.PI / 180;
    double dLat = (b.lat() - a.lat()) * t, dLng = (b.lng() - a.lng()) * t;
    double x = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(a.lat() * t) * Math.cos(b.lat() * t) * Math.pow(Math.sin(dLng / 2), 2);
    return 2 * r * Math.asin(Math.sqrt(x));
  }
}
