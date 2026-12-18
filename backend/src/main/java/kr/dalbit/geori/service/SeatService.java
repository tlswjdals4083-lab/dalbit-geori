package kr.dalbit.geori.service;

import java.time.LocalDateTime;
import java.util.List;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 좌석 장부(F-S05). 남은 테이블 = 상인이 알린 빈 테이블 - 살아 있는 홀드 - 살아 있는 대기 제안. 홀드와 방문은
 * store_event_status 행을 잠근 채 처리해서 좌석보다 많이 내주지 않는다.
 */
@Service
public class SeatService {
  public static final int HOLD_MIN = 10;
  public static final int OFFER_MIN = 5;
  public static final int MIN_PER_TEAM = 10;
  /** 행사가 끝난 뒤 미리 맡은 손님이 "출발할게요"를 눌러야 하는 시간(분) */
  public static final int CONFIRM_MIN = 5;
  public static final int HOLD_MAX = 30;
  /** 맡아 두고 시간 안에 오지 않은 자리가 이만큼이면 그 행사에서는 더 맡지 못한다(테이블을 묶어 두는 남용 방지) */
  public static final int NO_SHOW_LIMIT = 2;

  /** 행사장에서 이 가게까지 걷는 시간(분): 직선 거리에 골목 굽이 1.3배, 분당 67m */
  public static int walkFromVenue(Event e, Store s) {
    double m = kr.dalbit.geori.common.Util.meters(e.venueLat, e.venueLng, s.lat, s.lng);
    return Math.max(1, (int) Math.ceil(m * 1.3 / 67));
  }

  /** 자리 맡는 시간: 걸어가는 시간 + 5분 여유, 최소 10분 최대 30분. 10분인데 걸어서 19분인 일을 막는다. */
  public static int holdMinutes(Event e, Store s) {
    return Math.max(HOLD_MIN, Math.min(HOLD_MAX, walkFromVenue(e, s) + 5));
  }
  static final List<String> ACTIVE_QUEUE = List.of("waiting", "offered");

  private final StoreDayRepo days;
  private final HoldRepo holds;
  private final QueueRepo queue;
  private final StoreRepo stores;
  private final ActivityRepo acts;
  private final ConsentService consents;
  private final PushService push;
  private final BookingRepo bookings;

  public SeatService(StoreDayRepo days, HoldRepo holds, QueueRepo queue, StoreRepo stores,
      ActivityRepo acts, ConsentService consents, PushService push, BookingRepo bookings) {
    this.bookings = bookings;
    this.push = push;
    this.days = days;
    this.holds = holds;
    this.queue = queue;
    this.stores = stores;
    this.acts = acts;
    this.consents = consents;
  }

  public long activeHolds(Event e, Long storeId, LocalDateTime now) {
    return holds.countByEventIdAndStoreIdAndStatusAndExpiresAtAfter(e.id, storeId, "held", now);
  }

  /** 미리 예약한 시각이 지나고도 자리를 비워 두는 시간(분). 지나면 안 온 것으로 보고 자리를 푼다 */
  static final int BOOKING_GRACE_MIN = 20;

  /** 미리 예약이 아직 자리를 차지하는가: 취소·방문 전이고 예약 시각 + 20분이 안 지남 */
  static boolean keepsTable(Booking b, int nowMin) {
    return b.cancelledAt == null && b.visitedAt == null && nowMin < b.bookAtMin + BOOKING_GRACE_MIN;
  }

