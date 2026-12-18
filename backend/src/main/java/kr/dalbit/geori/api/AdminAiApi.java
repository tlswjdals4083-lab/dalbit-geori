package kr.dalbit.geori.api;

import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.domain.Event;
import kr.dalbit.geori.service.AiService;
import kr.dalbit.geori.service.EventService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/**
 * 구청 AI 보고서: 행정 화면에 이미 있는 집계(요약 지표, 참여 가게, 분산 혜택 효과, 정산)를 그대로 넘기고
 * AI는 해석과 다음 행사 제안만 쓴다. 숫자는 집계에서 온 것만 쓰게 한다.
 */
@RestController
@RequestMapping("/api/v1/admin/events/{eventId}/ai-report")
public class AdminAiApi {
  static final String SYSTEM = """
      너는 서울시·자치구 야간경제 담당 공무원을 돕는 '달빛거리' 행사 분석 도우미다.
      달빛거리는 큰 행사가 끝난 밤 사람들을 역 앞 대신 귀갓길 골목 식당으로 나눠 보내는 서비스다.
      규칙:
      - 한국어, 보고서체(~함, ~임)로 짧게. 전체 900자 안.
      - 아래 '집계'에 있는 숫자만 쓴다. 새 숫자·통계·원인을 지어내지 않는다. 근거가 모자라면 '판단 자료 부족'이라고 쓴다.
      - 집계가 시연 데이터면 첫 줄에 '시연 데이터 기준'이라고 밝힌다.
      - 마크다운 기호(#, *, **, 표)를 쓰지 않는다.
      - 다음 네 부분을 이 제목 그대로, 각 제목은 한 줄로 쓰고 아래에 '• '로 시작하는 줄을 단다:
        한 줄 요약 / 잘된 점 / 아쉬운 점 / 다음 행사 제안
      """;

  private final AdminApi admin;
  private final AiService ai;
  private final EventService events;
  private final JsonMapper json = JsonMapper.builder().build();

  public AdminAiApi(AdminApi admin, AiService ai, EventService events) {
    this.admin = admin;
    this.ai = ai;
    this.events = events;
  }

  @GetMapping
  public Map<String, Object> status(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    admin.view(auth);
    return Map.of("enabled", ai.enabled());
  }

  @PostMapping
  public Map<String, Object> report(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long eventId) {
    admin.view(auth);
    if (!ai.enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_OFF", "AI 키가 설정되지 않았어요");
    Event e = events.get(eventId);
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("행사", Map.of("이름", e.name, "장소", e.venueName, "날짜", e.serviceDate.toString(),
        "시연 데이터", "simulation".equals(e.mode), "예정 종료", String.valueOf(EventService.hhmm(e, e.scheduledEnd)),
        "실제 종료", String.valueOf(EventService.hhmm(e, e.endedAt))));
    Map<String, Object> summary = admin.summary(auth, eventId);
    data.put("요약 지표", summary.get("kpis"));
    data.put("역별 승차(직전 같은 요일 대비)", summary.get("stations"));
    // 응답한 가게만, 위치 좌표는 빼고
    data.put("참여 가게", admin.eventStores(auth, eventId).stream().filter(m -> m.get("reply") != null)
        .map(m -> Map.of("가게", m.get("name"), "응답", m.get("reply"), "남은 자리", m.get("available"), "방문", m.get("visits"),
            "받기 멈춤 횟수", m.get("pauseCount")))
        .toList());
    // true/false를 그대로 넘기면 AI가 'false임'처럼 옮겨 써서, 사람이 읽는 말로 바꿔 넘긴다
    Map<String, Object> ex = new LinkedHashMap<>(admin.experiment(auth, eventId));
    ex.put("효과 비교 실험", Boolean.TRUE.equals(ex.remove("on")) ? "켜짐(손님 절반에게만 혜택을 보여 비교 중)" : "꺼짐(모든 손님이 혜택을 봄, 비교 자료 없음)");
    data.put("분산 혜택 효과", ex);
    data.put("정산", admin.settlement(auth, eventId));
    String prompt = "집계(JSON):\n" + json.writeValueAsString(data) + "\n\n요청: 이 행사의 결과 보고서 초안을 써 주세요.";
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("text", ai.write("event-" + eventId, SYSTEM, prompt));
    m.put("demo", "simulation".equals(e.mode));
    return m;
  }
}
