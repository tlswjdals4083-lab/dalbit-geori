package kr.dalbit.geori.api;

import java.util.*;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.service.AiService;
import kr.dalbit.geori.service.EventService;
import kr.dalbit.geori.service.SeatService;
import kr.dalbit.geori.service.SettlementService;
import org.springframework.web.bind.annotation.*;

/**
 * 사장님 AI 도우미: 행사 맞춤 운영 팁, 반응 좋았던 혜택 추천, 매출 시뮬레이터.
 * 숫자(예상 팀 수·매출·수수료, 혜택별 방문)는 이 파일에서 앱 기록으로 계산하고, AI는 그 숫자를 근거로 글만 쓴다.
 * AI 키가 없거나 AI가 실패해도 숫자는 그대로 보여 준다.
 */
@RestController
@RequestMapping("/api/v1/merchant/ai")
public class MerchantAiApi {
  /** 1팀이 머무는 시간(분, 가정) */
  static final int STAY_MIN = 60;
  /** 기록이 없을 때 쓰는 가정: 비워 둔 테이블이 찰 비율, 혜택을 걸면 늘어나는 배수, 1팀 인원 */
  static final int MIN_VISITS = 3;
  static final double DEFAULT_FILL = 0.5, DEFAULT_LIFT = 1.2, DEFAULT_PARTY = 2.5;

  static final String SYSTEM = """
      너는 서울 골목 식당 사장님을 돕는 '달빛거리' 운영 도우미다. 큰 행사(공연·경기·축제)가 끝난 밤, 귀갓길 손님을 받는 가게다.
      규칙:
      - 한국어 존댓말, 짧고 쉬운 문장. 사장님이 바로 따라 할 수 있는 행동으로 쓴다.
      - 아래 '자료'에 있는 숫자만 쓴다. 새 숫자·통계·사례를 지어내지 않는다. 자료가 시연 데이터면 그렇다고 한 번 밝힌다.
      - 확실하지 않은 사실(가수의 곡 목록, 경기 결과 등)은 단정하지 말고 '확인해 보세요'로 쓴다.
      - 술을 무제한·무료로 주거나 과음을 부추기는 제안은 하지 않는다.
      - 마크다운 기호(#, *, **, 표)를 쓰지 않는다. 항목은 '• '로 시작하는 줄로 쓴다. 전체 600자 안.
      """;

  private final MerchantApi merchant;
  private final AiService ai;
  private final EventService events;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final HoldRepo holds;
  private final MenuRepo menus;
  private final ReviewRepo reviews;
  private final SettlementService settlement;

  public MerchantAiApi(MerchantApi merchant, AiService ai, EventService events, StoreRepo stores, StoreDayRepo days,
      HoldRepo holds, MenuRepo menus, ReviewRepo reviews, SettlementService settlement) {
    this.merchant = merchant;
    this.ai = ai;
    this.events = events;
    this.stores = stores;
    this.days = days;
    this.holds = holds;
    this.menus = menus;
    this.reviews = reviews;
    this.settlement = settlement;
  }

  /** 이 가게가 참여한 행사 한 번의 기록 */
  record Past(Event event, int freeTables, int turns, long visits, long holds) {}

  @GetMapping
  public Map<String, Object> status(@RequestHeader("X-Merchant-Token") String token) {
    merchant.auth(token, true);
    return Map.of("enabled", ai.enabled());
  }

  /** 행사 맞춤 운영 팁: 음악·화면, 메뉴·재료, 일손, 손님 응대 */
  @PostMapping("/tips")
  public Map<String, Object> tips(@RequestHeader("X-Merchant-Token") String token) {
    Store s = merchant.auth(token, true);
    Event e = merchant.storeEvent(s);
    String prompt = facts(s, e) + """

        요청: 오늘 행사에 맞춘 가게 운영 팁을 4~5개 주세요.
        - 첫 줄에 행사 이름으로 짐작되는 손님(어떤 공연·경기를 보고 오는지)을 한 줄로. 이름만으로 알 수 없으면 그렇다고 쓰기.
        - 둘째 줄에 자료의 '시간 계산' 숫자 그대로 준비 끝낼 시각과 권하는 라스트오더를 한 줄로(숫자를 새로 만들지 않기).
        - 음악이나 가게 TV 화면(예: 공연한 가수의 노래, 경기 하이라이트), 대표 메뉴·재료 준비, 일손·회전, 혜택 안내 중에서 고르기.
        - 음악이나 중계 화면을 권하면 마지막에 '매장 음악·중계는 저작권·중계권을 확인하세요' 한 줄을 붙이기.
        """;
    Map<String, Object> m = new LinkedHashMap<>(); // 키가 없으면 text가 null이라 Map.of는 못 쓴다
    m.put("text", text("store-" + s.id, prompt, m));
    return m;
  }

