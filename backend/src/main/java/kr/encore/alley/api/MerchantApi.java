package kr.encore.alley.api;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import kr.encore.alley.common.ApiException;
import kr.encore.alley.common.Util;
import kr.encore.alley.domain.*;
import kr.encore.alley.domain.Repos.*;
import kr.encore.alley.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 상인 API (M1~M9). 로그인 대신 가게 전용 링크의 토큰(X-Merchant-Token)으로 구분한다. */
@RestController
@RequestMapping("/api/v1/merchant")
public class MerchantApi {
  static final int BENEFIT_MAX = 40;
  static final List<String> BANNED = List.of("무제한", "무한", "무료 술", "술 무료", "공짜 술", "원샷");

  private final EventService events;
  private final SeatService seats;
  private final ConsentService consents;
  private final MerchantLinkRepo links;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final HoldRepo holds;
  private final QueueRepo queue;
  private final SeoulDataService seoul;

  public MerchantApi(EventService events, SeatService seats, ConsentService consents, MerchantLinkRepo links,
      StoreRepo stores, StoreDayRepo days, HoldRepo holds, QueueRepo queue, SeoulDataService seoul) {
    this.events = events;
    this.seats = seats;
    this.consents = consents;
    this.links = links;
    this.stores = stores;
    this.days = days;
    this.holds = holds;
    this.queue = queue;
    this.seoul = seoul;
  }

