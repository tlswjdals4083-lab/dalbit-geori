package kr.encore.alley.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import kr.encore.alley.domain.Event;
import kr.encore.alley.domain.Repos.EventRepo;
import kr.encore.alley.domain.Repos.StationRepo;
import kr.encore.alley.domain.Station;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 집 방향으로 고를 수 있는 역을 서울시 지하철역 정보(subwayStationMaster) 전체로 늘린다.
 * 시연용으로 직접 넣은 12개 역은 그대로 두고, 없는 역만 더한다.
 * 타는 시간과 막차는 행사 출발역에서 노선망을 따라간 정거장·환승 수로 어림하고, estimated=true로 표시한다.
 */
@Component
public class StationCatalogSync {
  private static final Logger log = LoggerFactory.getLogger(StationCatalogSync.class);
  /** 행사 출발역 기준 막차 어림의 출발점(24:40). 환승·먼 거리·광역 노선이면 앞당긴다. */
  static final int BASE_LAST_TRAIN = 1480;
  static final Set<String> REGIONAL = Set.of("경의중앙선", "공항철도1호선", "신분당선", "경춘선", "수인분당선", "서해선", "김포골드라인");

  private final StationRepo stations;
  private final EventRepo events;
  private final SubwayRouteService subway;
  private final LastTrainService lastTrains;
  private final RouteStoreSeeder routeStores;

  public StationCatalogSync(StationRepo stations, EventRepo events, SubwayRouteService subway, LastTrainService lastTrains,
      RouteStoreSeeder routeStores) {
    this.routeStores = routeStores;
    this.lastTrains = lastTrains;
    this.stations = stations;
    this.events = events;
    this.subway = subway;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onReady() {
    // 서울시 자료를 받는 데 몇 초 걸릴 수 있어 서버 시작을 막지 않게 따로 돈다
    Thread t = new Thread(this::sync, "station-catalog");
    t.setDaemon(true);
    t.start();
  }

  void sync() {
    try {
      List<SubwayRouteService.StationInfo> all = subway.allStations();
      if (all.isEmpty()) {
        log.info("서울시 지하철역 정보를 못 받아 시연용 역만 써요");
        return;
      }
      Event e = events.findAll().stream().findFirst().orElse(null);
      if (e == null) return;
      Station origin = stations.findById(e.originStationId).orElse(null);
      if (origin == null) return;
      // 서울 밖 역(용인 에버라인 등)은 길찾기도 서울 안만 되므로 빼고, 예전에 넣은 것도 지운다
      for (Station s : stations.findAll())
        if (Boolean.TRUE.equals(s.estimated) && !inSeoul(s.lat, s.lng)) stations.delete(s);
      Set<String> have = new HashSet<>();
      for (Station s : stations.findAll()) have.add(SubwayRouteService.norm(s.name));
      int added = 0;
      for (SubwayRouteService.StationInfo si : all) {
        if (have.contains(si.name()) || !inSeoul(si.lat(), si.lng())) continue;
        SubwayRouteService.Route r = subway.route(origin.name, origin.lat, origin.lng, si.name(), si.lat(), si.lng());
        boolean onNetwork = !r.segments().isEmpty() && r.source().startsWith("서울시");
        int stops = onNetwork ? r.stops() : (int) Math.round(kr.encore.alley.common.Util.meters(origin.lat, origin.lng, si.lat(), si.lng()) / 1200);
        int transfers = onNetwork ? r.transfers() : 1;
        Station s = new Station();
        s.name = si.name();
        s.line = si.line();
        s.lineColor = si.color();
        s.lat = si.lat();
        s.lng = si.lng();
        s.rideMin = Math.max(2, stops * 2 + transfers * 5);
        s.lastTrainMin = lastTrain(s.rideMin, transfers, si.lines());
        s.estimated = true;
        stations.save(s);
        have.add(si.name());
        added++;
      }
      if (added > 0) log.info("집 방향 역을 {}곳 더했어요(서울시 지하철역 정보)", added);
      routeStores.ensure(); // 역이 다 들어온 뒤에 집 가는 길 시연 가게를 둔다
      syncLastTrains(e, origin);
    } catch (Exception ex) {
      log.warn("역 목록을 늘리지 못했어요: {}", ex.getMessage());
    }
  }

  /** 역마다 서울시 역 시간표로 실제 막차를 맞춘다. 일주일에 한 번. 못 맞춘 역은 어림값(또는 시연값)을 그대로 둔다. */
  void syncLastTrains(Event e, Station origin) {
    if (!lastTrains.available()) return;
    int week = LastTrainService.weekTag(e.serviceDate);
    java.time.LocalDate today = java.time.LocalDate.now();
    int done = 0, failed = 0;
    for (Station s : stations.findAll()) {
      if (s.id.equals(origin.id)) continue;
      if (LastTrainService.SOURCE.equals(s.lastTrainSource) && s.lastTrainChecked != null && s.lastTrainChecked.isAfter(today.minusDays(7))) continue;
      if (!lastTrains.available()) break;
      LastTrainService.Result lt = lastTrains.lastTrain(origin.name, origin.lat, origin.lng, s.name, s.lat, s.lng, week);
      if (lt == null) {
        failed++;
        if (Boolean.TRUE.equals(s.estimated)) {
          s.lastTrainSource = "estimate";
          Integer est = lastTrains.estimateViaBoundary(origin.name, origin.lat, origin.lng, s.name, s.lat, s.lng, week);
          if (est != null) s.lastTrainMin = est;
        }
        // 다음에 서버가 뜰 때 다시 맞춰 본다(받아 둔 시간표는 파일에서 읽어서 거의 다시 부르지 않는다)
        stations.save(s);
        continue;
      }
      s.lastTrainMin = lt.departMin();
      s.lastTrainArriveMin = lt.arriveMin();
      s.rideMin = Math.max(1, lt.arriveMin() - lt.departMin());
      s.lastTrainSource = LastTrainService.SOURCE;
      s.estimated = false;
      s.lastTrainChecked = today;
      stations.save(s);
      done++;
      if (done % 50 == 0) log.info("실제 막차를 {}곳 맞췄어요", done);
    }
    if (done + failed > 0) log.info("실제 막차: 시간표로 {}곳 맞춤, {}곳은 시간표가 없어 어림값", done, failed);
  }

  /** 서울과 바로 붙은 곳까지(걷는 길 찾기와 같은 범위) */
  static boolean inSeoul(double lat, double lng) {
    return lat >= 37.42 && lat <= 37.70 && lng >= 126.76 && lng <= 127.19;
  }

  static int lastTrain(int rideMin, int transfers, List<String> lines) {
    int m = BASE_LAST_TRAIN - transfers * 12;
    if (rideMin > 40) m -= 8;
    if (lines.stream().allMatch(REGIONAL::contains)) m -= 10;
    return Math.max(1410, Math.min(BASE_LAST_TRAIN, m));
  }
}