  /** 반응 좋았던 혜택: 행사마다 가게 혜택과 방문 수를 모아 보여 주고, AI가 이 가게에 맞는 혜택 문구를 추천 */
  @PostMapping("/deals")
  public Map<String, Object> deals(@RequestHeader("X-Merchant-Token") String token) {
    Store s = merchant.auth(token, true);
    Event e = merchant.storeEvent(s);
    List<Map<String, Object>> rows = dealRows();
    StringBuilder sb = new StringBuilder(facts(s, e)).append("\n\n다른 가게 혜택과 행사당 방문 확인 팀(앱 기록, 많은 순):\n");
    rows.stream().limit(12).forEach(r -> sb.append("- ").append(r.get("benefit")).append(" / ").append(r.get("category"))
        .append(" / 행사당 ").append(r.get("visitsPerEvent")).append("팀\n"));
    sb.append("""

        요청: 이 가게에 맞는 혜택 문구 3개를 추천해 주세요.
        - 각 줄: '• 혜택 문구(40자 안) — 왜 좋은지 한 줄(위 기록에서 근거)'.
        - 행사 손님에게만, 계산할 때 앱 화면을 보여 주면 받는 혜택이어야 해요. 술을 무료·무제한으로 주는 혜택은 안 돼요.
        """);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("rows", rows.stream().limit(5).toList());
    String text = text("store-" + s.id, sb.toString(), m);
    if (text != null) // 금지어가 든 줄은 빼고 보여 준다(사장님이 그대로 옮겨 쓸 수 있어서)
      text = String.join("\n", text.lines().filter(l -> MerchantApi.BANNED.stream().noneMatch(l::contains)).toList());
    m.put("text", text);
    return m;
  }

  public record ChatMsg(String role, String text) {}
  public record ChatReq(List<ChatMsg> messages) {}
  static final int CHAT_TURNS = 12, CHAT_CHARS = 300;

  /** 사장님이 직접 묻는 대화: 가게 정보·오늘 행사 자료와 지난 대화(화면이 들고 있다가 보냄)로 답한다. 대화는 서버에 남기지 않는다 */
  @PostMapping("/chat")
  public Map<String, Object> chat(@RequestHeader("X-Merchant-Token") String token, @RequestBody ChatReq req) {
    Store s = merchant.auth(token, true);
    List<ChatMsg> msgs = req == null || req.messages() == null ? List.of() : req.messages();
    if (msgs.isEmpty() || msgs.size() > CHAT_TURNS * 2 || !"me".equals(msgs.get(msgs.size() - 1).role()))
      throw ApiException.bad("BAD_CHAT", "질문을 써 주세요");
    msgs = msgs.subList(Math.max(0, msgs.size() - CHAT_TURNS), msgs.size()); // 최근 대화만 보낸다
    StringBuilder sb = new StringBuilder(facts(s, merchant.storeEvent(s))).append("\n\n지금까지 대화:\n");
    for (ChatMsg m : msgs) {
      String text = m.text() == null ? "" : m.text().strip();
      if (text.isEmpty() || ("me".equals(m.role()) && text.length() > CHAT_CHARS))
        throw ApiException.bad("BAD_CHAT", "질문은 " + CHAT_CHARS + "자까지 쓸 수 있어요");
      sb.append("me".equals(m.role()) ? "사장님: " : "도우미: ").append(text.length() > 800 ? text.substring(0, 800) : text).append('\n');
    }
    sb.append("""

        요청: 사장님의 마지막 말에 답해 주세요.
        - 가게 운영·손님 맞이·메뉴·혜택·오늘 행사에 관한 질문이면 자료를 근거로 4줄 안에서 답하기. 자료에 없는 숫자는 만들지 않기.
        - 가게 운영과 관계없는 질문이면 한 줄로 정중히 가게 운영 질문을 부탁하기.
        - 사장님이 세금·법률·위생 규정을 물었을 때만 구청이나 전문가에게 확인하라고 덧붙이기.
        """);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("text", text("chat-" + s.id, sb.toString(), m)); // 운영 팁과 따로 세어 대화가 팁을 막지 않게
    return m;
  }

