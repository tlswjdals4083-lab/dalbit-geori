package kr.dalbit.geori.api;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.service.*;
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
  private final StationRepo stations;
  private final MenuRepo menus;
  private final PhotoRepo photos;
  private final PushSubRepo pushSubs;
  private final SettlementService settlement;
  private final AreaService area;
  private final BookingRepo bookings;

  public MerchantApi(EventService events, SeatService seats, ConsentService consents, MerchantLinkRepo links,
      StoreRepo stores, StoreDayRepo days, HoldRepo holds, QueueRepo queue, SeoulDataService seoul,
      StationRepo stations, MenuRepo menus, PhotoRepo photos, PushSubRepo pushSubs, SettlementService settlement, AreaService area, BookingRepo bookings) {
    this.bookings = bookings;
    this.area = area;
    this.pushSubs = pushSubs;
    this.settlement = settlement;
    this.stations = stations;
    this.menus = menus;
    this.photos = photos;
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

  @org.springframework.beans.factory.annotation.Value("${app.demo-links:true}")
  boolean demoLinks;

  /** 시연용: 사장님 화면을 열어 볼 수 있는 가게(미리 예약 받는 곳 먼저). 시연 주소를 끄면 빈 목록. */
  @GetMapping("/demo-stores")
  public List<Map<String, Object>> demoStores() {
    if (!demoLinks) return List.of();
    return stores.findAll().stream().filter(s -> s.active && "verified".equals(s.verifyStatus))
        .filter(s -> links.findByTokenHashAndRevokedAtIsNull(Util.sha256("demo-store-" + s.id)).isPresent())
        .sorted(Comparator.comparing((Store s) -> PreBookApi.teams(s) == 0).thenComparing(s -> s.name))
        .map(s -> Map.<String, Object>of("storeId", s.id, "name", s.name, "preBookTeams", PreBookApi.teams(s))).toList();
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
    // 가게 정보(손님 화면에 보이는 것)
    m.put("intro", s.intro);
    m.put("avgPrice", s.avgPrice);
    m.put("exitName", s.exitName);
    m.put("address", s.address);
    m.put("lat", s.lat);
    m.put("lng", s.lng);
    m.put("stationName", s.stationId == null ? null : stations.findById(s.stationId).map(x -> x.name).orElse(null));
    m.put("walkMin", s.walkMin);
    m.put("photoUrls", photoList(s));
    m.put("keywords", keywordList(s));
    m.put("preBookTeams", PreBookApi.teams(s));
    m.put("preBookFrom", s.preBookFrom == null ? null : Util.hhmm(s.preBookFrom));
    m.put("preBookUntil", s.preBookUntil == null ? null : Util.hhmm(s.preBookUntil));
    m.put("menus", menus.findByStoreIdOrderBySortOrderAsc(s.id).stream().map(x -> {
      Map<String, Object> mm = new LinkedHashMap<>();
      mm.put("name", x.name);
      mm.put("description", x.description);
      mm.put("price", x.price);
      mm.put("signature", x.signature);
      mm.put("photoUrl", x.photoUrl);
      return mm;
    }).toList());
    return m;
  }

  static List<String> photoList(Store s) {
    return s.photoUrls == null || s.photoUrls.isBlank() ? List.of()
        : Arrays.stream(s.photoUrls.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList();
  }

  static final List<String> CATEGORIES = List.of("한식", "고깃집", "닭갈비", "술집", "호프", "포차", "횟집", "분식");
  /** 손님 취향 키워드: 분위기(하나만) + 음악 + 자리(야장) + 받는 지역화폐. 화면 목록(StoreInfo.jsx KEYWORDS)과 같게 */
  static final List<String> MOODS = List.of("조용한", "활기찬");
  static final List<String> KEYWORDS = List.of("조용한", "활기찬", "7080 음악", "재즈", "요즘 K-pop", "야장", "서울사랑상품권");

  /** 고른 키워드를 검사해 목록 순서로 저장할 값으로. 아무것도 안 고르면 빈 문자열 */
  static String keywordsOf(List<String> picked) {
    if (picked.stream().anyMatch(k -> !KEYWORDS.contains(k))) throw ApiException.bad("BAD_KEYWORD", "키워드를 목록에서 골라 주세요");
    if (picked.stream().filter(MOODS::contains).distinct().count() > 1) throw ApiException.bad("BAD_KEYWORD", "분위기는 하나만 골라 주세요");
    return String.join(",", KEYWORDS.stream().filter(picked::contains).toList());
  }

  static List<String> keywordList(Store s) {
    return s.keywords == null || s.keywords.isBlank() ? List.of() : List.of(s.keywords.split(","));
  }
  static final java.util.regex.Pattern PHOTO_URL = java.util.regex.Pattern.compile("/api/v1/photos/(\\d+)");
  static final java.util.regex.Pattern DATA_URL = java.util.regex.Pattern.compile("^data:(image/(?:jpeg|png|webp));base64,([A-Za-z0-9+/=]+)$");

  /** 이 가게가 올린 사진 주소만 받는다(다른 가게 사진이나 바깥 주소를 걸지 못하게) */
  String ownPhoto(Store s, String url) {
    if (url == null || url.isBlank()) return null;
    java.util.regex.Matcher mt = PHOTO_URL.matcher(url.strip());
    if (!mt.matches() || photos.findById(Long.valueOf(mt.group(1))).filter(p -> p.storeId.equals(s.id)).isEmpty())
      throw ApiException.bad("BAD_PHOTO", "이 가게에서 올린 사진만 쓸 수 있어요");
    return url.strip();
  }

  public record PhotoReq(String dataUrl) {}

  /**
   * 사진 올리기: 화면이 줄여 보낸 JPEG·PNG·WebP(data URL), 500KB까지, 가게당 40장·서버 전체 300장까지.
   * shortcut: 사진을 DB에 바로 담는다(시연용 사장님 링크가 공개라 상한으로 디스크를 지킨다). 운영 때는 사진 저장소로 옮긴다.
   */
  @PostMapping("/photos")
  @Transactional
  public Map<String, Object> uploadPhoto(@RequestHeader("X-Merchant-Token") String token, @RequestBody PhotoReq req) {
    Store s = auth(token, true);
    String d = req == null || req.dataUrl() == null ? "" : req.dataUrl();
    java.util.regex.Matcher mt = DATA_URL.matcher(d);
    if (!mt.matches()) throw ApiException.bad("BAD_PHOTO", "JPG, PNG, WebP 사진만 올릴 수 있어요");
    if (photos.countByStoreId(s.id) >= 40) throw ApiException.bad("TOO_MANY_PHOTOS", "사진은 가게당 40장까지 올릴 수 있어요");
    if (photos.count() >= 300) throw ApiException.bad("PHOTO_STORAGE_FULL", "지금은 사진을 더 올릴 수 없어요. 상인회에 문의해 주세요");
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(mt.group(2));
    } catch (IllegalArgumentException ex) {
      throw ApiException.bad("BAD_PHOTO", "사진 파일을 읽지 못했어요");
    }
    if (bytes.length > 500_000) throw ApiException.bad("PHOTO_TOO_BIG", "사진이 너무 커요(500KB까지)");
    if (!looksLikeImage(bytes, mt.group(1))) throw ApiException.bad("BAD_PHOTO", "사진 파일이 아니에요");
    Photo p = new Photo();
    p.storeId = s.id;
    p.contentType = mt.group(1);
    p.data = bytes;
    p.createdAt = Instant.now();
    photos.save(p);
    return Map.of("url", "/api/v1/photos/" + p.id);
  }

  /** 파일 앞부분이 정말 그 형식인지(확장자만 바꾼 파일 거르기) */
  static boolean looksLikeImage(byte[] b, String type) {
    if (b.length < 12) return false;
    return switch (type) {
      case "image/jpeg" -> (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8;
      case "image/png" -> (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
      case "image/webp" -> b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
      default -> false;
    };
  }

  public record MenuReq(String name, String description, Integer price, Boolean signature, String photoUrl) {}

  /** 메뉴 전체 저장(보낸 목록으로 바꾼다). 20개까지 */
  @PutMapping("/menus")
  @Transactional
  public Map<String, Object> saveMenus(@RequestHeader("X-Merchant-Token") String token, @RequestBody List<MenuReq> req) {
    Store s = auth(token, true);
    if (req == null || req.size() > 20) throw ApiException.bad("TOO_MANY_MENUS", "메뉴는 20개까지 넣을 수 있어요");
    List<Menu> out = new ArrayList<>();
    for (MenuReq r : req) {
      String name = r.name() == null ? "" : r.name().strip();
      if (name.isEmpty() || name.length() > 40) throw ApiException.bad("BAD_MENU", "메뉴 이름은 1~40자예요");
      int price = r.price() == null ? -1 : r.price();
      if (price < 0 || price > 1_000_000) throw ApiException.bad("BAD_MENU", name + "의 가격을 확인해 주세요");
      String desc = r.description() == null ? "" : r.description().strip();
      if (desc.length() > 100) throw ApiException.bad("BAD_MENU", "메뉴 설명은 100자까지예요");
      Menu mi = new Menu();
      mi.storeId = s.id;
      mi.name = name;
      mi.description = desc.isEmpty() ? null : desc;
      mi.price = price;
      mi.signature = Boolean.TRUE.equals(r.signature());
      mi.photoUrl = ownPhoto(s, r.photoUrl());
      mi.sortOrder = out.size();
      out.add(mi);
    }
    menus.deleteAll(menus.findByStoreIdOrderBySortOrderAsc(s.id));
    menus.saveAll(out);
    return me(token);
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

  public record VerifyReq(String bizRegNo, String ownerName, String openDate, String address, String storeName) {}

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
    // 가게 이름은 사장님이 간판 그대로 적는다(안 보내면 코드 받을 때 이름 유지)
    if (req.storeName() != null) {
      String nm = req.storeName().strip();
      if (nm.isEmpty() || nm.length() > 30) throw ApiException.bad("BAD_STORE_NAME", "가게 이름은 1~30자예요");
      s.name = nm;
    }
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

  public record SetupReq(Integer tableCount, String benefitText, String lastOrder, String intro, String category, Integer avgPrice,
      String exitName, List<String> photoUrls, Double lat, Double lng, String address, List<String> keywords,
      Integer preBookTeams, String preBookFrom, String preBookUntil, String name) {}

  /** 처음 설정 (F-M01, M1 화면). */
  @PutMapping("/store")
  @Transactional
  public Map<String, Object> setup(@RequestHeader("X-Merchant-Token") String token, @RequestBody SetupReq req) {
    Store s = auth(token, true);
    if (req.name() != null) { // 간판이 바뀌면 사장님이 직접 고친다
      String nm = req.name().strip();
      if (nm.isEmpty() || nm.length() > 30) throw ApiException.bad("BAD_STORE_NAME", "가게 이름은 1~30자예요");
      s.name = nm;
    }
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
    if (req.intro() != null) {
      String v = req.intro().strip();
      if (v.length() > 100) throw ApiException.bad("INTRO_TOO_LONG", "가게 소개는 100자까지예요");
      s.intro = v.isEmpty() ? null : v;
    }
    if (req.category() != null) {
      if (!CATEGORIES.contains(req.category())) throw ApiException.bad("BAD_CATEGORY", "업종을 목록에서 골라 주세요");
      s.category = req.category();
    }
    if (req.avgPrice() != null) {
      if (req.avgPrice() < 0 || req.avgPrice() > 300_000) throw ApiException.bad("BAD_PRICE", "1인 평균 금액을 확인해 주세요");
      s.avgPrice = req.avgPrice();
    }
    if (req.exitName() != null) {
      String v = req.exitName().strip();
      if (v.length() > 20) throw ApiException.bad("BAD_EXIT", "출구는 20자까지예요(예: 3번 출구)");
      s.exitName = v.isEmpty() ? null : v;
    }
    if (req.photoUrls() != null) {
      if (req.photoUrls().size() > 5) throw ApiException.bad("TOO_MANY_PHOTOS", "대표 사진은 5장까지예요");
      s.photoUrls = String.join(",", req.photoUrls().stream().map(u -> ownPhoto(s, u)).toList());
    }
    if (req.keywords() != null) s.keywords = keywordsOf(req.keywords());
    if (req.preBookTeams() != null) {
      if (req.preBookTeams() < 0 || req.preBookTeams() > 60) throw ApiException.bad("BAD_PREBOOK", "미리 예약은 0~60팀까지예요");
      s.preBookTeams = req.preBookTeams();
    }
    // 받는 시간대: 빈 문자열이면 정하지 않음(행사 끝난 뒤부터 라스트오더 30분 전까지)
    if (req.preBookFrom() != null) s.preBookFrom = req.preBookFrom().isBlank() ? null : parseHhmm(req.preBookFrom());
    if (req.preBookUntil() != null) s.preBookUntil = req.preBookUntil().isBlank() ? null : parseHhmm(req.preBookUntil());
    if (s.preBookFrom != null && s.preBookUntil != null && s.preBookFrom >= s.preBookUntil)
      throw ApiException.bad("BAD_PREBOOK_TIME", "미리 예약 받는 시간은 시작이 끝보다 빨라야 해요");
    if (s.preBookFrom != null && s.preBookFrom > s.lastOrderMin - 30)
      throw ApiException.bad("BAD_PREBOOK_TIME", "미리 예약은 라스트오더 30분 전(" + Util.hhmm(s.lastOrderMin - 30) + ")까지 받을 수 있어요");
    if (req.lat() != null && req.lng() != null) setLocation(s, req.lat(), req.lng());
    if (req.address() != null && !req.address().isBlank()) {
      if (req.address().length() > 200) throw ApiException.bad("BAD_ADDRESS", "주소가 너무 길어요");
      s.address = req.address().strip();
    }
    stores.save(s);
    return me(token);
  }

  /** 지도에서 고른 가게 위치: 서울 안만, 가장 가까운 역(1.5km 안)과 걸어서 몇 분을 함께 정한다 */
  void setLocation(Store s, double lat, double lng) {
    if (lat < 37.4 || lat > 37.72 || lng < 126.76 || lng > 127.19) throw ApiException.bad("OUT_OF_AREA", "서울 안의 위치만 고를 수 있어요");
    Station near = stations.findAll().stream().min(Comparator.comparingDouble(st -> Util.meters(lat, lng, st.lat, st.lng)))
        .orElseThrow(() -> ApiException.bad("NO_STATION_NEARBY", "가까운 지하철역을 찾지 못했어요"));
    double m = Util.meters(lat, lng, near.lat, near.lng);
    if (m > 1500) throw ApiException.bad("NO_STATION_NEARBY", "1.5km 안에 지하철역이 없어서 손님 동선에 넣을 수 없어요");
    s.lat = lat;
    s.lng = lng;
    s.stationId = near.id;
    s.walkMin = Math.max(1, (int) Math.ceil(m * 1.3 / 67));
  }

  static int parseHhmm(String t) {
    if (t == null || !t.matches("\\d{1,2}:\\d{2}")) throw ApiException.bad("BAD_TIME", "시각은 23:30처럼 써 주세요");
    String[] p = t.split(":");
    int h = Integer.parseInt(p[0]), mm = Integer.parseInt(p[1]);
    if (h > 23 || mm > 59) throw ApiException.bad("BAD_TIME", "시각은 23:30처럼 써 주세요");
    if (h < 12) h += 24; // 01:00 -> 25:00 (서비스일 기준)
    return h * 60 + mm;
  }

  /**
   * 사장님 화면이 볼 행사: 행사가 여럿이라 손님이 이 가게를 맡거나 줄 선 행사를 따라간다.
   * 지금 맡아 둔 자리 → 줄 선 손님 → 가장 최근 자리 맡기 → 가게가 행사장 주변(0~2정거장)인 행사 순, 아무것도 없으면 첫 행사.
   */
  Event storeEvent(Store s) {
    return holds.findFirstByStoreIdAndStatusOrderByIdDesc(s.id, "held").map(h -> h.eventId)
        .or(() -> queue.findFirstByStoreIdAndStatusInOrderByIdDesc(s.id, List.of("waiting", "offered")).map(q -> q.eventId))
        .or(() -> holds.findFirstByStoreIdOrderByIdDesc(s.id).map(h -> h.eventId))
        .map(events::get).or(() -> nearbyEvent(s)).orElseGet(events::current);
  }

  /** 가게가 행사장 주변에 있는 행사(여럿이면 행사장 역에 가까운 쪽). DDP 앞 가게의 응답이 여의도 행사로 가지 않게. */
  Optional<Event> nearbyEvent(Store s) {
    if (s.demoPlace != null) return Optional.empty(); // 시험가게는 응답을 모든 행사에 똑같이 적용한다
    Map<Long, String> names = new HashMap<>();
    stations.findAll().forEach(st -> names.put(st.id, st.name));
    return closest(events.all(), e -> AreaService.hopOf(s, area.near(area.venueStation(e), e.venueLat, e.venueLng), names));
  }

  /** 정거장 수가 0 이상인 행사 중 가장 가까운 것(같으면 먼저 등록된 행사) */
  static Optional<Event> closest(List<Event> all, java.util.function.ToIntFunction<Event> hopOf) {
    Map<Event, Integer> hop = new HashMap<>();
    for (Event e : all) hop.put(e, hopOf.applyAsInt(e));
    return all.stream().filter(e -> hop.get(e) >= 0).min(Comparator.comparingInt((Event e) -> hop.get(e)).thenComparingLong(e -> e.id));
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
    Event e = storeEvent(s);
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
    m.put("sim", CitizenApi.status(e)); // 화면 맨 위 시연 시계(손님이 고른 행사가 아니라 이 가게 행사)
    return m;
  }

  public record ReplyReq(Boolean accept, Integer freeTables, Integer preHoldMax) {}

  @PostMapping("/today/reply")
  @Transactional
  public Map<String, Object> reply(@RequestHeader("X-Merchant-Token") String token, @RequestBody ReplyReq req) {
    Store s = auth(token, true);
    Event e = storeEvent(s);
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
    Event e = storeEvent(s);
    StoreDay d = day(e, s);
    LocalDateTime now = EventService.now(e);
    List<Map<String, Object>> guests = new ArrayList<>();
    // 오는 데 걸리는 시간: 맡아 두는 시간(걷는 시간 + 5분, 최대 30분) 안에 온다고 본다. 먼 가게는 걸어서가 아니라 지하철로 온다
    int walk = SeatService.holdMinutes(e, s) - 5;
    for (Hold h : holds.findTop10ByEventIdAndStoreIdAndStatusInOrderByIdDesc(e.id, s.id, List.of("held", "visited"))) {
      boolean coming = "held".equals(h.status);
      if (coming && !h.expiresAt.isAfter(now)) continue; // 막 시간이 지난 자리(곧 풀림)
      if (h.leftAt != null) continue; // 이미 나간 손님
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
      String who = h.partySize + "명" + (h.perk == null ? "" : ", 분산 혜택 " + h.perk);
      guests.add(Map.of("id", "h" + h.id, "who", who, "coming", coming, "state", state, "sub", sub));
    }
    for (Booking b : bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, s.id)) {
      if (b.visitedAt == null || b.leftAt != null) continue;
      guests.add(Map.of("id", "b" + b.id, "who", b.partySize + "명, 미리 예약", "coming", false, "state", "도착했어요", "sub", "예약 손님"));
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
    m.put("eventName", e.name);
    m.put("reply", d.reply);
    m.put("freeTables", d.freeTables);
    m.put("tableCount", s.tableCount);
    m.put("qrCode", s.qrCode);
    m.put("availableTables", seats.available(e, d, now));
    m.put("comingTeams", seats.activeHolds(e, s.id, now));
    m.put("waitingTeams", line.size());
    m.put("bookedTeams", seats.activeBookings(e, s.id, now)); // 미리 예약 손님 몫으로 비워 둔 테이블
    m.put("guests", guests);
    m.put("stayMin", SeatService.STAY_MIN);
    m.put("queue", line);
    m.put("queueOpen", d.queueOpen);
    m.put("paused", paused);
    m.put("pausedUntil", paused ? EventService.hhmm(e, d.pausedUntil) : null);
    m.put("nowText", EventService.hhmm(e, now));
    SettlementService.Line bill = settlement.line(e, s);
    m.put("visitedTeams", bill.visits());
    m.put("settlement", Map.of("visits", bill.visits(), "fee", bill.fee(), "charged", bill.charged(),
        "perkTeams", bill.perkTeams()));
    m.put("pushCount", pushSubs.findByStoreId(s.id).size());
    m.put("sim", CitizenApi.status(e));
    return m;
  }

  /** 사장님 알림 받기: 손님이 자리를 맡거나 줄을 서면 이 휴대폰에 알린다. 한 가게에 여러 휴대폰(직원)을 둘 수 있다. */
  @PutMapping("/push")
  @Transactional
  public Map<String, Object> subscribePush(@RequestHeader("X-Merchant-Token") String token, @RequestBody PushApi.SubReq req) {
    Store s = auth(token, true);
    if (req == null || req.endpoint() == null || req.endpoint().length() > 1000 || !PushService.allowedEndpoint(req.endpoint()))
      throw ApiException.bad("BAD_PUSH_ENDPOINT", "이 브라우저의 알림 주소를 쓸 수 없어요");
    if (req.keys() == null || !PushApi.validKey(req.keys().p256dh(), 87, 88) || !PushApi.validKey(req.keys().auth(), 22, 24))
      throw ApiException.bad("BAD_PUSH_KEY", "알림 키 형식이 맞지 않아요");
    if (pushSubs.findByStoreId(s.id).size() >= 10 && pushSubs.findFirstByStoreIdAndEndpoint(s.id, req.endpoint()).isEmpty())
      throw ApiException.conflict("PUSH_LIMIT", "알림을 받는 휴대폰은 한 가게에 10대까지예요");
    PushSub p = pushSubs.findFirstByStoreIdAndEndpoint(s.id, req.endpoint()).orElseGet(() -> {
      PushSub n = new PushSub();
      n.storeId = s.id;
      n.deviceId = "store-" + s.id;
      n.createdAt = Instant.now();
      return n;
    });
    p.endpoint = req.endpoint();
    p.p256dh = req.keys().p256dh();
    p.auth = req.keys().auth();
    pushSubs.save(p);
    return Map.of("ok", true);
  }

  public record EndpointReq(String endpoint) {}

  @PostMapping("/push/off")
  @Transactional
  public Map<String, Object> unsubscribePush(@RequestHeader("X-Merchant-Token") String token, @RequestBody EndpointReq req) {
    Store s = auth(token, false);
    if (req != null && req.endpoint() != null) pushSubs.findFirstByStoreIdAndEndpoint(s.id, req.endpoint()).ifPresent(pushSubs::delete);
    return Map.of("ok", true);
  }

  /** 손님이 나갔어요: 방문 확인으로 뺀 테이블을 다시 빈 테이블로. id는 h(자리 맡기)·b(미리 예약) + 번호 */
  @PostMapping("/guests/{id}/left")
  @Transactional
  public Map<String, Object> guestLeft(@RequestHeader("X-Merchant-Token") String token, @PathVariable String id) {
    Store s = auth(token, true);
    Event e = storeEvent(s);
    LocalDateTime now = EventService.now(e);
    long n;
    try { n = Long.parseLong(id.substring(1)); } catch (RuntimeException x) { throw ApiException.notFound("GUEST_NOT_FOUND", "손님을 찾을 수 없어요"); }
    boolean freed = false;
    StoreDay d = days.lock(e.id, s.id).orElseGet(() -> day(e, s)); // 가게 행을 먼저 잠가 두 번 눌러도 한 번만
    if (id.startsWith("h")) {
      Hold h = holds.findById(n).filter(x -> x.storeId.equals(s.id) && x.eventId.equals(e.id) && "visited".equals(x.status))
          .orElseThrow(() -> ApiException.notFound("GUEST_NOT_FOUND", "손님을 찾을 수 없어요"));
      freed = holds.markLeft(h.id, now) == 1;
      h.leftAt = now; // 아래 live()가 같은 객체를 읽으니 화면에서도 바로 빠지게
    } else if (id.startsWith("b")) {
      Booking b = bookings.findById(n).filter(x -> x.storeId.equals(s.id) && x.eventId.equals(e.id) && x.visitedAt != null)
          .orElseThrow(() -> ApiException.notFound("GUEST_NOT_FOUND", "손님을 찾을 수 없어요"));
      if (b.leftAt == null) { b.leftAt = now; freed = true; bookings.save(b); }
    } else throw ApiException.notFound("GUEST_NOT_FOUND", "손님을 찾을 수 없어요");
    if (freed) seats.freeOne(d);
    return live(token);
  }

  public record LiveReq(Boolean full, Integer tablesDelta, Boolean queueOpen) {}

  /** 꽉 찼어요(30분 멈춤)·다시 받기, 빈 테이블 +/-, 대기 받기/안 받기. */
  @PostMapping("/live")
  @Transactional
  public Map<String, Object> liveUpdate(@RequestHeader("X-Merchant-Token") String token, @RequestBody LiveReq req) {
    Store s = auth(token, true);
    Event e = storeEvent(s);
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