  /** 행사 날 미리 예약한 손님 몫으로 비워 둘 테이블 */
  public long activeBookings(Event e, Long storeId, LocalDateTime now) {
    int m = EventService.minutes(e, now);
    return bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, storeId).stream().filter(b -> keepsTable(b, m)).count();
  }

  /** 방문 확인 뒤 테이블에 머문다고 보는 시간(분). 지나면 자동으로 빈 테이블로 돌린다 */
  public static final int STAY_MIN = 90;

  /** 손님이 나간 테이블 하나를 다시 빈 테이블로(가게 테이블 수를 넘지 않게) */
  public void freeOne(StoreDay d) {
    int max = stores.findById(d.storeId).map(s -> s.tableCount).orElse(d.freeTables + 1);
    d.freeTables = Math.min(max, d.freeTables + 1);
  }

  public int available(Event e, StoreDay d, LocalDateTime now) {
    if (paused(d, now)) return 0; // 꽉 참: 새 자리는 안 받지만 목록에는 남고 줄은 설 수 있다
    long offers = queue.countByEventIdAndStoreIdAndStatusAndOfferExpiresAtAfter(e.id, d.storeId, "offered", now);
    return (int) Math.max(0, d.freeTables - activeHolds(e, d.storeId, now) - activeBookings(e, d.storeId, now) - offers);
  }

  /**
   * 손님이 지금 실제로 맡을 수 있는 자리. 행사가 끝난 뒤에는 남은 테이블 그대로, 행사 중에는 미리 맡기 한도 안에서만
   * (한도가 차면 0 → 목록에 "대기"로 보이고 줄을 설 수 있다. 아니면 맡지도 줄 서지도 못하는 가게가 생긴다).
   */
  public int bookable(Event e, StoreDay d, LocalDateTime now) {
    int a = available(e, d, now);
    if (e.endedAt != null) return a;
    long offers = queue.countByEventIdAndStoreIdAndStatusAndOfferExpiresAtAfter(e.id, d.storeId, "offered", now);
    return (int) Math.max(0, Math.min(a, preHoldMax(d) - activePreHolds(e, d.storeId, now) - offers));
  }

  /** 손님을 받는 중인가: 참여 중, 오늘 받는다고 응답. 꽉 참(paused)이어도 열려 있다(빈자리만 0). */
  public static boolean open(Store s, StoreDay d, LocalDateTime now) {
    return s.active && "verified".equals(s.verifyStatus) && d != null && "accept".equals(d.reply);
  }

  /** 사장님이 "지금 꽉 찼어요"를 눌러 둔 동안. */
  public static boolean paused(StoreDay d, LocalDateTime now) {
    return d.pausedUntil != null && d.pausedUntil.isAfter(now);
  }

  /** 행사 중 미리 맡기를 받을 수 있는 테이블 수: 사장님이 정한 값, 안 정했으면 빈 테이블의 절반(최소 1). */
  public static int preHoldMax(StoreDay d) {
    if (d.freeTables <= 0) return 0;
    return d.preHoldMax >= 0 ? Math.min(d.preHoldMax, d.freeTables) : Math.max(1, d.freeTables / 2);
  }

  public long activePreHolds(Event e, Long storeId, LocalDateTime now) {
    return holds.countByEventIdAndStoreIdAndStatusAndPreHoldTrueAndExpiresAtAfter(e.id, storeId, "held", now);
  }

  public int waitingCount(Event e, Long storeId) {
    return queue.findByEventIdAndStoreIdAndStatusOrderByIdAsc(e.id, storeId, "waiting").size();
  }

  public void act(Event e, LocalDateTime now, String type, Long storeId, String deviceId) {
    Activity a = new Activity();
    a.eventId = e.id;
    a.at = now;
    a.type = type;
    a.storeId = storeId;
    a.deviceId = deviceId;
    acts.save(a);
  }

  private void requireNoActiveHold(Event e, String device, LocalDateTime now) {
    holds.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, device)
        .filter(h -> "held".equals(h.status) && h.expiresAt.isAfter(now))
        .ifPresent(h -> { throw ApiException.conflict("HOLD_EXISTS", "이미 맡아 둔 자리가 있어요"); });
  }

  /** 자리를 잡았으면 다른 가게 줄은 비운다(두 곳을 동시에 잡지 않게). */
  private void leaveOtherQueues(Event e, String device) {
    queue.findFirstByEventIdAndDeviceIdAndStatusInOrderByIdDesc(e.id, device, ACTIVE_QUEUE)
        .ifPresent(q -> q.status = "left");
  }

  private Store store(Long id) {
    return stores.findById(id).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
  }

  @Transactional
  public Hold createHold(Event e, String device, Long storeId, int partySize) {
    return createHold(e, device, storeId, partySize, false);
  }

  /** replace=true면 다른 가게에 맡아 둔 자리를 취소하고 새로 맡는다. 새 자리를 못 맡으면 트랜잭션이 되돌려 이전 자리도 그대로 남는다. */
  @Transactional
  public Hold createHold(Event e, String device, Long storeId, int partySize, boolean replace) {
    consents.requireCitizen(device);
    LocalDateTime now = EventService.now(e);
    boolean pre = e.endedAt == null;
    if (pre && holds.existsByEventIdAndDeviceIdAndPreHoldTrueAndStatus(e.id, device, "expired"))
      throw ApiException.conflict("PREHOLD_BLOCKED", "출발 확인을 안 한 적이 있어서 오늘은 미리 맡을 수 없어요. 행사가 끝나면 맡아 주세요");
    if (holds.countByEventIdAndDeviceIdAndStatus(e.id, device, "expired") >= NO_SHOW_LIMIT)
      throw ApiException.conflict("HOLD_BLOCKED", "맡아 두고 오지 않은 자리가 " + NO_SHOW_LIMIT + "번 있어서 오늘은 자리를 맡을 수 없어요. 줄 서기는 할 수 있어요");
    if (partySize < 1 || partySize > 8) throw ApiException.bad("BAD_PARTY_SIZE", "인원은 1~8명이에요");
    Store s = store(storeId);
    StoreDay d = days.lock(e.id, storeId).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "오늘 참여하지 않는 가게예요"));
    // 잠근 뒤에 봐야 두 번 눌러도 하나만 생긴다
    holds.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, device)
        .filter(h -> "held".equals(h.status) && h.expiresAt.isAfter(now))
        .ifPresent(old -> {
          if (old.storeId.equals(storeId)) throw ApiException.conflict("HOLD_EXISTS", "이미 이 가게에 맡아 둔 자리가 있어요");
          if (!replace) throw ApiException.conflict("HOLD_ELSEWHERE", "이미 " + store(old.storeId).name + "에 맡아 둔 자리가 있어요");
          old.status = "cancelled";
          act(e, now, "hold_replaced", old.storeId, device);
        });
    if (!open(s, d, now)) throw ApiException.conflict("STORE_NOT_ACCEPTING", "지금은 손님을 받지 않아요");
    if (available(e, d, now) <= 0) {
      act(e, now, "hold_rejected", storeId, device);
      throw ApiException.conflict("NO_TABLE", "방금 자리가 모두 찼어요");
    }
    if (pre && activePreHolds(e, storeId, now) >= preHoldMax(d))
      throw ApiException.conflict("PREHOLD_FULL", "미리 맡을 수 있는 자리가 다 찼어요. 행사가 끝나면 남은 자리를 맡을 수 있어요");
    Hold h = new Hold();
    h.eventId = e.id;
    h.storeId = storeId;
    h.deviceId = device;
    h.partySize = partySize;
    h.status = "held";
    h.createdAt = now;
    h.preHold = pre;
    // 미리 맡은 자리는 행사가 끝날 때까지 유지, 끝나면 출발 확인 시간이 붙는다(tick)
    h.expiresAt = pre ? now.plusDays(1) : now.plusMinutes(holdMinutes(e, s));
    holds.save(h);
    leaveOtherQueues(e, device);
    act(e, now, pre ? "prehold" : "hold", storeId, device);
    push.notifyStore(storeId, "자리 맡은 손님 " + partySize + "명",
        pre ? "행사가 끝나면 출발해요" : holdMinutes(e, s) + "분 안에 도착해요");
    return h;
  }

  /** 미리 맡은 손님의 "출발할게요": 이때부터 걷는 시간 + 5분 안에 도착. 행사 중에 먼저 나와도 누를 수 있다. */
  @Transactional
  public Hold depart(Event e, String device, Long holdId) {
    LocalDateTime now = EventService.now(e);
    Hold h = holds.findById(holdId).filter(x -> x.deviceId.equals(device))
        .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "맡아 둔 자리를 찾을 수 없어요"));
    if (!h.preHold || h.departedAt != null) return h;
    if (!"held".equals(h.status) || !h.expiresAt.isAfter(now)) throw new ApiException(org.springframework.http.HttpStatus.GONE, "HOLD_EXPIRED", "출발 확인 시간이 지나 자리가 풀렸어요");
    h.departedAt = now;
    h.expiresAt = now.plusMinutes(holdMinutes(e, store(h.storeId)));
    act(e, now, "depart", h.storeId, device);
    return h;
  }

  @Transactional
  public Hold visit(Event e, String device, Long holdId, String qrCode) {
    LocalDateTime now = EventService.now(e);
    Hold h = holds.lock(holdId).filter(x -> x.deviceId.equals(device))
        .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "맡아 둔 자리를 찾을 수 없어요"));
    Store s = store(h.storeId);
    if (!s.qrCode.equals(qrCode)) throw ApiException.bad("QR_MISMATCH", "이 가게의 QR이 아니에요");
    if ("visited".equals(h.status)) return h; // 같은 QR을 또 찍음: 이미 확인됨
    if (!"held".equals(h.status) || !h.expiresAt.isAfter(now)) throw new ApiException(org.springframework.http.HttpStatus.GONE, "HOLD_EXPIRED", "자리 맡기 시간이 지났어요");
    StoreDay d = days.lock(e.id, h.storeId).orElseThrow();
    h.status = "visited";
    h.visitedAt = now;
    d.freeTables = Math.max(0, d.freeTables - 1);
    act(e, now, "visit", h.storeId, device);
    return h;
  }

  @Transactional
  public void cancelHold(Event e, String device, Long holdId) {
    Hold h = holds.findById(holdId).filter(x -> x.deviceId.equals(device))
        .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "맡아 둔 자리를 찾을 수 없어요"));
    if ("held".equals(h.status)) h.status = "cancelled";
  }

  @Transactional
  public QueueEntry joinQueue(Event e, String device, Long storeId, int partySize) {
    consents.requireCitizen(device);
    LocalDateTime now = EventService.now(e);
    Store s = store(storeId);
    StoreDay d = days.lock(e.id, storeId).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "오늘 참여하지 않는 가게예요"));
    queue.findFirstByEventIdAndDeviceIdAndStatusInOrderByIdDesc(e.id, device, ACTIVE_QUEUE)
        .ifPresent(q -> { throw ApiException.conflict("QUEUE_EXISTS", "이미 다른 가게 줄에 서 있어요"); });
    if (!open(s, d, now) || !d.queueOpen) throw ApiException.conflict("QUEUE_CLOSED", "지금은 대기를 받지 않아요");
    if (partySize < 1 || partySize > 8) throw ApiException.bad("BAD_PARTY_SIZE", "인원은 1~8명이에요");
    requireNoActiveHold(e, device, now);
    if (bookable(e, d, now) > 0) throw ApiException.conflict("TABLE_AVAILABLE", "빈 자리가 있어요. 바로 자리를 맡으세요");
    QueueEntry q = new QueueEntry();
    q.eventId = e.id;
    q.storeId = storeId;
    q.deviceId = device;
    q.partySize = partySize;
    q.status = "waiting";
    q.createdAt = now;
    queue.save(q);
    act(e, now, "queue", storeId, device);
    push.notifyStore(storeId, "줄 선 손님 " + partySize + "명", "지금 " + waitingCount(e, storeId) + "팀이 기다려요. 자리가 나면 앱이 차례대로 불러요");
    return q;
  }

  /** 내 차례 제안을 수락하면 10분 홀드로 바뀐다. */
  @Transactional
  public Hold acceptOffer(Event e, String device, Long queueId) {
    LocalDateTime now = EventService.now(e);
    QueueEntry q = queue.findById(queueId).filter(x -> x.deviceId.equals(device))
        .orElseThrow(() -> ApiException.notFound("QUEUE_NOT_FOUND", "대기 기록을 찾을 수 없어요"));
    if (!"offered".equals(q.status) || !q.offerExpiresAt.isAfter(now)) throw new ApiException(org.springframework.http.HttpStatus.GONE, "OFFER_EXPIRED", "수락 시간이 지났어요");
    requireNoActiveHold(e, device, now);
    days.lock(e.id, q.storeId);
    q.status = "accepted";
    boolean pre = e.endedAt == null; // 행사 중에 수락: 미리 맡은 자리(행사 끝나고 출발 확인)
    Hold h = new Hold();
    h.eventId = e.id;
    h.storeId = q.storeId;
    h.deviceId = device;
    h.partySize = q.partySize;
    h.status = "held";
    h.createdAt = now;
    h.preHold = pre;
    h.expiresAt = pre ? now.plusDays(1) : now.plusMinutes(holdMinutes(e, store(q.storeId)));
    holds.save(h);
    act(e, now, "hold", q.storeId, device);
    push.notifyStore(q.storeId, "줄 선 손님이 자리를 맡았어요", q.partySize + "명, " + (pre ? "행사가 끝나면 출발해요" : holdMinutes(e, store(q.storeId)) + "분 안에 도착해요"));
    return h;
  }

  @Transactional
  public void leaveQueue(Event e, String device, Long queueId) {
    QueueEntry q = queue.findById(queueId).filter(x -> x.deviceId.equals(device))
        .orElseThrow(() -> ApiException.notFound("QUEUE_NOT_FOUND", "대기 기록을 찾을 수 없어요"));
    if (ACTIVE_QUEUE.contains(q.status)) q.status = "left";
  }

  /** EventService.tick 안에서(트랜잭션 안) 부른다. */
  void tick(Event e, LocalDateTime now) {
    if (e.endedAt != null) {
      for (Hold h : holds.findByEventIdAndStatusAndPreHoldTrueAndConfirmByIsNullAndDepartedAtIsNull(e.id, "held")) { // 이미 출발한 자리는 그대로
        h.confirmBy = e.endedAt.plusMinutes(CONFIRM_MIN);
        if (h.confirmBy.isBefore(now)) h.confirmBy = now.plusMinutes(1); // 늦게 감지된 경우 최소 1분
        h.expiresAt = h.confirmBy;
      }
      holds.flush();
    }
    for (Hold h : holds.findByEventIdAndStatusAndExpiresAtLessThanEqual(e.id, "held", now)) {
      h.status = "expired";
      act(e, now, h.preHold && h.departedAt == null ? "no_show" : "hold_expired", h.storeId, h.deviceId);
    }
    // 사장님이 "나갔어요"를 깜빡해도 머무는 시간이 지나면 테이블을 돌려준다(그래야 줄 선 손님이 불린다)
    for (Hold h : holds.findByEventIdAndStatusAndLeftAtIsNullAndVisitedAtLessThanEqual(e.id, "visited", now.minusMinutes(STAY_MIN))) {
      StoreDay d = days.lock(e.id, h.storeId).orElse(null); // 가게 행을 먼저 잠가 "나갔어요"와 겹쳐도 한 번만
      if (d != null && holds.markLeft(h.id, now) == 1) freeOne(d);
    }
    for (QueueEntry q : queue.findByEventIdAndStatusAndOfferExpiresAtLessThanEqual(e.id, "offered", now)) {
      q.status = "expired";
    }
    // 자리가 비면 행사 중이든 끝난 뒤든 줄 맨 앞 손님부터 부른다(행사 중에 수락하면 미리 맡은 자리가 된다)
    for (QueueEntry first : queue.findByEventIdAndStatus(e.id, "waiting")) {
      StoreDay d = days.findByEventIdAndStoreId(e.id, first.storeId).orElse(null);
      Store s = stores.findById(first.storeId).orElse(null);
      if (d == null || s == null || !open(s, d, now)) continue;
      List<QueueEntry> line = queue.findByEventIdAndStoreIdAndStatusOrderByIdAsc(e.id, first.storeId, "waiting");
      if (line.isEmpty() || line.get(0).id.longValue() != first.id) continue; // 줄 맨 앞만
      if (bookable(e, d, now) > 0) {
        first.status = "offered";
        first.offerExpiresAt = now.plusMinutes(OFFER_MIN);
        queue.flush();
        push.notifyDevice(e.id, first.deviceId, "내 차례예요", s.name + " 자리가 났어요. " + OFFER_MIN + "분 안에 수락해 주세요", "/queue");
      }
    }
  }
}