  public record SalesReq(Integer tables, Integer discountPct) {}

  /** 매출 시뮬레이터: 비워 둘 테이블과 할인율로 오늘 예상 팀·매출·수수료. 계산은 코드, 설명은 AI */
  @PostMapping("/sales")
  public Map<String, Object> sales(@RequestHeader("X-Merchant-Token") String token, @RequestBody SalesReq req) {
    Store s = merchant.auth(token, true);
    Event e = merchant.storeEvent(s);
    List<Past> past = past(s).stream().filter(p -> p.event().endedAt != null).toList(); // 끝난 행사만: 아직 안 한 행사의 0팀은 기록이 아님
    int tables = Math.max(1, Math.min(Math.max(1, s.tableCount), req.tables() == null ? 3 : req.tables()));
    int discount = Math.max(0, Math.min(30, req.discountPct() == null ? 10 : req.discountPct()));
    int turns = turns(e, s);
    long seatSlots = past.stream().mapToLong(p -> (long) p.freeTables() * p.turns()).sum();
    long visits = past.stream().mapToLong(Past::visits).sum();
    Double fillSeen = seatSlots == 0 || visits < MIN_VISITS ? null : (double) visits / seatSlots; // 방문이 너무 적으면 가정값
    Double liftSeen = lift();
    double party = holds.findAll().stream().mapToInt(h -> h.partySize).filter(n -> n > 0).average().orElse(DEFAULT_PARTY);
    boolean free = past.stream().noneMatch(p -> p.visits() > 0 && before(p.event(), e));
    Sim sim = simulate(tables, turns, fillSeen, liftSeen, party, s.avgPrice, discount, free);

    List<String> assume = new ArrayList<>();
    assume.add("한 팀이 " + STAY_MIN + "분 머문다고 보고, 행사 종료부터 라스트오더까지 테이블당 " + turns + "번 받아요");
    assume.add(fillSeen == null ? "이 가게 기록이 아직 없어 비워 둔 테이블의 " + pct(DEFAULT_FILL) + "가 찬다고 가정했어요"
        : "지난 행사에서 비워 둔 자리의 " + pct(sim.fill()) + "가 찼어요(앱 방문 기록)");
    assume.add(liftSeen == null ? "혜택을 걸면 손님이 " + pct(DEFAULT_LIFT - 1) + " 더 온다고 가정했어요"
        : "혜택을 건 가게는 안 건 가게보다 테이블당 방문이 " + pct(sim.lift() - 1) + " 많았어요(앱 기록)");
    assume.add("한 팀 평균 " + String.format("%.1f", party) + "명, 1인 평균 " + String.format("%,d", s.avgPrice) + "원");
    assume.add(free ? "이 가게 첫 행사라 수수료는 무료예요" : "수수료는 방문 확인 1팀당 " + String.format("%,d", SettlementService.FEE_PER_TEAM) + "원이에요");

    Map<String, Object> m = new LinkedHashMap<>();
    m.put("tables", tables);
    m.put("discountPct", discount);
    m.put("scenarios", sim.rows());
    m.put("assumptions", assume);
    m.put("demo", "simulation".equals(e.mode));
    String prompt = facts(s, e) + "\n\n매출 시뮬레이션(코드로 계산한 값):\n" + sim.rows() + "\n가정:\n- " + String.join("\n- ", assume) + """

        요청: 이 숫자를 사장님께 풀어 설명해 주세요(3~4줄).
        - 할인을 하면 손님은 몇 팀 늘고 남는 돈은 어떻게 달라지는지 비교.
        - 비워 둘 테이블 수나 할인율을 어떻게 정하면 좋을지 한 가지 제안.
        - 이것은 추정이라는 점을 한 번 밝히기.
        """;
    m.put("text", text("store-" + s.id, prompt, m));
    return m;
  }

  public record Sim(double fill, double lift, List<Map<String, Object>> rows) {}

