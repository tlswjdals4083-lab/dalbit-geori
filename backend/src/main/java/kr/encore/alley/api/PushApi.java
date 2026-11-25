package kr.encore.alley.api;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Map;
import kr.encore.alley.common.ApiException;
import kr.encore.alley.domain.Event;
import kr.encore.alley.domain.PushSub;
import kr.encore.alley.domain.Repos.PushSubRepo;
import kr.encore.alley.service.ConsentService;
import kr.encore.alley.service.EventService;
import kr.encore.alley.service.PushService;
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
  private final SecureRandom random = new SecureRandom();

  public PushApi(PushService push, PushSubRepo subs, EventService events, ConsentService consents) {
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
