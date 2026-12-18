package kr.dalbit.geori.service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * 서울 열린데이터광장(일반 인증키 SEOUL_API_KEY) 연동.
 * <ul>
 *   <li>실시간 도시데이터(citydata): 혼잡도, 날씨, 사고·통제, 재난문자, 실시간 상권 결제. 장소별 5분 캐시
 *   <li>일반음식점 인허가(LOCALDATA_072404_YD, 영등포구): 영업 중인 가게만 메모리에 두고 상호·주소 대조
 *   <li>착한가격업소(ListPriceModelStoreService): 상호·주소 대조, 참여 권유 후보
 * </ul>
 * 키가 없거나 호출이 실패하면 빈 값을 돌려주고 앱은 그대로 동작한다.
 */
@Service
public class SeoulDataService {
  private static final Logger log = LoggerFactory.getLogger(SeoulDataService.class);
  private static final String BASE = "http://openapi.seoul.go.kr:8088/";

  private final String key;
  private final String licenseService;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final JsonMapper json = JsonMapper.builder().build();

  private record Cached(Map<String, Object> value, Instant at) {}
  private final Map<String, Cached> cityCache = new ConcurrentHashMap<>();

  /** 영업 중인 일반음식점: 상호, 도로명주소, 지번주소, 업태, 면적, 인허가일, 관리번호 */
  public record License(String name, String roadAddr, String lotAddr, String kind, String area, String approved, String id) {}
  public record GoodPrice(String name, String kind, String addr, String pride, String photo) {}

  private volatile List<License> licenses = List.of();
  private volatile String licenseState = "loading";
  private volatile List<GoodPrice> goodPrices = List.of();

  public SeoulDataService(@Value("${SEOUL_API_KEY:}") String key,
      @Value("${app.license-service:LOCALDATA_072404_YD}") String licenseService) {
    this.key = key == null ? "" : key.strip();
    this.licenseService = licenseService;
  }

  public boolean enabled() {
    return !key.isEmpty();
  }

  private Map<String, Object> call(String service, int from, int to, String arg) {
    return call(service, from, to, arg, null);
  }

  /** rawPath: 이미 안전한 문자만 든 경로(여러 칸을 /로 이은 것). 인코딩하지 않고 붙인다. */
  @SuppressWarnings("unchecked")
  private Map<String, Object> call(String service, int from, int to, String arg, String rawPath) {
    String url = BASE + key + "/json/" + service + "/" + from + "/" + to + "/" + (arg == null ? "" : URLEncoder.encode(arg, StandardCharsets.UTF_8).replace("+", "%20"))
        + (rawPath == null ? "" : rawPath);
    try {
      // 실시간 도시데이터는 손님 화면이 기다리는 요청 안에서 불러서 짧게, 한꺼번에 받는 목록은 길게
      Duration wait = Duration.ofSeconds(service.startsWith("citydata") ? 5 : 15);
      HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(wait).GET().build(),
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return json.readValue(res.body(), Map.class);
    } catch (Exception e) {
      throw new IllegalStateException(service + " 호출 실패: " + e.getMessage(), e);
    }
  }

  // ---------- 인허가·착한가격업소: 서버가 뜬 뒤 백그라운드로 받아 둔다 ----------

  @EventListener(ApplicationReadyEvent.class)
  public void preload() {
    if (!enabled()) {
      licenseState = "no_key";
      return;
    }
    Thread t = new Thread(() -> {
      loadGoodPrices();
      loadLicenses();
    }, "seoul-data-preload");
    t.setDaemon(true);
    t.start();
  }

  @SuppressWarnings("unchecked")
  private void loadLicenses() {
    try {
      List<License> out = new ArrayList<>();
      int total = Integer.MAX_VALUE;
      for (int from = 1; from <= total; from += 1000) {
        Map<String, Object> raw = call(licenseService, from, from + 999, null);
        Map<String, Object> root = (Map<String, Object>) raw.get(licenseService);
        if (root == null) {
          logApiResult(licenseService, raw);
          break;
        }
        total = ((Number) root.get("list_total_count")).intValue();
        for (Map<String, Object> r : (List<Map<String, Object>>) root.get("row")) {
          if (!"01".equals(String.valueOf(r.get("TRDSTATEGBN")))) continue; // 영업 중만
          out.add(new License(str(r.get("BPLCNM")), str(r.get("RDNWHLADDR")), str(r.get("SITEWHLADDR")),
              str(r.get("UPTAENM")), str(r.get("FACILTOTSCP")), str(r.get("APVPERMYMD")), str(r.get("MGTNO"))));
        }
      }
      licenses = out;
      licenseState = "ready";
      log.info("일반음식점 인허가 {}건(영업 중) 불러옴", out.size());
    } catch (Exception e) {
      licenseState = "failed";
      log.warn("인허가 불러오기 실패: {}", e.getMessage());
    }
  }

