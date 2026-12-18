package kr.dalbit.geori.api;

import java.time.LocalDateTime;
import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.service.ConsentService;
import kr.dalbit.geori.service.EventService;
import kr.dalbit.geori.service.SeatService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 행사 전 미리 예약: 예정 행사를 고르면 행사장 주변·집 가는 길 식당을 앱에서 바로 예약한다.
 * 사장님이 정한 팀 수 안에서 바로 확정되고, 사장님 화면에 예약 손님이 보인다. 행사 날에는 예약한 만큼 빈자리에서 빼 두고
 * 가게 QR로 방문을 확인한다(미리 예약 → 실제 방문이 지표로 남는다).
 */
@RestController
@RequestMapping("/api/v1")
public class PreBookApi {
  private final EventService events;
  private final StoreRepo stores;
  private final BookingRepo bookings;
  private final StoreDayRepo days;
  private final TripRepo trips;
  private final StationRepo stations;
  private final ConsentService consents;
  private final AdminApi admin;
  private final MerchantApi merchant;
  private final SeatService seats;

  public PreBookApi(EventService events, StoreRepo stores, BookingRepo bookings, StoreDayRepo days, TripRepo trips,
      StationRepo stations, ConsentService consents, AdminApi admin, MerchantApi merchant, SeatService seats) {
    this.seats = seats;
    this.events = events;
    this.stores = stores;
    this.bookings = bookings;
    this.days = days;
    this.merchant = merchant;
    this.trips = trips;
    this.stations = stations;
    this.consents = consents;
    this.admin = admin;
  }

  /** 추천 예약 시각: 행사 종료 + 가게까지 가는 시간 + 5분, 10분 단위로 올림. stopIndex는 집 가는 길 몇 번째 역(행사장 주변이면 -1) */
  static int bookAtMin(Event e, Store s, int stopIndex) {
    int end = e.scheduledEnd == null ? 22 * 60 : EventService.minutes(e, e.scheduledEnd);
    // shortcut: 집 가는 길은 타는 데 10분 + 역마다 3분으로 어림, 노선별 실제 소요 시간이 생기면 그걸로
    int travel = stopIndex < 0 ? SeatService.walkFromVenue(e, s) : 10 + (stopIndex + 1) * 3 + s.walkMin;
    return (int) Math.ceil((end + travel + 5) / 10.0) * 10;
  }

  /** 예약 받는 마지막 시각: 라스트오더 30분 전과 사장님이 정한 끝 시각 중 이른 것 */
  static int until(Store s) {
    return Math.min(s.lastOrderMin - 30, s.preBookUntil == null ? Integer.MAX_VALUE : s.preBookUntil);
  }

  /** 고를 수 있는 시각: 추천 시각(사장님이 정한 시작보다 이르면 시작 시각)부터 30분마다 네 번, 받는 시간대 안에서만 */
  static List<Integer> slots(int rec, Store s) {
    int from = s.preBookFrom == null ? rec : Math.max(rec, s.preBookFrom);
    return java.util.stream.IntStream.range(0, 4).map(i -> from + i * 30).filter(t -> t <= until(s)).boxed().toList();
  }

  /** 이 가게가 행사마다 받는 미리 예약 팀 수(안 정했으면 0 = 안 받음) */
  static int teams(Store s) {
    return s.preBookTeams == null ? 0 : s.preBookTeams;
  }

  public record BookReq(String bookAt, Integer partySize) {}