  /** 순수 계산: 할인 없음과 할인 있음 두 경우의 예상 팀·인원·매출·할인액·수수료·남는 돈 */
  static Sim simulate(int tables, int turns, Double fillSeen, Double liftSeen, double party, int avgPrice, int discountPct, boolean free) {
    double fill = clamp(fillSeen == null ? DEFAULT_FILL : fillSeen, 0.1, 0.95);
    double lift = clamp(liftSeen == null ? DEFAULT_LIFT : liftSeen, 1.0, 1.6);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (int d : discountPct > 0 ? new int[] {0, discountPct} : new int[] {0}) {
      double f = d > 0 ? Math.min(0.95, fill * lift) : fill;
      long teams = Math.round(tables * turns * f);
      long people = Math.round(teams * party);
      long sales = people * avgPrice;
      long off = Math.round(sales * d / 100.0);
      long fee = free ? 0 : teams * SettlementService.FEE_PER_TEAM;
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("label", d == 0 ? "혜택 없음" : d + "% 할인");
      r.put("teams", teams);
      r.put("people", people);
      r.put("sales", sales);
      r.put("discount", off);
      r.put("fee", fee);
      r.put("net", sales - off - fee);
      rows.add(r);
    }
    return new Sim(fill, lift, rows);
  }

  static double clamp(double v, double lo, double hi) {
    return Math.max(lo, Math.min(hi, v));
  }

  static String pct(double v) {
    return Math.round(v * 100) + "%";
  }

  static boolean before(Event a, Event b) {
    return a.serviceDate.isBefore(b.serviceDate) || (a.serviceDate.equals(b.serviceDate) && a.id < b.id);
  }

  /** 행사 종료부터 라스트오더까지 한 테이블에 받을 수 있는 팀 수(1~3) */
  static int turns(Event e, Store s) {
    int end = e.scheduledEnd == null ? s.lastOrderMin - STAY_MIN : EventService.minutes(e, e.scheduledEnd);
    return (int) clamp((s.lastOrderMin - end) / STAY_MIN, 1, 3);
  }

  /** 이 가게가 받겠다고 한 행사들의 기록 */
  List<Past> past(Store s) {
    List<Past> out = new ArrayList<>();
    for (Event e : events.all()) {
      StoreDay d = days.findByEventIdAndStoreId(e.id, s.id).orElse(null);
      if (d == null || !"accept".equals(d.reply)) continue;
      int free = d.repliedFreeTables >= 0 ? d.repliedFreeTables : d.freeTables;
      long h = holds.findByEventId(e.id).stream().filter(x -> x.storeId.equals(s.id)).count();
      out.add(new Past(e, free, turns(e, s), settlement.line(e, s).visits(), h));
    }
    return out;
  }

  /** 혜택을 건 가게와 안 건 가게의 테이블당 방문 비율. 비교할 기록이 모자라면 null */
  Double lift() {
    double[] with = new double[2], without = new double[2]; // [방문, 비워 둔 테이블]
    for (Event e : events.all())
      for (StoreDay d : days.findByEventId(e.id)) {
        if (!"accept".equals(d.reply) || d.freeTables <= 0) continue;
        Store s = stores.findById(d.storeId).orElse(null);
        if (s == null) continue;
        double[] g = s.benefitText == null || s.benefitText.isBlank() ? without : with;
        g[0] += settlement.line(e, s).visits();
        g[1] += d.repliedFreeTables >= 0 ? d.repliedFreeTables : d.freeTables;
      }
    if (with[1] < 3 || without[1] < 3 || without[0] == 0) return null;
    return (with[0] / with[1]) / (without[0] / without[1]);
  }

  /**
   * 행사마다 가게 혜택과 방문 확인 팀(많은 순).
   * shortcut: 가게의 지금 혜택 문구로 묶는다(행사별 혜택 이력은 저장하지 않음), 혜택을 바꾸는 가게가 늘면 StoreDay에 혜택을 남길 것.
   */
  List<Map<String, Object>> dealRows() {
    Map<Long, long[]> byStore = new HashMap<>(); // [방문, 참여 행사 수]
    for (Event e : events.all())
      for (StoreDay d : days.findByEventId(e.id)) {
        if (!"accept".equals(d.reply)) continue;
        long[] v = byStore.computeIfAbsent(d.storeId, k -> new long[2]);
        stores.findById(d.storeId).ifPresent(s -> v[0] += settlement.line(e, s).visits());
        v[1]++;
      }
    List<Map<String, Object>> rows = new ArrayList<>();
    byStore.forEach((id, v) -> stores.findById(id).filter(s -> s.benefitText != null && !s.benefitText.isBlank() && !s.benefitHidden)
        .ifPresent(s -> {
          Map<String, Object> r = new LinkedHashMap<>();
          r.put("benefit", s.benefitText);
          r.put("category", s.category);
          r.put("visitsPerEvent", Math.round(v[0] * 10.0 / v[1]) / 10.0);
          rows.add(r);
        }));
    rows.sort(Comparator.comparingDouble((Map<String, Object> r) -> (double) r.get("visitsPerEvent")).reversed());
    return rows;
  }

