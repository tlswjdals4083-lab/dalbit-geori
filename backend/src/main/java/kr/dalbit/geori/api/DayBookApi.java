package kr.dalbit.geori.api;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.service.ConsentService;
import kr.dalbit.geori.service.EventService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 평소 날 예약: 행사가 없는 날에도 가게 화면에서 날짜를 골라 예약한다(오늘부터 2주).
 * 하루 받는 팀 수는 사장님이 정한 미리 예약 팀 수, 시각은 사장님이 정한 받는 시간대(안 정했으면 18시부터 라스트오더 30분 전까지).
 * 그날 행사 미리 예약이 있으면 같은 팀 수 안에서 함께 센다. 알림은 보내지 않는다.
 */
@RestController
@RequestMapping("/api/v1")
public class DayBookApi {
  static final int DAYS = 14, DEFAULT_FROM = 18 * 60, STEP = 30;

  private final StoreRepo stores;
  private final DayBookingRepo dayBookings;
  private final BookingRepo bookings;
  private final EventService events;
  private final ConsentService consents;
  private final MerchantApi merchant;

  public DayBookApi(StoreRepo stores, DayBookingRepo dayBookings, BookingRepo bookings, EventService events, ConsentService consents,
      MerchantApi merchant) {
    this.stores = stores;
    this.dayBookings = dayBookings;
    this.bookings = bookings;
    this.events = events;
    this.consents = consents;
    this.merchant = merchant;
  }

  static LocalDate today() {
    return LocalDate.now(EventService.SEOUL);
  }

  /**
   * 그날 고를 수 있는 시각. 오늘이면 지금부터 30분 뒤 시각만.
   * 새벽 0~4시는 아직 전날 밤 영업이라, 오늘 날짜의 저녁 시각은 모두 앞으로 올 시각이다.
   */
  static List<Integer> slots(Store s, LocalDate date, LocalDate today, LocalTime now) {
    int from = s.preBookFrom == null ? DEFAULT_FROM : s.preBookFrom;
    int until = PreBookApi.until(s);
    boolean past = date.equals(today) && now.getHour() >= 5;
    int nowMin = now.getHour() * 60 + now.getMinute();
    List<Integer> out = new ArrayList<>();
    for (int t = from; t <= until; t += STEP) if (!past || t > nowMin + 30) out.add(t);
    return out;
  }