  Store auth(String token, boolean requireConsent) {
    MerchantLink l = links.findByTokenHashAndRevokedAtIsNull(Util.sha256(token))
        .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "LINK_EXPIRED", "만료된 링크예요. 상인회에 새 링크를 요청하세요"));
    l.lastUsedAt = Instant.now();
    links.save(l);
    Store s = stores.findById(l.storeId).orElseThrow();
    if (!s.active) throw new ApiException(HttpStatus.FORBIDDEN, "STORE_INACTIVE", "지금은 참여가 멈춰 있어요. 상인회에 문의하세요");
    if (requireConsent && !consents.hasRequired("store", String.valueOf(s.id), ConsentService.MERCHANT_DOCS))
      throw new ApiException(HttpStatus.FORBIDDEN, "AGREEMENT_REQUIRED", "먼저 약관에 동의해 주세요");
    return s;
  }

  @GetMapping("/me")
  public Map<String, Object> me(@RequestHeader("X-Merchant-Token") String token) {
    Store s = auth(token, false);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("storeId", s.id);
    m.put("name", s.name);
    m.put("category", s.category);
    m.put("tableCount", s.tableCount);
    m.put("lastOrder", Util.hhmm(s.lastOrderMin));
    m.put("benefitText", s.benefitText);
    m.put("benefitHidden", s.benefitHidden);
    m.put("consentDone", consents.hasRequired("store", String.valueOf(s.id), ConsentService.MERCHANT_DOCS));
    m.put("setupDone", s.benefitText != null || s.tableCount > 0);
    m.put("verifyStatus", s.verifyStatus);
    m.put("verifyNote", s.verifyNote);
    return m;
  }

  public record ConsentReq(List<ConsentService.Item> items, String contactPhone) {}

  @PostMapping("/consents")
  @Transactional
  public Map<String, Object> consent(@RequestHeader("X-Merchant-Token") String token, @RequestBody ConsentReq req) {
    Store s = auth(token, false);
    consents.record("store", String.valueOf(s.id), req.items(), ConsentService.MERCHANT_DOCS);
    boolean contact = req.items().stream().anyMatch(i -> i.docType().equals("merchant_contact") && i.agreed());
    s.contactPhone = contact ? req.contactPhone() : null;
    s.consentVersion = ConsentService.VERSION;
    stores.save(s);
    return Map.of("ok", true);
  }

  public record VerifyReq(String bizRegNo, String ownerName, String openDate, String address) {}

  /**
   * 가게 인증 신청: 사업자등록번호(검증 숫자 확인), 대표자, 개업일. 구청·상인회가 인허가 자료와 대조해 승인하기 전에는 손님에게 보이지
   * 않는다. 운영 때는 국세청 사업자등록 진위확인 API로 번호·대표자·개업일이 맞는지도 자동으로 확인한다.
   */
  @PostMapping("/verification")
  @Transactional
  public Map<String, Object> verify(@RequestHeader("X-Merchant-Token") String token, @RequestBody VerifyReq req) {
    Store s = auth(token, true);
    String no = req.bizRegNo() == null ? "" : req.bizRegNo().replaceAll("[^0-9]", "");
    if (no.length() != 10) throw ApiException.bad("BAD_BIZ_NO", "사업자등록번호는 숫자 10자리예요. 지금 " + no.length() + "자리예요");
    if (!validBizNo(no)) throw ApiException.bad("BAD_BIZ_NO", "없는 사업자등록번호예요. 사업자등록증의 번호와 한 자리씩 맞춰 봐 주세요");
    if (req.ownerName() == null || req.ownerName().isBlank()) throw ApiException.bad("OWNER_REQUIRED", "대표자 이름을 적어 주세요");
    if (req.openDate() == null || !req.openDate().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw ApiException.bad("BAD_OPEN_DATE", "개업일을 2020-01-31처럼 적어 주세요");
    if ("verified".equals(s.verifyStatus)) return me(token);
    s.bizRegNo = no;
    s.ownerName = req.ownerName().strip();
    s.openDate = req.openDate();
    if (req.address() == null || req.address().isBlank()) throw ApiException.bad("ADDRESS_REQUIRED", "사업장 주소를 적어 주세요");
    s.address = req.address().strip();
    // 영업 신고(인허가) 자료, 착한가격업소 자료와 자동 대조 → 구청이 승인할 때 참고
    SeoulDataService.LicenseCheck lc = seoul.checkLicense(s.name, s.address);
    s.licenseStatus = lc.status();
    s.licenseMessage = lc.record() == null ? lc.message()
        : lc.message() + " (" + lc.record().kind() + ", " + lc.record().area() + "㎡, " + lc.record().approved() + " 허가)";
    s.goodPrice = seoul.goodPrice(s.name, s.address).isPresent();
    s.verifyStatus = "pending";
    s.verifyNote = null;
    stores.save(s);
    return me(token);
  }

  /** 사업자등록번호 검증 숫자 (국세청 공개 규칙) */
  static boolean validBizNo(String n) {
    if (n.length() != 10) return false;
    int[] w = {1, 3, 7, 1, 3, 7, 1, 3, 5};
    int sum = 0;
    for (int i = 0; i < 9; i++) sum += (n.charAt(i) - '0') * w[i];
    sum += ((n.charAt(8) - '0') * 5) / 10;
    return (10 - sum % 10) % 10 == n.charAt(9) - '0';
  }

  public record SetupReq(Integer tableCount, String benefitText, String lastOrder) {}

  /** 처음 설정 (F-M01, M1 화면). */
  @PutMapping("/store")
  @Transactional
  public Map<String, Object> setup(@RequestHeader("X-Merchant-Token") String token, @RequestBody SetupReq req) {
    Store s = auth(token, true);
    if (req.tableCount() != null) {
      if (req.tableCount() < 1 || req.tableCount() > 60) throw ApiException.bad("BAD_TABLE_COUNT", "테이블 수는 1~60개예요");
      s.tableCount = req.tableCount();
    }
    if (req.benefitText() != null) {
      String b = req.benefitText().strip();
      if (b.length() > BENEFIT_MAX) throw ApiException.bad("BENEFIT_TOO_LONG", "혜택은 40자까지 쓸 수 있어요");
      if (BANNED.stream().anyMatch(b::contains)) throw ApiException.bad("BENEFIT_NOT_ALLOWED", "술을 무제한·무료로 준다는 내용은 올릴 수 없어요");
      if (!b.equals(s.benefitText)) s.benefitHidden = false; // 고치면 다시 "혜택 확인 필요"
      s.benefitText = b.isEmpty() ? null : b;
    }
    if (req.lastOrder() != null) s.lastOrderMin = parseHhmm(req.lastOrder());
    stores.save(s);
    return me(token);
  }

  static int parseHhmm(String t) {
    if (t == null || !t.matches("\\d{1,2}:\\d{2}")) throw ApiException.bad("BAD_TIME", "시각은 23:30처럼 써 주세요");
    String[] p = t.split(":");
    int h = Integer.parseInt(p[0]), mm = Integer.parseInt(p[1]);
    if (h > 23 || mm > 59) throw ApiException.bad("BAD_TIME", "시각은 23:30처럼 써 주세요");
    if (h < 12) h += 24; // 01:00 -> 25:00 (서비스일 기준)
    return h * 60 + mm;
  }

  StoreDay day(Event e, Store s) {
    return days.findByEventIdAndStoreId(e.id, s.id).orElseGet(() -> {
      StoreDay d = new StoreDay();
      d.eventId = e.id;
      d.storeId = s.id;
      return days.save(d);
    });
  }

  /** 행사 당일 화면 (M2). */
  @GetMapping("/today")
  @Transactional
  public Map<String, Object> today(@RequestHeader("X-Merchant-Token") String token) {
    Store s = auth(token, true);
    Event e = events.current();
    StoreDay d = day(e, s);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("eventName", e.name);
    m.put("serviceDate", e.serviceDate.toString());
    m.put("scheduledEnd", EventService.hhmm(e, e.scheduledEnd));
    m.put("nowText", EventService.hhmm(e, EventService.now(e)));
    m.put("ended", e.endedAt != null);
    m.put("storeName", s.name);
    m.put("tableCount", s.tableCount);
    m.put("reply", d.reply);
    m.put("repliedAt", EventService.hhmm(e, d.repliedAt));
    m.put("freeTables", d.freeTables);
    m.put("preHoldMax", SeatService.preHoldMax(d));
    m.put("verifyStatus", s.verifyStatus);
    m.put("benefitText", s.benefitText);
    m.put("benefitHidden", s.benefitHidden);
    return m;
  }

  public record ReplyReq(Boolean accept, Integer freeTables, Integer preHoldMax) {}

  @PostMapping("/today/reply")
  @Transactional
  public Map<String, Object> reply(@RequestHeader("X-Merchant-Token") String token, @RequestBody ReplyReq req) {
    Store s = auth(token, true);
    Event e = events.current();
    StoreDay d = days.lock(e.id, s.id).orElseGet(() -> day(e, s));
    d.reply = Boolean.TRUE.equals(req.accept()) ? "accept" : "decline";
    d.repliedAt = EventService.now(e);
    if (req.freeTables() != null) d.freeTables = Math.max(0, Math.min(s.tableCount, req.freeTables()));
    d.repliedFreeTables = d.freeTables;
    if (req.preHoldMax() != null) d.preHoldMax = Math.max(0, Math.min(d.freeTables, req.preHoldMax()));
    // 시험가게(시연 자리가 정해진 가게)는 어느 행사에서나 보여야 해서 응답을 모든 행사에 똑같이 적용한다
    if (s.demoPlace != null) for (Event o : events.all()) {
      if (o.id.equals(e.id)) continue;
      StoreDay od = day(o, s);
      od.reply = d.reply;
      od.repliedAt = EventService.now(o);
      od.freeTables = d.freeTables;
      od.repliedFreeTables = d.repliedFreeTables;
      od.preHoldMax = d.preHoldMax;
    }
    return today(token);
  }

  /** 영업 중 화면 (M3). 30초마다 부른다. */
  @GetMapping("/live")
  @Transactional
  public Map<String, Object> live(@RequestHeader("X-Merchant-Token") String token) {
    Store s = auth(token, true);
    Event e = events.current();
    StoreDay d = day(e, s);
    LocalDateTime now = EventService.now(e);
    List<Map<String, Object>> guests = new ArrayList<>();
    int walk = SeatService.walkFromVenue(e, s);
    for (Hold h : holds.findTop10ByEventIdAndStoreIdAndStatusInOrderByIdDesc(e.id, s.id, List.of("held", "visited"))) {
      boolean coming = "held".equals(h.status);
      if (coming && !h.expiresAt.isAfter(now)) continue; // 막 시간이 지난 자리(곧 풀림)
      String state, sub;
      if (!coming) {
        state = "도착했어요";
        sub = EventService.hhmm(e, h.createdAt) + "에 자리 맡음";
      } else if (h.preHold && h.departedAt == null) {
        state = e.endedAt == null ? "행사 끝나고 출발해요" : "출발 확인 기다리는 중";
        sub = e.endedAt == null ? "출발하면 " + walk + "분쯤 걸려요"
            : (h.confirmBy == null ? "" : EventService.hhmm(e, h.confirmBy) + "까지 확인 없으면 자리가 풀려요");
      } else {
        LocalDateTime eta = (h.departedAt != null ? h.departedAt : h.createdAt).plusMinutes(walk);
        state = (eta.isAfter(now) ? EventService.hhmm(e, eta) + "쯤 도착" : "곧 도착");
        sub = EventService.hhmm(e, h.expiresAt) + "까지 자리 맡아 둠";
      }
      guests.add(Map.of("who", h.partySize + "명", "coming", coming, "state", state, "sub", sub));
    }
    List<Map<String, Object>> line = new ArrayList<>();
    // 자리가 나서 앱이 부르고 있는 손님(5분 안에 수락)도 사장님이 보이게 맨 위에
    for (QueueEntry q : queue.findByEventIdAndStoreIdAndStatusOrderByIdAsc(e.id, s.id, "offered")) {
      long left = q.offerExpiresAt == null ? 0 : Math.max(0, java.time.Duration.between(now, q.offerExpiresAt).toMinutes());
      line.add(Map.of("who", q.partySize + "명", "state", "앱이 부르는 중, " + left + "분 안에 답해요"));
    }
    int i = 1;
    for (QueueEntry q : queue.findByEventIdAndStoreIdAndStatusOrderByIdAsc(e.id, s.id, "waiting")) {
      long waited = Math.max(0, java.time.Duration.between(q.createdAt, now).toMinutes());
      line.add(Map.of("who", (i++) + "번, " + q.partySize + "명", "state", waited + "분째 기다림"));
    }
    boolean paused = d.pausedUntil != null && d.pausedUntil.isAfter(now);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("storeName", s.name);
    m.put("reply", d.reply);
    m.put("freeTables", d.freeTables);
    m.put("tableCount", s.tableCount);
    m.put("qrCode", s.qrCode);
    m.put("availableTables", seats.available(e, d, now));
    m.put("comingTeams", seats.activeHolds(e, s.id, now));
    m.put("waitingTeams", line.size());
    m.put("visitedTeams", holds.countByEventIdAndStoreIdAndStatus(e.id, s.id, "visited"));
    m.put("guests", guests);
    m.put("queue", line);
    m.put("queueOpen", d.queueOpen);
    m.put("paused", paused);
    m.put("pausedUntil", paused ? EventService.hhmm(e, d.pausedUntil) : null);
    m.put("nowText", EventService.hhmm(e, now));
    return m;
  }

  public record LiveReq(Boolean full, Integer tablesDelta, Boolean queueOpen) {}

  /** 꽉 찼어요(30분 멈춤)·다시 받기, 빈 테이블 +/-, 대기 받기/안 받기. */
  @PostMapping("/live")
  @Transactional
  public Map<String, Object> liveUpdate(@RequestHeader("X-Merchant-Token") String token, @RequestBody LiveReq req) {
    Store s = auth(token, true);
    Event e = events.current();
    StoreDay d = days.lock(e.id, s.id).orElseGet(() -> day(e, s));
    LocalDateTime now = EventService.now(e);
    if (req.full() != null) {
      d.pausedUntil = req.full() ? now.plusMinutes(30) : null;
      if (req.full()) seats.act(e, now, "paused", s.id, null);
    }
    if (req.tablesDelta() != null) d.freeTables = Math.max(0, Math.min(s.tableCount, d.freeTables + req.tablesDelta()));
    if (req.queueOpen() != null) d.queueOpen = req.queueOpen();
    return live(token);
  }
}
