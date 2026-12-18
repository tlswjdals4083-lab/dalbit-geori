package kr.dalbit.geori.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import kr.dalbit.geori.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google AI Studio(Gemini) 호출. 키는 서버 설정(GEMINI_API_KEY)에만 두고 화면에는 결과 글만 보낸다.
 * 숫자는 부르는 쪽이 코드로 계산해 넘기고, AI는 그 숫자를 근거로 설명·추천 글만 쓴다(숫자를 지어내지 않게).
 * 같은 질문은 10분 동안 저장해 두고, 공개 시연 링크로 키를 다 쓰지 않게 대상별·전체 호출 수를 묶는다.
 */
@Service
public class AiService {
  private static final Logger log = LoggerFactory.getLogger(AiService.class);
  private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
  static final Duration CACHE = Duration.ofMinutes(10);
  /** 한 대상(가게·행사)이 1시간에 부를 수 있는 수, 서버 전체가 1시간에 부를 수 있는 수 */
  static final int PER_TARGET_HOUR = 20, ALL_HOUR = 300;

  private final String key;
  private final List<String> models;
  private volatile String workingModel;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final JsonMapper json = JsonMapper.builder().build();

  private record Cached(String text, Instant at) {}
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();
  private final Map<String, Deque<Instant>> calls = new ConcurrentHashMap<>();

  public AiService(@Value("${GEMINI_API_KEY:}") String key,
      // lite 모델이 먼저: 2026-12 기준 flash는 몰릴 때 503이나 60초 넘게 걸리고, lite는 3~8초
      @Value("${GEMINI_MODEL:gemini-3.5-flash-lite,gemini-flash-lite-latest,gemini-3.6-flash}") String models) {
    this.key = key == null ? "" : key.strip();
    this.models = Arrays.stream(models.split(",")).map(String::strip).filter(m -> !m.isEmpty()).toList();
  }

  public boolean enabled() {
    return !key.isEmpty();
  }

  /** 시스템 지시 + 질문으로 글 한 편. 키가 없으면 null. target은 호출 수를 묶는 단위(가게·행사). */
  public String write(String target, String system, String prompt) {
    if (!enabled()) return null;
    String cacheKey = Integer.toHexString((system + "\n" + prompt).hashCode()) + ":" + (system + prompt).length();
    Cached c = cache.get(cacheKey);
    if (c != null && c.at().plus(CACHE).isAfter(Instant.now())) return c.text();
    if (!allow(target, PER_TARGET_HOUR) || !allow("*", ALL_HOUR))
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "AI_RATE_LIMITED", "AI 요청이 많아요. 잠시 뒤 다시 해 주세요");
    String text = call(system, prompt);
    if (cache.size() > 500) cache.clear();
    cache.put(cacheKey, new Cached(text, Instant.now()));
    return text;
  }

  boolean allow(String target, int perHour) {
    Instant now = Instant.now();
    Deque<Instant> q = calls.computeIfAbsent(target, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(Duration.ofHours(1)))) q.pollFirst();
      if (q.size() >= perHour) return false;
      q.addLast(now);
      return true;
    }
  }

  /** 모델 후보를 차례로 시도한다(이름이 바뀌어 없는 모델이면 다음 후보). 성공한 모델은 기억해 두고 먼저 쓴다. */
  String call(String system, String prompt) {
    List<String> order = new ArrayList<>(models);
    if (workingModel != null) {
      order.remove(workingModel);
      order.add(0, workingModel);
    }
    Map<String, Object> body = Map.of(
        "systemInstruction", Map.of("parts", List.of(Map.of("text", system))),
        "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))),
        "generationConfig", Map.of("temperature", 0.6, "maxOutputTokens", 4096));
    String payload = json.writeValueAsString(body);
    boolean busy = false; // 어떤 모델이 몰리거나 늦어서 다음 모델로 넘어갔는지
    for (String model : order) {
      try {
        HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + model + ":generateContent"))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", key)
            .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() == 404) continue; // 없는 모델 이름
        if (res.statusCode() == 503 || res.statusCode() == 500) { // 모델이 몰림: 다음 모델로
          log.warn("Gemini {} 응답 {}, 다음 모델로", model, res.statusCode());
          busy = true;
          continue;
        }
        if (res.statusCode() == 429) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "AI_QUOTA", "AI 사용량이 다 찼어요. 잠시 뒤 다시 해 주세요");
        if (res.statusCode() != 200) {
          log.warn("Gemini {} 응답 {}", model, res.statusCode()); // 응답 본문에는 요청 내용이 섞일 수 있어 남기지 않는다
          throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "AI가 답하지 못했어요. 잠시 뒤 다시 해 주세요");
        }
        String text = text(json.readTree(res.body()));
        if (text.isBlank()) throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_EMPTY", "AI가 빈 답을 보냈어요. 다시 해 주세요");
        workingModel = model;
        return text.strip();
      } catch (ApiException ex) {
        throw ex;
      } catch (java.net.http.HttpTimeoutException ex) {
        log.warn("Gemini {} 20초 안에 답 없음, 다음 모델로", model);
        busy = true;
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "AI가 답하지 못했어요");
      } catch (Exception ex) {
        log.warn("Gemini {} 호출 실패: {}", model, ex.getClass().getSimpleName());
        throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "AI가 답하지 못했어요. 잠시 뒤 다시 해 주세요");
      }
    }
    if (busy) throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT", "AI 답이 늦어요. 잠시 뒤 다시 해 주세요");
    log.warn("Gemini 모델 후보 {}가 모두 없어요(GEMINI_MODEL로 바꿀 수 있음)", models);
    throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_NO_MODEL", "쓸 수 있는 AI 모델을 찾지 못했어요");
  }

  /** candidates[0].content.parts[*].text를 잇는다(생각 과정 부분은 뺀다) */
  public static String text(JsonNode root) {
    StringBuilder sb = new StringBuilder();
    JsonNode parts = root.path("candidates").path(0).path("content").path("parts");
    for (JsonNode p : parts) if (!p.path("thought").asBoolean(false)) sb.append(p.path("text").asString(""));
    return sb.toString();
  }
}
