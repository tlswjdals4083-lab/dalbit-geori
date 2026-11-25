package kr.encore.alley.api;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import kr.encore.alley.common.ApiException;
import kr.encore.alley.common.Util;
import kr.encore.alley.domain.*;
import kr.encore.alley.domain.Repos.*;
import kr.encore.alley.service.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 행정 API (A1~A15). MVP는 로그인 토큰을 서버 메모리에 8시간 보관한다(재시작하면 다시 로그인). 배포 전에 JWT로 바꾼다.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminApi {
  private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

  private final EventService events;
  private final SeatService seats;
  private final AdminUserRepo admins;
  private final EventRepo eventRepo;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final MerchantLinkRepo links;
  private final ActionLogRepo actionLogs;
  private final ActivityRepo acts;
  private final TripRepo trips;
  private final HoldRepo holds;
  private final StationStatRepo stats;
  private final SiteRepo sites;
  private final ConsentRepo consentRepo;
  private final SeoulDataService seoul;

  public AdminApi(EventService events, SeatService seats, AdminUserRepo admins, EventRepo eventRepo,
      StoreRepo stores, StoreDayRepo days, MerchantLinkRepo links, ActionLogRepo actionLogs,
      ActivityRepo acts, TripRepo trips, HoldRepo holds, StationStatRepo stats, SiteRepo sites,
      ConsentRepo consentRepo, SeoulDataService seoul) {
    this.events = events;
    this.seats = seats;
    this.admins = admins;
    this.eventRepo = eventRepo;
    this.stores = stores;
    this.days = days;
    this.links = links;
    this.actionLogs = actionLogs;
    this.acts = acts;
    this.trips = trips;
    this.holds = holds;
    this.stats = stats;
    this.sites = sites;
    this.consentRepo = consentRepo;
    this.seoul = seoul;
  }

  /**
   * 로그인 토큰 = 만료시각.아이디.서명. 서명 열쇠는 그 계정의 비밀번호 해시라서
   * 서버를 다시 켜도 로그인이 유지되고, 비밀번호를 바꾸면 이전 토큰은 바로 막힌다.
   */
  String auth(String header) {
    String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : "";
    String[] p = token.split("\\.", 3);
    ApiException denied = new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "다시 로그인해 주세요");
    if (p.length != 3) throw denied;
    long exp;
    try { exp = Long.parseLong(p[0]); } catch (NumberFormatException ex) { throw denied; }
    if (exp < Instant.now().getEpochSecond()) throw denied;
    String loginId;
    try { loginId = new String(Base64.getUrlDecoder().decode(p[1]), java.nio.charset.StandardCharsets.UTF_8); } catch (IllegalArgumentException ex) { throw denied; }
    AdminUser a = admins.findByLoginId(loginId).orElseThrow(() -> denied);
    if (!java.security.MessageDigest.isEqual(sign(a, p[0] + "." + p[1]).getBytes(), p[2].getBytes())) throw denied;
    return a.name;
  }

  static String sign(AdminUser a, String body) {
    try {
      javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
      mac.init(new javax.crypto.spec.SecretKeySpec(a.passwordHash.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  static String reason(String r) {
    if (r == null || r.isBlank()) throw ApiException.bad("REASON_REQUIRED", "이유를 한 줄 적어 주세요");
    return r.strip();
  }

  public record LoginReq(String loginId, String password) {}

  /** 아이디별 연속 실패: 5번 틀리면 5분 동안 막는다(공개 서버에서 비밀번호 맞히기 방지). */
  private final java.util.concurrent.ConcurrentHashMap<String, long[]> fails = new java.util.concurrent.ConcurrentHashMap<>();
  static final int MAX_FAILS = 5;
  static final long LOCK_SEC = 300;

  @PostMapping("/auth/login")
  public Map<String, Object> login(@RequestBody LoginReq req) {
    String id = req.loginId() == null ? "" : req.loginId().strip();
    long nowSec = Instant.now().getEpochSecond();
    long[] f = fails.get(id); // [실패 횟수, 마지막 실패 시각]
    if (f != null && f[0] >= MAX_FAILS && nowSec - f[1] < LOCK_SEC)
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_LOCKED", "여러 번 틀려서 5분 동안 로그인을 막았어요. 잠시 뒤 다시 해 주세요");
    AdminUser a = admins.findByLoginId(id).filter(x -> req.password() != null && bcrypt.matches(req.password(), x.passwordHash)).orElse(null);
    if (a == null) {
      if (fails.size() > 10_000) fails.clear(); // 아무 아이디나 넣어 메모리를 채우는 것 방지
      fails.compute(id, (k, v) -> v == null || nowSec - v[1] >= LOCK_SEC ? new long[] {1, nowSec} : new long[] {v[0] + 1, nowSec});
      throw new ApiException(HttpStatus.UNAUTHORIZED, "LOGIN_FAILED", "아이디나 비밀번호가 맞지 않아요");
    }
    fails.remove(id);
    Instant exp = Instant.now().plus(Duration.ofHours(8));
    String body = exp.getEpochSecond() + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(a.loginId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    String token = body + "." + sign(a, body);
    return Map.of("accessToken", token, "expiresAt", exp.toString(), "name", a.name, "org", a.org);
  }

  @GetMapping("/events")
  public List<Map<String, Object>> events(@RequestHeader(value = "Authorization", required = false) String auth) {
    auth(auth);
    return eventRepo.findAll().stream().map(CitizenApi::status).toList();
  }

  /** A3 요약 지표 (F-A01). */
  @GetMapping("/events/{eventId}/summary")
  public Map<String, Object> summary(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    auth(auth);
    Event e = events.get(eventId);
    long subscribers = trips.countByEventId(e.id);
    long visits = acts.countByEventIdAndType(e.id, "visit");
    long rejected = acts.countByEventIdAndType(e.id, "hold_rejected");
    List<StationStat> st = stats.findByEventIdOrderByRatioDesc(e.id);
    String top = st.isEmpty() ? "집계 중" : st.get(0).line + " " + st.get(0).station + " " + st.get(0).ratio + "배";
    List<Map<String, Object>> kpis = List.of(
        kpi("알림 받은 사람", subscribers + "명", "내릴 역을 고른 사람"),
        kpi("골목까지 간 비율", subscribers == 0 ? "집계 중" : Math.round(visits * 100.0 / subscribers) + "%", "방문 확인 " + visits + "팀"),
        kpi("자리 없어 돌려보낸 요청", rejected + "건", "좌석보다 많이 내준 적은 0건"),
        crowdKpi(e),
        kpi("가장 붐빈 역", top, "직전 같은 요일 평균 대비"),
        liveCommerceKpi(e));
    return Map.of("status", CitizenApi.status(e), "kpis", kpis,
        "stations", st.stream().map(s -> Map.of("line", s.line, "station", s.station, "ratio", s.ratio, "blocked", s.blocked)).toList());
  }

  /** 행사장 지금 혼잡(실시간 도시데이터) */
  Map<String, Object> crowdKpi(Event e) {
    Map<String, Object> c = seoul.city(e.cityArea);
    String lvl = String.valueOf(c.getOrDefault("congest", ""));
    if (lvl.isBlank()) return kpi("행사장 지금 혼잡", "자료 없음", "서울 실시간 도시데이터");
    String ppl = c.get("pplMin") == null || String.valueOf(c.get("pplMin")).isBlank() ? "" : ", " + c.get("pplMin") + "~" + c.get("pplMax") + "명";
    return kpi("행사장 지금 혼잡", lvl, e.cityArea + ppl + ", 지금 서울 기준");
  }

  /** 실시간 도시데이터의 행사장 주변 상권 결제(지금 서울 기준). 공원처럼 상권 자료가 없는 곳이면 출발역 권역으로. */
  Map<String, Object> liveCommerceKpi(Event e) {
    Map<String, Object> c = seoul.city(e.cityArea);
    if (String.valueOf(c.getOrDefault("commerceLevel", "")).isBlank() && e.originCityArea != null) c = seoul.city(e.originCityArea);
    String lvl = String.valueOf(c.getOrDefault("commerceLevel", ""));
    if (lvl.isBlank()) return kpi("주변 상권 결제(실시간)", "자료 없음", "서울 실시간 도시데이터");
    return kpi("주변 상권 결제(실시간)", lvl, "결제 " + c.getOrDefault("paymentCount", "-") + "건, 지금 서울 기준");
  }

  /** 참여 권유 후보: 행사장 동의 착한가격업소 중 아직 참여하지 않은 곳 */
  @GetMapping("/good-price-candidates")
  public Map<String, Object> goodPriceCandidates(@RequestHeader(value = "Authorization", required = false) String auth,
      @RequestParam(defaultValue = "여의도동") String dong) {
    auth(auth);
    Set<String> joined = new HashSet<>();
    stores.findAll().forEach(s -> joined.add(s.name.replace(" ", "")));
    List<Map<String, Object>> list = seoul.goodPricesIn(dong).stream()
        .filter(g -> !joined.contains(g.name().replace(" ", "")))
        .map(g -> Map.<String, Object>of("name", g.name(), "kind", g.kind(), "address", g.addr(), "pride", g.pride()))
        .toList();
    return Map.of("dong", dong, "count", list.size(), "stores", list,
        "licenseState", seoul.licenseState(), "licenseCount", seoul.licenseCount());
  }

  static Map<String, Object> kpi(String label, String value, String note) {
    return Map.of("label", label, "value", value, "note", note);
  }

  /** A4 행사의 참여 가게 (F-A05). */
  @GetMapping("/events/{eventId}/stores")
  public List<Map<String, Object>> eventStores(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    auth(auth);
    Event e = events.get(eventId);
    LocalDateTime now = EventService.now(e);
    List<Map<String, Object>> out = new ArrayList<>();
    for (Store s : stores.findAll()) {
      StoreDay d = days.findByEventIdAndStoreId(e.id, s.id).orElse(null);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("storeId", s.id);
      m.put("name", s.name);
      m.put("lat", s.lat);
      m.put("lng", s.lng);
      m.put("reply", d == null ? null : d.reply);
      m.put("repliedAt", d == null ? null : EventService.hhmm(e, d.repliedAt));
      m.put("available", d == null ? 0 : seats.available(e, d, now));
      m.put("visits", acts.countByEventIdAndStoreIdAndType(e.id, s.id, "visit"));
      m.put("pauseCount", acts.countByEventIdAndStoreIdAndType(e.id, s.id, "paused"));
      m.put("benefitHidden", s.benefitHidden);
      out.add(m);
    }
    out.sort(Comparator.comparingLong((Map<String, Object> m) -> (long) m.get("visits")).reversed());
    return out;
  }

  @GetMapping("/events/{eventId}/report.csv")
  public ResponseEntity<String> report(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    Map<String, Object> sum = summary(auth, eventId);
    StringBuilder sb = new StringBuilder("﻿항목,값,설명\n");
    for (Object o : (List<?>) sum.get("kpis")) {
      Map<?, ?> k = (Map<?, ?>) o;
      sb.append(k.get("label")).append(',').append(k.get("value")).append(',').append(k.get("note")).append('\n');
    }
    sb.append("\n가게,응답,방문,꽉 참 횟수\n");
    for (Map<String, Object> s : eventStores(auth, eventId))
      sb.append(s.get("name")).append(',').append(s.get("reply") == null ? "응답 없음" : s.get("reply")).append(',')
          .append(s.get("visits")).append(',').append(s.get("pauseCount")).append('\n');
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"encore-report-" + eventId + ".csv\"")
        .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
        .body(sb.toString());
  }

  public record EndReq(String note) {}

  /** A8 행사 수동 종료 (F-A13). */
  @PostMapping("/events/{eventId}/end")
  public Map<String, Object> end(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    String who = auth(auth);
    return CitizenApi.status(events.end(eventId, "manual", who));
  }

  public record SimReq(String action, String originAt, Integer speed) {}

  /** A9 시뮬레이션 제어 (F-A07). */
  @PostMapping("/events/{eventId}/simulation")
  public Map<String, Object> simulation(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId, @RequestBody SimReq req) {
    String who = auth(auth);
    LocalDateTime origin = req.originAt() == null ? null : LocalDateTime.parse(req.originAt());
    return CitizenApi.status(events.simulation(eventId, req.action(), origin, req.speed(), who));
  }

  /** A10 달빛야장 후보 (F-A08). */
  @GetMapping("/sites")
  public List<Map<String, Object>> sites(@RequestHeader(value = "Authorization", required = false) String auth, @RequestParam(defaultValue = "20253") String quarter) {
    auth(auth);
    List<Map<String, Object>> out = new ArrayList<>();
    int rank = 1;
    for (Site s : sites.findByQuarterOrderByNightShareAsc(quarter)) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("rank", rank++);
      m.put("dongCd", s.dongCd);
      m.put("name", s.name);
      m.put("gu", s.gu);
      m.put("sales", Math.round(s.salesEok) + "억 원");
      m.put("share", s.nightShare + "%");
      m.put("pop", String.format("약 %.1f만 명", s.nightPop / 10000.0));
      m.put("checked", s.checked);
      out.add(m);
    }
    return out;
  }

  public record CheckReq(Boolean checked) {}

  @PostMapping("/sites/{dongCd}/check")
  @Transactional
  public Map<String, Object> check(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable String dongCd, @RequestBody CheckReq req) {
    auth(auth);
    Site s = sites.findById(dongCd).orElseThrow(() -> ApiException.notFound("SITE_NOT_FOUND", "후보 동을 찾을 수 없어요"));
    s.checked = Boolean.TRUE.equals(req.checked());
    s.checkedAt = s.checked ? Instant.now() : null;
    return Map.of("checked", s.checked, "checkedAt", String.valueOf(s.checkedAt));
  }

  /** A14 참여 가게 관리 목록 (F-A10). filter: all | benefit_review | no_consent | inactive */
  @GetMapping("/stores")
  public List<Map<String, Object>> stores(@RequestHeader(value = "Authorization", required = false) String auth,
      @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "all") String filter) {
    auth(auth);
    List<Map<String, Object>> out = new ArrayList<>();
    for (Store s : stores.findAllByOrderByNameAsc()) {
      if (!q.isBlank() && !s.name.contains(q.strip())) continue;
      boolean consent = consentRepo.findBySubjectTypeAndSubjectIdOrderByIdAsc("store", String.valueOf(s.id)).stream().anyMatch(c -> c.agreed);
      boolean review = s.benefitText != null && !s.benefitHidden;
      if (filter.equals("benefit_review") && !review) continue;
      if (filter.equals("no_consent") && consent) continue;
      if (filter.equals("inactive") && s.active) continue;
      if (filter.equals("verify_pending") && !"pending".equals(s.verifyStatus)) continue;
      Instant used = links.findByStoreIdAndRevokedAtIsNull(s.id).stream().map(l -> l.lastUsedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("storeId", s.id);
      m.put("name", s.name);
      m.put("category", s.category);
      m.put("tableCount", s.tableCount);
      m.put("active", s.active);
      m.put("benefitText", s.benefitText);
      m.put("benefitHidden", s.benefitHidden);
      m.put("benefitHiddenReason", s.benefitHiddenReason);
      m.put("consentVersion", consent ? s.consentVersion : null);
      m.put("linkLastUsedAt", used == null ? null : used.toString());
      m.put("verifyStatus", s.verifyStatus);
      m.put("bizRegNo", s.bizRegNo);
      m.put("ownerName", s.ownerName);
      m.put("openDate", s.openDate);
      m.put("address", s.address);
      m.put("licenseStatus", s.licenseStatus);
      m.put("licenseMessage", s.licenseMessage);
      m.put("goodPrice", s.goodPrice);
      out.add(m);
    }
    return out;
  }

  public record StorePatch(Boolean benefitHidden, String status, String verify, String reason) {}

  /** A12 혜택 숨김·가게 비활성화 (F-A10, F-A11, R-23). */
  @PatchMapping("/stores/{storeId}")
  @Transactional
  public Map<String, Object> patchStore(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long storeId, @RequestBody StorePatch req) {
    String who = auth(auth);
    Store s = stores.findById(storeId).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
    if (req.benefitHidden() != null) {
      if (req.benefitHidden()) {
        s.benefitHiddenReason = reason(req.reason());
        s.benefitHidden = true;
        events.log(who, "benefit_hidden", "store", s.id, s.benefitHiddenReason);
      } else {
        s.benefitHidden = false;
        s.benefitHiddenReason = null;
        events.log(who, "benefit_shown", "store", s.id, req.reason());
      }
    }
    if (req.status() != null) {
      boolean active = "active".equals(req.status());
      String note = active ? req.reason() : reason(req.reason());
      s.active = active;
      events.log(who, active ? "store_activated" : "store_deactivated", "store", s.id, note);
    }
    if (req.verify() != null) {
      if (!List.of("verified", "rejected").contains(req.verify())) throw ApiException.bad("BAD_VERIFY", "verify는 verified 또는 rejected예요");
      String note = "rejected".equals(req.verify()) ? reason(req.reason()) : req.reason();
      s.verifyStatus = req.verify();
      s.verifyNote = note;
      events.log(who, "verified".equals(req.verify()) ? "store_verified" : "store_rejected", "store", s.id, note);
    }
    return Map.of("storeId", s.id, "active", s.active, "benefitHidden", s.benefitHidden, "verifyStatus", s.verifyStatus);
  }

  public record LinkReq(String reason) {}

  /** A13 상인 링크 재발급 (F-A12). 토큰 원문은 이 응답에서만 한 번 보인다. */
  @PostMapping("/stores/{storeId}/merchant-link")
  @Transactional
  public ResponseEntity<Map<String, Object>> reissue(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long storeId, @RequestBody LinkReq req) {
    String who = auth(auth);
    String why = reason(req.reason());
    Store s = stores.findById(storeId).orElseThrow(() -> ApiException.notFound("STORE_NOT_FOUND", "가게를 찾을 수 없어요"));
    for (MerchantLink old : links.findByStoreIdAndRevokedAtIsNull(s.id)) old.revokedAt = Instant.now();
    String token = Util.randomToken();
    MerchantLink l = new MerchantLink();
    l.storeId = s.id;
    l.tokenHash = Util.sha256(token);
    l.createdAt = Instant.now();
    links.save(l);
    events.log(who, "merchant_link_reissued", "store", s.id, why);
    return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("token", token, "path", "/m/" + token));
  }

  /** A15 관리 작업 기록 (F-A14). */
  @GetMapping("/action-logs")
  public List<Map<String, Object>> logs(@RequestHeader(value = "Authorization", required = false) String auth, @RequestParam(required = false) Long before) {
    auth(auth);
    Map<String, String> storeNames = new HashMap<>();
    stores.findAll().forEach(s -> storeNames.put(String.valueOf(s.id), s.name));
    return actionLogs.findTop50ByIdLessThanOrderByIdDesc(before == null ? Long.MAX_VALUE : before).stream().map(l -> {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("logId", l.id);
      m.put("adminName", l.adminName);
      m.put("action", l.action);
      m.put("target", "store".equals(l.targetType) ? storeNames.getOrDefault(l.targetId, l.targetId) : "행사");
      m.put("reason", l.note);
      m.put("createdAt", l.at.toString());
      return m;
    }).toList();
  }
}
