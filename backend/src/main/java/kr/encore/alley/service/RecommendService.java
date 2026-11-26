package kr.encore.alley.service;

import java.time.LocalDateTime;
import java.util.*;
import kr.encore.alley.common.ApiException;
import kr.encore.alley.common.Util;
import kr.encore.alley.domain.*;
import kr.encore.alley.domain.Repos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 귀갓길 추천(F-S04). 행사장 근처 가게는 "막차 시각 - 역까지 걷는 시간"까지, 내리는 역 근처 가게는 라스트오더까지 머물 수
 * 있다. 같은 가게를 동시에 보는 사람 수는 남은 테이블 x 3으로 묶는다(R-05, 쏠림 방지).
 */
@Service
public class RecommendService {
  public static final int MIN_STAY = 30;
  public static final int VIEWERS_PER_TABLE = 3;
  public static final int VIEW_WINDOW_MIN = 10;
  public static final int LAST_TRAIN_BUFFER_MIN = 10;

  private final StoreRepo stores;
  private final StationRepo stations;
  private final StoreDayRepo days;
  private final TripRepo trips;
  private final ActivityRepo acts;
  private final SeatService seats;

  public RecommendService(StoreRepo stores, StationRepo stations, StoreDayRepo days, TripRepo trips,
      ActivityRepo acts, SeatService seats) {
    this.stores = stores;
    this.stations = stations;
    this.days = days;
    this.trips = trips;
    this.acts = acts;
    this.seats = seats;
  }

  public record Card(Long storeId, String name, String category, String where, String seats,
      int availableTables, String stayUntil, String window, String deal, double barLeft,
      double barWidth, boolean nearHome) {}

  public record QueueCard(Long storeId, String name, String category, int waitingTeams, int waitMin) {}

  public record Result(String now, String lastTrain, String destination, String destLine,
      boolean ended, List<Card> stores, List<QueueCard> queueStores) {}

  /** 노출 상한(R-06): 최근 본 다른 기기 수가 남은 테이블 x 3 이상이면 붐빈다. */
  public static boolean crowded(long viewers, int avail) {
    return viewers >= (long) avail * VIEWERS_PER_TABLE;
  }

  public Trip trip(Event e, String device) {
    return trips.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, device)
        .orElseThrow(() -> ApiException.notFound("TRIP_NOT_FOUND", "먼저 내릴 역을 골라 주세요"));
  }

  /** 가게에 머물 수 있는 마지막 시각(분). 막차 걱정이 없으면 라스트오더. */
  public int stayUntil(Event e, Store s, Station dest) {
    return stayUntilMin(s, dest);
  }

  /** 막차 출발 - 역까지 걷는 시간 - 여유 10분(표 사고·개찰구 대기). 막차 걱정이 없으면 라스트오더. */
  public static int stayUntilMin(Store s, Station dest) {
    if (Objects.equals(s.stationId, dest.id)) return s.lastOrderMin;
    return Math.min(dest.lastTrainMin - s.walkMin - LAST_TRAIN_BUFFER_MIN, s.lastOrderMin + 30);
  }

  @Transactional
  public Result recommend(Event e, String device) {
    Trip t = trip(e, device);
    Station dest = stations.findById(t.destStationId).orElseThrow();
    LocalDateTime nowT = EventService.now(e);
    int now = EventService.minutes(e, nowT);
    int lastTrain = dest.lastTrainMin;
    double span = Math.max(1, lastTrain - now);
    Map<Long, String> stationNames = new HashMap<>();
    stations.findAll().forEach(s -> stationNames.put(s.id, s.name));

    List<Card> near = new ArrayList<>(), home = new ArrayList<>();
    List<QueueCard> queued = new ArrayList<>();
    for (Store s : stores.findAll()) {
      boolean atOrigin = Objects.equals(s.stationId, e.originStationId);
      boolean atHome = Objects.equals(s.stationId, dest.id);
      if (!atOrigin && !atHome) continue;
      StoreDay d = days.findByEventIdAndStoreId(e.id, s.id).orElse(null);
      if (!SeatService.open(s, d, nowT)) continue;
      int avail = seats.bookable(e, d, nowT);
      if (avail <= 0) {
        if (d.queueOpen && atOrigin) {
          int w = seats.waitingCount(e, s.id);
          queued.add(new QueueCard(s.id, s.name, s.category, w, (w + 1) * SeatService.MIN_PER_TEAM));
        }
        continue;
      }
      int until = stayUntil(e, s, dest);
      int arrive = atHome ? now + 5 + dest.rideMin + s.walkMin : now + s.walkMin;
      if (until - arrive < MIN_STAY) continue;
      long viewers = acts.recentViewers(e.id, s.id, nowT.minusMinutes(VIEW_WINDOW_MIN), device);
      if (crowded(viewers, avail)) continue; // 이미 충분히 많은 사람이 보고 있음

      String where = atHome
          ? "내리는 역(" + dest.name + ") " + s.exitName + "에서 " + s.walkMin + "분"
          : Util.exitLabel(stationNames.get(s.stationId), s.exitName) + "에서 걸어서 " + s.walkMin + "분";
      String window = atHome ? "집 근처라 막차 걱정 없음" : Util.hhmm(until) + "까지 있다가 역으로";
      String deal = s.benefitHidden || s.benefitText == null ? "" : s.benefitText;
      double left = Math.max(0, (arrive - now) / span * 100);
      double width = Math.max(4, Math.min(100 - left, (Math.min(until, lastTrain) - arrive) / span * 100));
      Card c = new Card(s.id, s.name, s.category, where, avail + "팀 남음", avail, Util.hhmm(until), window,
          deal, round(left), round(width), atHome);
      (atHome ? home : near).add(c);
    }
    near.sort(Comparator.comparing(Card::stayUntil).reversed());
    List<Card> out = new ArrayList<>(near.stream().limit(2).toList());
    out.addAll(home.stream().limit(3 - out.size()).toList());
    if (out.size() < 3) near.stream().skip(2).limit(3 - out.size()).forEach(out::add);
    if (e.endedAt != null) for (Card c : out) seats.act(e, nowT, "exposure", c.storeId(), device);
    queued.sort(Comparator.comparingInt(QueueCard::waitMin));
    return new Result(Util.hhmm(now), Util.hhmm(lastTrain), dest.name, dest.line, e.endedAt != null,
        out, queued.stream().limit(2).toList());
  }

  private static double round(double v) {
    return Math.round(v * 10) / 10.0;
  }
}
