package kr.dalbit.geori.api;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Map;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.domain.Event;
import kr.dalbit.geori.domain.PushSub;
import kr.dalbit.geori.domain.Repos.PushSubRepo;
import kr.dalbit.geori.service.ConsentService;
import kr.dalbit.geori.service.EventService;
import kr.dalbit.geori.service.PushService;
import kr.dalbit.geori.service.TasteService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 웹 푸시 구독 (C7, F-C04). 행사 종료와 대기 줄 내 차례를 화면이 닫혀 있어도 알린다. */
@RestController
@RequestMapping("/api/v1")
public class PushApi {
  private final PushService push;
  private final PushSubRepo subs;
  private final EventService events;
  private final ConsentService consents;
  private final TasteService taste;
  private final SecureRandom random = new SecureRandom();

  public PushApi(PushService push, PushSubRepo subs, EventService events, ConsentService consents, TasteService taste) {
    this.taste = taste;
    this.push = push;
    this.subs = subs;
    this.events = events;
    this.consents = consents;
  }

  @GetMapping("/push/key")
  public Map<String, Object> key() {
    return Map.of("publicKey", push.publicKey());
  }

  public record Keys(String p256dh, String auth) {}

  public record SubReq(String endpoint, Keys keys) {}

  @PutMapping("/events/{eventId}/push")
  @Transactional
  public Map<String, Object> subscribe(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId, @RequestBody SubReq req) {
    String d = CitizenApi.device(dev);
    consents.requireCitizen(d);
    Event e = events.get(eventId);
    if (req == null || req.endpoint() == null || req.endpoint().length() > 1000 || !PushService.allowedEndpoint(req.endpoint()))
      throw ApiException.bad("BAD_PUSH_ENDPOINT", "이 브라우저의 알림 주소를 쓸 수 없어요");
    if (req.keys() == null || !validKey(req.keys().p256dh(), 87, 88) || !validKey(req.keys().auth(), 22, 24))
      throw ApiException.bad("BAD_PUSH_KEY", "알림 키 형식이 맞지 않아요");
    PushSub s = subs.findFirstByEventIdAndDeviceId(e.id, d).orElseGet(() -> {
      PushSub n = new PushSub();
      n.eventId = e.id;
      n.deviceId = d;
      n.wave = random.nextInt(3); // 한꺼번에 몰리지 않게 셋으로 나눈다(R-05)
      n.createdAt = Instant.now();
      return n;
    });
    s.endpoint = req.endpoint();
    s.p256dh = req.keys().p256dh();
    s.auth = req.keys().auth();
    subs.save(s);
    return Map.of("wave", s.wave);
  }

  public record TasteReq(String endpoint, Keys keys, String taste) {}

  /** 취향 행사 알림 켜기: 장르와 시간대만 받는다(위치·이름은 받지 않는다). 켜자마자 지금 맞는 행사로 한 번 알린다 */
  @PutMapping("/taste/push")
  @Transactional
  public Map<String, Object> tasteOn(@RequestHeader("X-Device-Id") String dev, @RequestBody TasteReq req) {
    String d = CitizenApi.device(dev);
    consents.requireCitizen(d);
    check(new SubReq(req == null ? null : req.endpoint(), req == null ? null : req.keys()));
    if (req.taste() == null || !req.taste().matches("[a-z]+(,[a-z]+){0,5}\\|[낮저녁밤,]{0,12}\\|[낮저녁밤,]{0,12}"))
      throw ApiException.bad("BAD_TASTE", "좋아하는 행사를 하나 이상 골라 주세요");
    PushSub s = subs.findFirstByDeviceIdAndTasteIsNotNull(d).orElseGet(() -> {
      PushSub n = new PushSub();
      n.deviceId = d;
      n.createdAt = Instant.now();
      return n;
    });
    boolean changed = !req.taste().equals(s.taste);
    s.endpoint = req.endpoint();
    s.p256dh = req.keys().p256dh();
    s.auth = req.keys().auth();
    s.taste = req.taste();
    if (changed) s.seen = null;
    subs.save(s);
    return Map.of("matched", changed ? taste.notify(s, true) : 0);
  }

  @DeleteMapping("/taste/push")
  @Transactional
  public Map<String, Object> tasteOff(@RequestHeader("X-Device-Id") String dev) {
    subs.findFirstByDeviceIdAndTasteIsNotNull(CitizenApi.device(dev)).ifPresent(subs::delete);
    return Map.of("ok", true);
  }

  static void check(SubReq req) {
    if (req == null || req.endpoint() == null || req.endpoint().length() > 1000 || !PushService.allowedEndpoint(req.endpoint()))
      throw ApiException.bad("BAD_PUSH_ENDPOINT", "이 브라우저의 알림 주소를 쓸 수 없어요");
    if (req.keys() == null || !validKey(req.keys().p256dh(), 87, 88) || !validKey(req.keys().auth(), 22, 24))
      throw ApiException.bad("BAD_PUSH_KEY", "알림 키 형식이 맞지 않아요");
  }

  @DeleteMapping("/events/{eventId}/push")
  @Transactional
  public Map<String, Object> unsubscribe(@RequestHeader("X-Device-Id") String dev, @PathVariable Long eventId) {
    subs.findFirstByEventIdAndDeviceId(eventId, CitizenApi.device(dev)).ifPresent(subs::delete);
    return Map.of("ok", true);
  }

  /** base64url 키 길이 확인 (p256dh 65바이트 → 87자, auth 16바이트 → 22자, 패딩 허용) */
  static boolean validKey(String s, int min, int max) {
    return s != null && s.length() >= min && s.length() <= max && s.matches("[A-Za-z0-9_\\-+/=]+");
  }
}
