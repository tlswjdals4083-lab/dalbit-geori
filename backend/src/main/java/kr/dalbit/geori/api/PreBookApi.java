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
 * 행사 전 미리 예약: 예정 행사를 고르면 행사장 주변·집 가는 길 식당의 예약 페이지(네이버 예약·캐치테이블)나 전화로 보낸다.
 * 예약 자체는 그 페이지에서 하고, 손님이 "예약했어요"를 누르면 여기 남긴다. 행사 날 가게 QR로 방문을 확인하면
 * "미리 예약 → 실제 방문"이 PoC 지표로 남는다. 나중에 예약 플랫폼 연계(source)와 앱 안 자체 예약으로 넓힌다.
 */
@RestController
@RequestMapping("/api/v1")
public class PreBookApi {
  private final EventService events;
  private final StoreRepo stores;
  private final BookingRepo bookings;
  private final ActivityRepo acts;
  private final TripRepo trips;
  private final StationRepo stations;
  private final ConsentService consents;
  private final AdminApi admin;

  public PreBookApi(EventService events, StoreRepo stores, BookingRepo bookings, ActivityRepo acts, TripRepo trips,
      StationRepo stations, ConsentService consents, AdminApi admin) {
    this.events = events;
    this.stores = stores;
    this.bookings = bookings;
    this.acts = acts;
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

  public record ClickReq(Long storeId, String kind) {}

  /** 예약하기·전화 예약을 누른 기록(예약 의향 지표) */
  @PostMapping("/events/{eventId}/prebook/click")
  public Map<String, Object> click(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @RequestBody ClickReq req) {
    String d = CitizenApi.device(dev);
    Event e = events.get(eventId);
    if (req == null || !List.of("link", "phone").contains(req.kind())) throw ApiException.bad("BAD_KIND", "link 또는 phone이에요");
    Store s = store(req.storeId());
    Activity a = new Activity();
    a.eventId = e.id;
    a.storeId = s.id;
    a.deviceId = d;
    a.type = "prebook_" + req.kind();
    a.at = LocalDateTime.now();
    acts.save(a);
    return Map.of("ok", true);
  }

  public record BookReq(String bookAt, Integer partySize) {}

  /** "예약했어요": 예약 페이지에서 예약한 시각·인원을 남긴다(같은 가게는 고쳐 쓰기) */
  @PutMapping("/events/{eventId}/prebook/{storeId}")
  @Transactional
  public Map<String, Object> book(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @PathVariable Long storeId,
      @RequestBody BookReq req) {
    String d = CitizenApi.device(dev);
    consents.requireCitizen(d);
    Event e = events.get(eventId);
    if (e.endedAt != null) throw ApiException.conflict("EVENT_ENDED", "끝난 행사는 예약을 남길 수 없어요");
    Store s = store(storeId);
    int party = req == null || req.partySize() == null ? 2 : req.partySize();
    if (party < 1 || party > 20) throw ApiException.bad("BAD_PARTY", "인원은 1~20명이에요");
    int at = MerchantApi.parseHhmm(req == null ? null : req.bookAt());
    Booking b = bookings.findByEventIdAndStoreIdAndDeviceId(e.id, s.id, d).orElseGet(Booking::new);
    if (b.id == null) {
      b.eventId = e.id;
      b.storeId = s.id;
      b.deviceId = d;
      b.source = "self";
      b.createdAt = LocalDateTime.now();
    }
    b.bookAtMin = at;
    b.partySize = party;
    bookings.save(b);
    return dto(b, s);
  }

  @DeleteMapping("/events/{eventId}/prebook/{storeId}")
  @Transactional
  public Map<String, Object> cancel(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @PathVariable Long storeId) {
    String d = CitizenApi.device(dev);
    bookings.findByEventIdAndStoreIdAndDeviceId(eventId, storeId, d).ifPresent(bookings::delete);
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
    Booking b = bookings.findByEventIdAndStoreIdAndDeviceId(e.id, storeId, d)
        .orElseThrow(() -> ApiException.notFound("BOOKING_NOT_FOUND", "이 가게 예약 기록이 없어요"));
    Store s = store(storeId);
    if (s.qrCode == null || req == null || !s.qrCode.equals(req.qrCode())) throw ApiException.bad("QR_MISMATCH", "이 가게의 QR이 아니에요");
    if (b.visitedAt == null) b.visitedAt = LocalDateTime.now();
    bookings.save(b);
    return dto(b, s);
  }

  /** 행정: 미리 예약 지표. 집 방향 분포는 역별 통계에 동의한 손님만 센다 */
  @GetMapping("/admin/events/{eventId}/prebook")
  public Map<String, Object> stats(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    admin.auth(auth);
    Event e = events.get(eventId);
    List<Booking> all = bookings.findByEventId(e.id);
    long visited = all.stream().filter(b -> b.visitedAt != null).count();
    Map<String, Integer> dest = new TreeMap<>();
    Map<String, Boolean> statsDoc = Map.of("citizen_station_stats", true);
    all.stream().map(b -> b.deviceId).distinct().filter(dv -> consents.hasRequired("device", dv, statsDoc))
        .forEach(dv -> trips.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, dv)
            .flatMap(t -> stations.findById(t.destStationId)).ifPresent(st -> dest.merge(st.name, 1, Integer::sum)));
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("phase", EventsApi.phase(e));
    m.put("linkClicks", acts.countByEventIdAndType(e.id, "prebook_link"));
    m.put("phoneClicks", acts.countByEventIdAndType(e.id, "prebook_phone"));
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
    m.put("name", s.name);
    m.put("bookAt", Util.hhmm(b.bookAtMin));
    m.put("partySize", b.partySize);
    m.put("source", b.source);
    m.put("visited", b.visitedAt != null);
    m.put("reserveUrl", s.reserveUrl);
    m.put("reservePhone", s.contactPhone);
    return m;
  }
}