  @SuppressWarnings("unchecked")
  private void loadGoodPrices() {
    try {
      List<GoodPrice> out = new ArrayList<>();
      for (int from = 1; from <= 3000; from += 1000) {
        Map<String, Object> raw = call("ListPriceModelStoreService", from, from + 999, null);
        Map<String, Object> root = (Map<String, Object>) raw.get("ListPriceModelStoreService");
        if (root == null) {
          logApiResult("ListPriceModelStoreService", raw);
          break;
        }
        List<Map<String, Object>> rows = (List<Map<String, Object>>) root.get("row");
        for (Map<String, Object> r : rows)
          out.add(new GoodPrice(str(r.get("SH_NAME")), str(r.get("INDUTY_CODE_SE_NAME")), str(r.get("SH_ADDR")), str(r.get("SH_PRIDE")), str(r.get("SH_PHOTO"))));
        if (out.size() >= ((Number) root.get("list_total_count")).intValue()) break;
      }
      goodPrices = out;
      log.info("착한가격업소 {}곳 불러옴", out.size());
    } catch (Exception e) {
      log.warn("착한가격업소 불러오기 실패: {}", e.getMessage());
    }
  }

  @SuppressWarnings("unchecked")
  private void logApiResult(String service, Map<String, Object> raw) {
    if (raw == null) return;
    Object result = raw.get("RESULT");
    if (result instanceof Map<?, ?> rm) {
      log.warn("{} 응답 없음: {} {}", service, str(rm.get("CODE")), str(rm.get("MESSAGE")));
    }
  }

  static String str(Object o) {
    return o == null ? "" : String.valueOf(o).strip();
  }

  /** 비교용: 공백·괄호·특수문자 제거 */
  static String norm(String s) {
    return s == null ? "" : s.replaceAll("\\(.*?\\)", "").replaceAll("[^0-9A-Za-z가-힣]", "").toLowerCase();
  }

  /** 주소 핵심: "여의나루로 67" 같은 도로명+건물번호, 없으면 "여의도동 12-3" 같은 동+번지 */
  static String addrCore(String a) {
    if (a == null) return "";
    var m = java.util.regex.Pattern.compile("([가-힣0-9]+(?:로|길))\\s*([0-9]+(?:-[0-9]+)?)").matcher(a);
    if (m.find()) return norm(m.group(1) + m.group(2));
    m = java.util.regex.Pattern.compile("([가-힣]+동)\\s*([0-9]+(?:-[0-9]+)?)").matcher(a);
    return m.find() ? norm(m.group(1) + m.group(2)) : norm(a);
  }

  public record LicenseCheck(String status, String message, License record) {}

  /** 상호·주소를 영업 중인 일반음식점 인허가와 대조. status: match | name_only | address_only | none | loading | unavailable */
  public LicenseCheck checkLicense(String name, String address) {
    if (!"ready".equals(licenseState))
      return new LicenseCheck("loading".equals(licenseState) ? "loading" : "unavailable", "loading".equals(licenseState) ? "인허가 자료를 불러오는 중이에요" : "인허가 자료를 쓸 수 없어요", null);
    String n = norm(name), a = addrCore(address);
    License both = null, byName = null, byAddr = null;
    for (License l : licenses) {
      boolean nameOk = !n.isEmpty() && (norm(l.name()).equals(n) || norm(l.name()).contains(n) || n.contains(norm(l.name())));
      boolean addrOk = !a.isEmpty() && (addrCore(l.roadAddr()).equals(a) || addrCore(l.lotAddr()).equals(a));
      if (nameOk && addrOk) { both = l; break; }
      if (nameOk && byName == null) byName = l;
      if (addrOk && byAddr == null) byAddr = l;
    }
    if (both != null) return new LicenseCheck("match", "영업 신고 자료와 상호·주소가 일치해요", both);
    if (byAddr != null) return new LicenseCheck("address_only", "주소는 맞지만 상호가 달라요(신고 상호: " + byAddr.name() + ")", byAddr);
    if (byName != null) return new LicenseCheck("name_only", "같은 상호는 있지만 주소가 달라요", byName);
    return new LicenseCheck("none", "영업 중인 일반음식점 자료에서 찾지 못했어요", null);
  }