  /** 행사 날 시간표: {가는 시간, 첫 손님 도착, 준비 끝낼 시각(도착 30분 전), 두 번 받으려면 라스트오더} (분, 자정 넘으면 1440+) */
  static int[] hours(Event e, Store s) {
    int travel = SeatService.walkFromVenue(e, s), arrive = PreBookApi.bookAtMin(e, s, -1);
    return new int[] {travel, arrive, arrive - 30, arrive + STAY_MIN * 2};
  }

  static String clock(int min) {
    return min >= 1440 ? "새벽 " + Util.hhmm(min - 1440) : Util.hhmm(min);
  }

  /** AI에게 줄 가게·행사 자료(손님 개인정보는 넣지 않는다) */
  /** 라스트오더가 자정을 넘으면 "새벽 1:30"처럼 쓴다(25:30을 AI가 그대로 옮기지 않게) */
  String facts(Store s, Event e) {
    StringBuilder sb = new StringBuilder("자료").append("simulation".equals(e.mode) ? "(시연 데이터)" : "").append(":\n");
    sb.append("- 가게: ").append(s.name).append(", ").append(s.category).append(", 테이블 ").append(s.tableCount).append("개, 1인 평균 ")
        .append(String.format("%,d", s.avgPrice)).append("원, 라스트오더 ").append(s.lastOrderMin >= 1440 ? "새벽 " + Util.hhmm(s.lastOrderMin - 1440) : Util.hhmm(s.lastOrderMin)).append('\n');
    List<String> kw = MerchantApi.keywordList(s);
    if (!kw.isEmpty()) sb.append("- 분위기·특징: ").append(String.join(", ", kw)).append('\n');
    List<String> sig = menus.findByStoreIdOrderBySortOrderAsc(s.id).stream().limit(5).map(x -> x.name + (x.signature ? "(대표)" : "")).toList();
    if (!sig.isEmpty()) sb.append("- 메뉴: ").append(String.join(", ", sig)).append('\n');
    sb.append("- 지금 혜택: ").append(s.benefitText == null || s.benefitText.isBlank() ? "없음" : s.benefitText).append('\n');
    sb.append("- 오늘 행사: ").append(e.name).append(", ").append(e.venueName).append(", ").append(e.serviceDate)
        .append(e.scheduledEnd == null ? "" : ", " + EventService.hhmm(e, e.scheduledEnd) + " 종료 예정").append('\n');
    if (e.scheduledEnd != null) {
      int[] h = hours(e, s);
      sb.append("- 시간 계산(코드): 행사장에서 가게까지 약 ").append(h[0]).append("분, 첫 행사 손님 도착 ").append(clock(h[1]))
          .append(", 준비 끝낼 시각 ").append(clock(h[2])).append(", 행사 손님을 두 번 받으려면 라스트오더 ").append(clock(h[3])).append(" 이후")
          .append(s.lastOrderMin >= h[3] ? "(지금 라스트오더로 충분)" : "(지금 라스트오더보다 늦음)").append('\n');
    }
    for (Past p : past(s))
      sb.append("- 지난 기록: ").append(p.event().name).append(" 비워 둔 테이블 ").append(p.freeTables()).append("개, 자리 맡은 팀 ")
          .append(p.holds()).append(", 방문 확인 ").append(p.visits()).append("팀\n");
    long n = reviews.countByStoreId(s.id);
    if (n > 0) {
      sb.append("- 리뷰 ").append(n).append("개, 평균 ").append(Math.round(reviews.avgRating(s.id) * 10) / 10.0).append("점. 최근: ");
      sb.append(String.join(" / ", reviews.findTop20ByStoreIdOrderByIdDesc(s.id).stream().map(r -> r.text)
          .filter(t -> t != null && !t.isBlank()).limit(5).toList())).append('\n');
    }
    return sb.toString();
  }

  /** AI 글. 키가 없으면 null(화면은 숫자만), 실패하면 이유를 담은 오류 */
  String text(String target, String prompt) {
    return ai.write(target, SYSTEM, prompt);
  }

  /** 숫자와 함께 보여 주는 AI 글: 실패해도 숫자는 보이게 오류 문구만 m에 담는다 */
  String text(String target, String prompt, Map<String, Object> m) {
    try {
      return text(target, prompt);
    } catch (ApiException ex) {
      m.put("aiError", ex.getMessage());
      return null;
    }
  }
}