  /** 그날 이미 찬 팀 수: 평소 날 예약 + 그날 열리는 행사의 미리 예약 */
  int used(Store s, LocalDate date) {
    int n = dayBookings.findByStoreIdAndBookDateAndCancelledAtIsNull(s.id, date).size();
    for (Event e : events.all()) if (date.equals(e.serviceDate)) n += bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, s.id).size();
    return n;
  }

  Store store(Long id) {
    return stores.findById(id).filter(x -> x.active && "verified".equals(x.verifyStatus))
        .orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
  }

  static Map<String, Object> dto(DayBooking b, Store s) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("bookingId", b.id);
    m.put("storeId", s.id);
    m.put("name", s.name);
    m.put("date", b.bookDate.toString());
    m.put("bookAt", Util.hhmm(b.bookAtMin));
    m.put("partySize", b.partySize);
    m.put("cancelled", b.cancelledAt != null);
    return m;
  }

  /** 손님: 이 가게의 2주 달력(날짜마다 남은 팀, 고를 수 있는 시각, 내 예약) */
  @GetMapping("/stores/{storeId}/daybook")
  public Map<String, Object> calendar(@RequestHeader("X-Device-Id") String dev, @PathVariable Long storeId) {
    String d = CitizenApi.device(dev);
    Store s = store(storeId);
    int teams = PreBookApi.teams(s);
    LocalDate today = today();
    LocalTime now = LocalTime.now(EventService.SEOUL);
    List<Map<String, Object>> days = new ArrayList<>();
    for (int i = 0; i < DAYS; i++) {
      LocalDate date = today.plusDays(i);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("date", date.toString());
      m.put("left", Math.max(0, teams - used(s, date)));
      m.put("slots", slots(s, date, today, now).stream().map(Util::hhmm).toList());
      m.put("event", events.all().stream().filter(e -> date.equals(e.serviceDate)).map(e -> e.name).findFirst().orElse(null));
      m.put("mine", dayBookings.findByStoreIdAndDeviceIdAndBookDate(s.id, d, date).map(b -> dto(b, s)).orElse(null));
      days.add(m);
    }
    return Map.of("open", teams > 0, "teams", teams, "days", days);
  }

  public record DayReq(String date, String bookAt, Integer partySize) {}

  /** 손님: 날짜·시각·인원으로 예약(같은 날 같은 가게에 다시 보내면 고친다). 하루에 한 가게만 */
  @PutMapping("/stores/{storeId}/daybook")
  @Transactional
  public Map<String, Object> book(@RequestHeader("X-Device-Id") String dev, @PathVariable Long storeId, @RequestBody DayReq req) {
    String d = CitizenApi.device(dev);
    consents.requireCitizen(d);
    stores.lock(storeId); // 남은 팀 수를 세기 전에 잠가 마지막 자리를 두 팀이 가져가지 않게
    Store s = store(storeId);
    LocalDate date;
    try {
      date = LocalDate.parse(req == null ? "" : String.valueOf(req.date()));
    } catch (RuntimeException x) {
      throw ApiException.bad("BAD_DATE", "날짜를 다시 골라 주세요");
    }
    LocalDate today = today();
    if (date.isBefore(today) || !date.isBefore(today.plusDays(DAYS))) throw ApiException.bad("BAD_DATE", "오늘부터 2주 안에서 골라 주세요");
    int party = req.partySize() == null ? 2 : req.partySize();
    if (party < 1 || party > 8) throw ApiException.bad("BAD_PARTY_SIZE", "인원은 1~8명이에요");
    int at = MerchantApi.parseHhmm(req.bookAt());
    if (!slots(s, date, today, LocalTime.now(EventService.SEOUL)).contains(at)) throw ApiException.bad("BAD_BOOK_TIME", "고를 수 있는 시각이 아니에요. 다시 골라 주세요");
    for (DayBooking o : dayBookings.findByDeviceIdAndBookDate(d, date))
      if (!o.storeId.equals(s.id) && o.cancelledAt == null)
        throw ApiException.conflict("BOOKING_ELSEWHERE", "이날은 이미 " + stores.findById(o.storeId).map(x -> x.name).orElse("다른 가게") + " 예약이 있어요. 취소한 뒤 예약해 주세요");
    DayBooking b = dayBookings.findByStoreIdAndDeviceIdAndBookDate(s.id, d, date).orElseGet(DayBooking::new);
    if (b.cancelledAt != null) throw ApiException.conflict("CANCELLED_BY_STORE", "가게 사정으로 취소된 예약이에요. 다른 날을 골라 주세요");
    if (b.id == null) {
      if (PreBookApi.teams(s) == 0) throw ApiException.conflict("PREBOOK_OFF", "이 가게는 앱 예약을 받지 않아요");
      if (used(s, date) >= PreBookApi.teams(s)) throw ApiException.conflict("PREBOOK_FULL", "이날 예약이 다 찼어요. 다른 날을 골라 주세요");
      b.storeId = s.id;
      b.deviceId = d;
      b.bookDate = date;
      b.createdAt = LocalDateTime.now();
    }
    b.bookAtMin = at;
    b.partySize = party;
    dayBookings.save(b);
    return dto(b, s);
  }

  /** 손님이 취소: 자리가 바로 다른 손님에게 돌아간다. 가게가 취소한 기록은 남긴다 */
  @DeleteMapping("/stores/{storeId}/daybook")
  @Transactional
  public Map<String, Object> cancel(@RequestHeader("X-Device-Id") String dev, @PathVariable Long storeId, @RequestParam String date) {
    String d = CitizenApi.device(dev);
    LocalDate day;
    try {
      day = LocalDate.parse(date);
    } catch (RuntimeException x) {
      throw ApiException.bad("BAD_DATE", "날짜를 다시 골라 주세요");
    }
    dayBookings.findByStoreIdAndDeviceIdAndBookDate(storeId, d, day).filter(b -> b.cancelledAt == null).ifPresent(dayBookings::delete);
    return Map.of("ok", true);
  }

  /** 손님: 내 평소 날 예약(오늘부터) */
  @GetMapping("/daybook/me")
  public List<Map<String, Object>> mine(@RequestHeader("X-Device-Id") String dev) {
    String d = CitizenApi.device(dev);
    return dayBookings.findByDeviceIdAndBookDateGreaterThanEqualOrderByBookDateAscBookAtMinAsc(d, today()).stream()
        .map(b -> stores.findById(b.storeId).map(s -> dto(b, s)).orElse(null)).filter(Objects::nonNull).toList();
  }

  /** 사장님: 오늘부터 들어온 평소 날 예약(날짜·시각 순) */
  @GetMapping("/merchant/daybook")
  public List<Map<String, Object>> forStore(@RequestHeader("X-Merchant-Token") String token) {
    Store s = merchant.auth(token, true);
    return dayBookings.findByStoreIdAndBookDateGreaterThanEqualOrderByBookDateAscBookAtMinAsc(s.id, today()).stream()
        .filter(b -> b.cancelledAt == null).map(b -> dto(b, s)).toList();
  }

  /** 사장님: 가게 사정으로 취소. 손님 화면에 "가게 사정으로 취소됐어요"로 보인다 */
  @DeleteMapping("/merchant/daybook/{bookingId}")
  @Transactional
  public Map<String, Object> storeCancel(@RequestHeader("X-Merchant-Token") String token, @PathVariable Long bookingId) {
    Store s = merchant.auth(token, true);
    DayBooking b = dayBookings.findById(bookingId).filter(x -> x.storeId.equals(s.id))
        .orElseThrow(() -> ApiException.notFound("BOOKING_NOT_FOUND", "예약을 찾을 수 없어요"));
    if (b.cancelledAt == null) b.cancelledAt = LocalDateTime.now();
    dayBookings.save(b);
    return Map.of("ok", true);
  }
}