  /** 앱에서 바로 예약(확정). 같은 가게에 다시 보내면 시각·인원을 고친다 */
  @PutMapping("/events/{eventId}/prebook/{storeId}")
  @Transactional
  public Map<String, Object> book(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @PathVariable Long storeId,
      @RequestBody BookReq req) {
    String d = CitizenApi.device(dev);
    consents.requireCitizen(d);
    Event e = events.get(eventId);
    if (!"upcoming".equals(EventsApi.phase(e))) throw ApiException.conflict("NOT_UPCOMING", "미리 예약은 행사 전날까지예요. 행사 날에는 자리 맡기를 써 주세요");
    stores.lock(storeId); // 남은 팀 수를 세기 전에 잠가서 마지막 자리를 두 팀이 가져가지 않게
    Store s = store(storeId);
    int party = req == null || req.partySize() == null ? 2 : req.partySize();
    if (party < 1 || party > 8) throw ApiException.bad("BAD_PARTY_SIZE", "인원은 1~8명이에요");
    int at = MerchantApi.parseHhmm(req == null ? null : req.bookAt());
    int end = e.scheduledEnd == null ? 0 : EventService.minutes(e, e.scheduledEnd);
    if (at < end || at > s.lastOrderMin - 30) throw ApiException.bad("BAD_BOOK_TIME", "행사가 끝난 뒤부터 라스트오더 30분 전까지 예약할 수 있어요");
    if ((s.preBookFrom != null && at < s.preBookFrom) || at > until(s))
      throw ApiException.bad("BAD_BOOK_TIME", "이 가게는 " + Util.hhmm(s.preBookFrom == null ? end : s.preBookFrom) + "~" + Util.hhmm(until(s)) + "에만 미리 예약을 받아요");
    for (Booking o : bookings.findByEventIdAndDeviceIdOrderByBookAtMinAsc(e.id, d))
      if (!o.storeId.equals(s.id) && o.cancelledAt == null)
        throw ApiException.conflict("BOOKING_ELSEWHERE", "이 행사에는 이미 " + stores.findById(o.storeId).map(x -> x.name).orElse("다른 가게") + " 예약이 있어요. 취소한 뒤 예약해 주세요");
    Booking b = bookings.findByEventIdAndStoreIdAndDeviceId(e.id, s.id, d).orElseGet(Booking::new);
    if (b.cancelledAt != null) throw ApiException.conflict("CANCELLED_BY_STORE", "가게 사정으로 취소된 예약이에요. 다른 가게를 골라 주세요");
    if (b.id == null) {
      if (teams(s) == 0) throw ApiException.conflict("PREBOOK_OFF", "이 가게는 미리 예약을 받지 않아요");
      if (bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, s.id).size() >= teams(s))
        throw ApiException.conflict("PREBOOK_FULL", "방금 미리 예약이 다 찼어요. 다른 가게를 골라 주세요");
      b.eventId = e.id;
      b.storeId = s.id;
      b.deviceId = d;
      b.source = "app";
      b.createdAt = LocalDateTime.now();
    }
    b.bookAtMin = at;
    b.partySize = party;
    bookings.save(b);
    return dto(b, s);
  }

  /** 손님이 취소: 자리가 바로 다른 손님에게 돌아간다. 방문했거나 가게가 취소한 기록은 남긴다 */
  @DeleteMapping("/events/{eventId}/prebook/{storeId}")
  @Transactional
  public Map<String, Object> cancel(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @PathVariable Long storeId) {
    String d = CitizenApi.device(dev);
    bookings.findByEventIdAndStoreIdAndDeviceId(eventId, storeId, d)
        .filter(b -> b.visitedAt == null && b.cancelledAt == null).ifPresent(bookings::delete);
    return Map.of("ok", true);
  }

  /** 사장님: 끝나지 않은 행사의 미리 예약 손님(행사 날짜·시각 순) */
  @GetMapping("/merchant/prebook")
  public List<Map<String, Object>> forStore(@RequestHeader("X-Merchant-Token") String token) {
    Store s = merchant.auth(token, true);
    Map<Long, Event> open = new HashMap<>();
    events.all().stream().filter(e -> !"ended".equals(EventsApi.phase(e))).forEach(e -> open.put(e.id, e));
    return bookings.findByStoreIdOrderByBookAtMinAsc(s.id).stream().filter(b -> b.cancelledAt == null && open.containsKey(b.eventId))
        .sorted(Comparator.comparing((Booking b) -> open.get(b.eventId).serviceDate)).map(b -> {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("bookingId", b.id);
          m.put("eventId", b.eventId);
          m.put("eventName", open.get(b.eventId).name);
          m.put("date", open.get(b.eventId).serviceDate.toString());
          m.put("bookAt", Util.hhmm(b.bookAtMin));
          m.put("partySize", b.partySize);
          m.put("visited", b.visitedAt != null);
          return m;
        }).toList();
  }

  /** 사장님: 가게 사정으로 예약 취소. 손님 화면에는 "가게 사정으로 취소됐어요"로 보인다 */
  @DeleteMapping("/merchant/prebook/{bookingId}")
  @Transactional
  public Map<String, Object> cancelByStore(@RequestHeader("X-Merchant-Token") String token, @PathVariable Long bookingId) {
    Store s = merchant.auth(token, true);
    Booking b = bookings.findById(bookingId).filter(x -> x.storeId.equals(s.id))
        .orElseThrow(() -> ApiException.notFound("BOOKING_NOT_FOUND", "예약을 찾을 수 없어요"));
    if (b.visitedAt != null) throw ApiException.conflict("ALREADY_VISITED", "이미 다녀간 손님이에요");
    if (b.cancelledAt == null) b.cancelledAt = LocalDateTime.now();
    return Map.of("ok", true);
  }

  @GetMapping("/events/{eventId}/prebook/me")
  public List<Map<String, Object>> mine(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    String d = CitizenApi.device(dev);
    List<Map<String, Object>> out = new ArrayList<>();
    for (Booking b : bookings.findByEventIdAndDeviceIdOrderByBookAtMinAsc(eventId, d))
      stores.findById(b.storeId).ifPresent(s -> out.add(dto(b, s)));
    return out;
  }

  public record VisitReq(String qrCode) {}

  /** 행사 날 가게 QR로 방문 확인(미리 예약 → 실제 방문) */
  @PostMapping("/events/{eventId}/prebook/{storeId}/visit")
  @Transactional
  public Map<String, Object> visit(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @PathVariable Long storeId,
      @RequestBody VisitReq req) {
    String d = CitizenApi.device(dev);
    Event e = events.get(eventId);
    if ("upcoming".equals(EventsApi.phase(e))) throw ApiException.conflict("NOT_EVENT_DAY", "방문 확인은 행사 날 가게에서 해요");
    stores.lock(storeId); // 예약을 읽기 전에 잠가서, QR이 두 번 들어와도 방문을 한 번만 센다
    Booking b = bookings.findByEventIdAndStoreIdAndDeviceId(e.id, storeId, d)
        .orElseThrow(() -> ApiException.notFound("BOOKING_NOT_FOUND", "이 가게 예약 기록이 없어요"));
    Store s = store(storeId);
    if (s.qrCode == null || req == null || !s.qrCode.equals(req.qrCode())) throw ApiException.bad("QR_MISMATCH", "이 가게의 QR이 아니에요");
    if (b.cancelledAt != null) throw ApiException.conflict("CANCELLED_BY_STORE", "가게 사정으로 취소된 예약이에요");
    if (b.visitedAt == null) {
      b.visitedAt = LocalDateTime.now();
      seats.act(e, EventService.now(e), "visit", s.id, d);
      days.lock(e.id, s.id).ifPresent(x -> x.freeTables = Math.max(0, x.freeTables - 1)); // 자리 맡기 방문과 같게
    }
    bookings.save(b);
    return dto(b, s);
  }

  /** 행정: 미리 예약 지표. 집 방향 분포는 역별 통계에 동의한 손님만 센다 */
  @GetMapping("/admin/events/{eventId}/prebook")
  public Map<String, Object> stats(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    admin.view(auth);
    Event e = events.get(eventId);
    List<Booking> rows = bookings.findByEventId(e.id);
    List<Booking> all = rows.stream().filter(b -> b.cancelledAt == null).toList();
    long visited = all.stream().filter(b -> b.visitedAt != null).count();
    Map<String, Integer> dest = new TreeMap<>();
    Map<String, Boolean> statsDoc = Map.of("citizen_station_stats", true);
    all.stream().map(b -> b.deviceId).distinct().filter(dv -> consents.hasRequired("device", dv, statsDoc))
        .forEach(dv -> trips.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, dv)
            .flatMap(t -> stations.findById(t.destStationId)).ifPresent(st -> dest.merge(st.name, 1, Integer::sum)));
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("phase", EventsApi.phase(e));
    m.put("cancelledByStore", rows.size() - all.size());
    m.put("bookings", all.size());
    m.put("people", all.stream().mapToInt(b -> b.partySize).sum());
    m.put("visited", visited);
    m.put("visitRate", all.isEmpty() ? 0 : Math.round(visited * 100.0 / all.size()));
    m.put("destinations", dest);
    return m;
  }

  Store store(Long id) {
    return stores.findById(id == null ? -1 : id).filter(x -> x.active && "verified".equals(x.verifyStatus))
        .orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
  }

  static Map<String, Object> dto(Booking b, Store s) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("storeId", s.id);
    m.put("bookingId", b.id);
    m.put("name", s.name);
    m.put("bookAt", Util.hhmm(b.bookAtMin));
    m.put("partySize", b.partySize);
    m.put("visited", b.visitedAt != null);
    m.put("cancelled", b.cancelledAt != null);
    return m;
  }
}