  public String licenseState() {
    return licenseState;
  }

  public int licenseCount() {
    return licenses.size();
  }

  /** 착한가격업소 대조(상호와 주소 핵심이 같을 때만) */
  public Optional<GoodPrice> goodPrice(String name, String address) {
    String n = norm(name), a = addrCore(address);
    if (n.isEmpty() || a.isEmpty()) return Optional.empty();
    return goodPrices.stream().filter(g -> norm(g.name()).equals(n) && addrCore(g.addr()).equals(a)).findFirst();
  }

  /** 주소에 동 이름이 들어간 착한가격업소(참여 권유 후보) */
  public List<GoodPrice> goodPricesIn(String dong) {
    return goodPrices.stream().filter(g -> g.addr().contains(dong)).toList();
  }

  // ---------- 실시간 도시데이터 ----------

  /** 장소 하나의 실시간 요약. 5분 동안 다시 묻지 않는다. 실패하면 빈 Map. */
  @SuppressWarnings("unchecked")
  public Map<String, Object> city(String area) {
    if (!enabled() || area == null) return Map.of();
    Cached c = cityCache.get(area);
    if (c != null && c.at().isAfter(Instant.now().minusSeconds(300))) return c.value();
    try {
      Map<String, Object> d = (Map<String, Object>) call("citydata", 1, 5, area).get("CITYDATA");
      if (d == null) return Map.of();
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("area", area);
      Map<String, Object> pp = first(d.get("LIVE_PPLTN_STTS"));
      out.put("congest", str(pp.get("AREA_CONGEST_LVL")));
      out.put("congestMsg", str(pp.get("AREA_CONGEST_MSG")));
      out.put("time", str(pp.get("PPLTN_TIME")));
      out.put("pplMin", str(pp.get("AREA_PPLTN_MIN")));
      out.put("pplMax", str(pp.get("AREA_PPLTN_MAX")));
      // 장소 주변 지하철역의 최근 10분 승차(종료 감지에 쓴다)
      Map<String, Object> sub = d.get("LIVE_SUB_PPLTN") instanceof Map<?, ?> sm ? (Map<String, Object>) sm : first(d.get("LIVE_SUB_PPLTN"));
      out.put("sub10On", str(sub.get("SUB_10WTHN_GTON_PPLTN_MAX")));
      Map<String, Object> w = first(d.get("WEATHER_STTS"));
      out.put("temp", str(w.get("TEMP")));
      out.put("rainMsg", str(w.get("PCP_MSG")));
      out.put("precipitation", str(w.get("PRECIPITATION")));
      out.put("pm10", str(w.get("PM10_INDEX")));
      List<String> alerts = new ArrayList<>();
      for (Map<String, Object> a : list(d.get("ACDNT_CNTRL_STTS")))
        alerts.add((str(a.get("ACDNT_TYPE")) + " " + str(a.get("ACDNT_INFO"))).strip());
      for (Map<String, Object> m : list(d.get("LIVE_DST_MESSAGE")))
        alerts.add(str(m.get("MSG_CN")).isEmpty() ? str(m.get("DST_SE_NM")) : str(m.get("MSG_CN")));
      alerts.removeIf(String::isBlank);
      out.put("alerts", alerts);
      Map<String, Object> cm = d.get("LIVE_CMRCL_STTS") instanceof Map<?, ?> m ? (Map<String, Object>) m : first(d.get("LIVE_CMRCL_STTS"));
      out.put("commerceLevel", str(cm.get("AREA_CMRCL_LVL")));
      out.put("paymentCount", str(cm.get("AREA_SH_PAYMENT_CNT")));
      out.put("paymentMin", str(cm.get("AREA_SH_PAYMENT_AMT_MIN")));
      out.put("paymentMax", str(cm.get("AREA_SH_PAYMENT_AMT_MAX")));
      cityCache.put(area, new Cached(out, Instant.now()));
      return out;
    } catch (Exception e) {
      log.warn("도시데이터 {} 실패: {}", area, e.getMessage());
      // 실패도 1분 기억한다: 안 그러면 2초마다 오는 손님 화면 요청이 매번 다시 기다린다
      Map<String, Object> keep = c != null ? c.value() : Map.of();
      cityCache.put(area, new Cached(keep, Instant.now().minusSeconds(240)));
      return keep;
    }
  }

  /** 장소 하나의 지금 인파 단계만(citydata보다 가볍다). 모르면 빈 문자열. */
  public String crowd(String area) {
    if (!enabled()) return "";
    try {
      return str(first(call("citydata_ppltn", 1, 5, area).get("SeoulRtd.citydata_ppltn")).get("AREA_CONGEST_LVL"));
    } catch (Exception e) {
      return ""; // 한 곳이 실패해도 나머지는 보여 준다
    }
  }

  /** 지하철역 마스터(역 이름, 노선, 좌표). 노선 안에서는 역 번호 순서가 곧 운행 순서다. */
  @SuppressWarnings("unchecked")
  public List<Map<String, Object>> subwayStations() {
    return saved("subwayStationMaster", () -> {
      Map<String, Object> root = (Map<String, Object>) call("subwayStationMaster", 1, 1000, null).get("subwayStationMaster");
      return root == null ? List.of() : list(root.get("row"));
    });
  }

  /**
   * 잘 바뀌지 않는 목록(역 위치·역 코드)은 받을 때마다 data/seoul/에 남기고, 키가 없거나 호출이 실패하면
   * (해외 서버에서 막히는 경우 등) 남겨 둔 파일을 쓴다. 배포 이미지에는 받아 둔 파일을 함께 넣는다.
   */
  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> saved(String name, java.util.function.Supplier<List<Map<String, Object>>> fetch) {
    java.nio.file.Path f = java.nio.file.Path.of("data", "seoul", name + ".json");
    if (enabled()) {
      try {
        List<Map<String, Object>> got = fetch.get();
        if (!got.isEmpty()) {
          try {
            java.nio.file.Files.createDirectories(f.getParent());
            java.nio.file.Files.writeString(f, json.writeValueAsString(got), StandardCharsets.UTF_8);
          } catch (Exception ignored) {
          }
          return got;
        }
      } catch (Exception e) {
        log.warn("{} 호출 실패, 남겨 둔 파일을 써요: {}", name, e.getMessage());
      }
    }
    try {
      if (java.nio.file.Files.exists(f)) return json.readValue(java.nio.file.Files.readString(f, StandardCharsets.UTF_8), List.class);
    } catch (Exception e) {
      log.warn("{} 파일을 못 읽었어요: {}", name, e.getMessage());
    }
    return List.of();
  }

  /** 전체 지하철역의 역 코드(시간표 조회용): STATION_CD, STATION_NM, LINE_NUM(예: 05호선) */
  @SuppressWarnings("unchecked")
  public List<Map<String, Object>> stationCodes() {
    return saved("SearchSTNBySubwayLineInfo", () -> {
      Map<String, Object> root = (Map<String, Object>) call("SearchSTNBySubwayLineInfo", 1, 1000, null).get("SearchSTNBySubwayLineInfo");
      return root == null ? List.of() : list(root.get("row"));
    });
  }

  /**
   * 역 시간표(SearchSTNTimeTableByIDService). week 1 평일 2 토요일 3 휴일, inout 1 상행·내선 2 하행·외선.
   * 행마다 TRAIN_NO, ARRIVETIME, LEFTTIME, SUBWAYENAME(종착역). 자료가 없는 역은 빈 목록.
   */
  @SuppressWarnings("unchecked")
  public List<Map<String, Object>> timetable(String stationCd, int week, int inout) {
    if (!enabled() || !stationCd.matches("[0-9A-Za-z]+")) return List.of();
    Map<String, Object> res = call("SearchSTNTimeTableByIDService", 1, 1000, null, stationCd + "/" + week + "/" + inout);
    Map<String, Object> root = (Map<String, Object>) res.get("SearchSTNTimeTableByIDService");
    if (root == null) {
      Object err = res.get("RESULT");
      if (err instanceof Map<?, ?> m && String.valueOf(m.get("CODE")).startsWith("ERROR")) throw new IllegalStateException("시간표 호출 오류 " + m.get("CODE"));
      return List.of();
    }
    return list(root.get("row"));
  }

  /** 혼잡 단계를 숫자로: 여유 1, 보통 2, 약간 붐빔 3, 붐빔 4, 모르면 2 */
  public static int congestRank(String lvl) {
    if (lvl == null) return 2;
    return switch (lvl) {
      case "여유" -> 1;
      case "보통" -> 2;
      case "약간 붐빔" -> 3;
      case "붐빔" -> 4;
      default -> 2;
    };
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> first(Object o) {
    if (o instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?> m) return (Map<String, Object>) m;
    if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
    return Map.of();
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> list(Object o) {
    if (o instanceof List<?> l) return l.stream().filter(x -> x instanceof Map).map(x -> (Map<String, Object>) x).toList();
    return List.of();
  }
}
