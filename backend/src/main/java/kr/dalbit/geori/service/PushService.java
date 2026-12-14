package kr.dalbit.geori.service;

import tools.jackson.databind.json.JsonMapper;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import kr.dalbit.geori.domain.Event;
import kr.dalbit.geori.domain.Hold;
import kr.dalbit.geori.domain.PushSub;
import kr.dalbit.geori.domain.Station;
import kr.dalbit.geori.domain.Store;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.domain.Setting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 웹 푸시(F-C04, F-S06). 메시지는 RFC 8291(aes128gcm)로 암호화하고 VAPID(RFC 8292)로 서명해 브라우저 푸시 서비스로
 * 보낸다. 라이브러리 없이 JDK만 쓴다. VAPID 키는 처음 필요할 때 만들어 DB에 남긴다(DB가 비면 구독도 함께 비므로 맞물린다).
 */
@Service
public class PushService {
  private static final Logger log = LoggerFactory.getLogger(PushService.class);
  /** 행사 종료 알림 차례 간격(분, R-05) */
  public static final int WAVE_MIN = 10;
  /** VAPID 연락처. 개인 주소 대신 서비스 주소를 쓴다 */
  static final String SUBJECT = "https://dalbit-geori.vercel.app";
  /** 서버가 POST를 보내도 되는 브라우저 푸시 서비스(아무 주소로나 요청을 보내지 않게) */
  static final List<String> PUSH_HOSTS = List.of("fcm.googleapis.com", "updates.push.services.mozilla.com",
      "push.services.mozilla.com", ".push.apple.com", ".notify.windows.com");

  private final SettingRepo settings;
  private final PushSubRepo subs;
  private final HoldRepo holds;
  private final TripRepo trips;
  private final StoreRepo stores;
  private final StationRepo stations;
  private final JsonMapper json = JsonMapper.builder().build();
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final ExecutorService sender = Executors.newFixedThreadPool(4);
  private volatile KeyPair vapid;

  public PushService(SettingRepo settings, PushSubRepo subs, HoldRepo holds, TripRepo trips, StoreRepo stores, StationRepo stations) {
    this.trips = trips;
    this.stores = stores;
    this.stations = stations;
    this.settings = settings;
    this.subs = subs;
    this.holds = holds;
  }

  public static boolean allowedEndpoint(String endpoint) {
    try {
      URI u = URI.create(endpoint);
      String host = u.getHost();
      return "https".equals(u.getScheme()) && host != null && u.getPort() == -1
          && PUSH_HOSTS.stream().anyMatch(h -> h.startsWith(".") ? host.endsWith(h) : host.equals(h));
    } catch (Exception e) {
      return false;
    }
  }

  /** 화면이 구독할 때 쓰는 공개 키(65바이트 점, base64url) */
  public String publicKey() {
    return b64(raw((ECPublicKey) keys().getPublic()));
  }

  synchronized KeyPair keys() {
    if (vapid != null) return vapid;
    try {
      Setting pub = settings.findById("vapid_public").orElse(null), priv = settings.findById("vapid_private").orElse(null);
      if (pub != null && priv != null) {
        vapid = new KeyPair(publicKey(unb64(pub.settingValue)), privateKey(unb64(priv.settingValue)));
      } else {
        vapid = newKeyPair();
        save("vapid_public", b64(raw((ECPublicKey) vapid.getPublic())));
        save("vapid_private", b64(fixed(((ECPrivateKey) vapid.getPrivate()).getS())));
      }
      return vapid;
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private void save(String name, String value) {
    Setting s = new Setting();
    s.settingKey = name;
    s.settingValue = value;
    settings.save(s);
  }

  /** EventService.tick 안에서 부른다: 행사가 끝나면 차례대로 종료 알림. 미리 맡은 사람은 출발 확인 때문에 바로. */
  void tick(Event e, LocalDateTime now) {
    lastTrain(e, now);
    if (e.endedAt == null) return;
    for (PushSub s : subs.findByEventIdAndEndNotifiedFalse(e.id)) {
      boolean pre = holds.existsByEventIdAndDeviceIdAndPreHoldTrueAndStatusAndDepartedAtIsNull(e.id, s.deviceId, "held");
      if (!pre && now.isBefore(e.endedAt.plusMinutes((long) WAVE_MIN * s.wave))) continue;
      s.endNotified = true;
      if (pre) send(s, "행사가 끝났어요", "5분 안에 \"가게로 출발할게요\"를 눌러야 맡은 자리가 유지돼요", "/hold");
      else send(s, "행사가 끝났어요", "집 가는 길에 지금 앉을 수 있는 가게를 확인해 보세요", "/home");
    }
  }

  /** 막차 전 다시 알림(F-C11): 가게에 온 손님에게, 막차를 타려면 나서야 할 시각 5분 전에. 집 근처 가게는 막차 걱정이 없어 보내지 않는다. */
  void lastTrain(Event e, LocalDateTime now) {
    int nowMin = EventService.minutes(e, now);
    for (Hold h : holds.findByEventIdAndStatusAndLastTrainNotifiedFalse(e.id, "visited")) {
      Store s = stores.findById(h.storeId).orElse(null);
      Station dest = trips.findFirstByEventIdAndDeviceIdOrderByIdDesc(e.id, h.deviceId)
          .flatMap(t -> stations.findById(t.destStationId)).orElse(null);
      if (s == null || dest == null || dest.lastTrainMin == 0 || java.util.Objects.equals(s.stationId, dest.id)) {
        h.lastTrainNotified = true; // 막차 계산을 할 수 없거나 필요 없는 손님
        continue;
      }
      int leave = RecommendService.stayUntilMin(s, dest);
      if (nowMin < leave - LAST_TRAIN_LEAD_MIN) continue;
      h.lastTrainNotified = true;
      notifyDevice(e.id, h.deviceId, "곧 나서야 막차를 타요",
          kr.dalbit.geori.common.Util.hhmm(leave) + "에는 " + s.name + "에서 나서야 " + dest.name + "역 막차(" + kr.dalbit.geori.common.Util.hhmm(dest.lastTrainMin) + ")를 탈 수 있어요", "/hold");
    }
  }

  /** 막차 재알림을 나서야 할 시각 몇 분 전에 보낼지 */
  static final int LAST_TRAIN_LEAD_MIN = 5;

  /** 대기 줄에서 내 차례가 됐을 때(F-C14). */
  public void notifyDevice(Long eventId, String deviceId, String title, String body, String url) {
    subs.findFirstByEventIdAndDeviceId(eventId, deviceId).ifPresent(s -> send(s, title, body, url));
  }

  /** 사장님 알림: 그 가게를 구독한 모든 브라우저(사장님·직원 휴대폰)에 보낸다. 누르면 사장님 화면(/owner)이 열린다. */
  public void notifyStore(Long storeId, String title, String body) {
    for (PushSub s : subs.findByStoreId(storeId)) send(s, title, body, "/owner");
  }

  /** 시연 "처음으로": 종료 알림을 다시 보낼 수 있게 되돌린다. */
  public void resetEvent(Long eventId) {
    for (PushSub s : subs.findByEventId(eventId)) s.endNotified = false;
  }

  void send(PushSub s, String title, String body, String url) {
    String endpoint = s.endpoint, p256dh = s.p256dh, auth = s.auth;
    Long id = s.id;
    sender.submit(() -> {
      try {
        byte[] payload = json.writeValueAsBytes(Map.of("title", title, "body", body, "url", url));
        int code = post(endpoint, p256dh, auth, payload);
        if (code == 404 || code == 410) subs.deleteById(id); // 구독이 사라짐(앱 삭제, 권한 끔)
        else if (code >= 300) log.warn("웹 푸시 실패 {}: {}", code, URI.create(endpoint).getHost());
      } catch (Exception ex) {
        log.warn("웹 푸시 실패: {}", ex.getMessage());
      }
    });
  }

  int post(String endpoint, String p256dh, String auth, byte[] payload) throws Exception {
    if (!allowedEndpoint(endpoint)) return 410;
    byte[] uaRaw = unb64(p256dh);
    byte[] salt = new byte[16];
    new SecureRandom().nextBytes(salt);
    byte[] body = encrypt(payload, uaRaw, unb64(auth), newKeyPair(), salt);
    URI u = URI.create(endpoint);
    String jwt = vapidJwt(u.getScheme() + "://" + u.getHost(), Instant.now().plusSeconds(12 * 3600).getEpochSecond());
    HttpRequest req = HttpRequest.newBuilder(u).timeout(Duration.ofSeconds(10))
        .header("TTL", "600").header("Urgency", "high").header("Content-Encoding", "aes128gcm")
        .header("Content-Type", "application/octet-stream")
        .header("Authorization", "vapid t=" + jwt + ", k=" + publicKey())
        .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
    return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  String vapidJwt(String aud, long exp) throws GeneralSecurityException {
    String head = b64("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
    String claims = b64(("{\"aud\":\"" + aud + "\",\"exp\":" + exp + ",\"sub\":\"" + SUBJECT + "\"}").getBytes(StandardCharsets.UTF_8));
    Signature sig = Signature.getInstance("SHA256withECDSAinP1363Format");
    sig.initSign(keys().getPrivate());
    sig.update((head + "." + claims).getBytes(StandardCharsets.US_ASCII));
    return head + "." + claims + "." + b64(sig.sign());
  }

  /** RFC 8291: 레코드 하나짜리 aes128gcm 본문(헤더 + 암호문). as = 이번 메시지만 쓰는 서버 키. */
  static byte[] encrypt(byte[] plain, byte[] uaRaw, byte[] authSecret, KeyPair as, byte[] salt) throws GeneralSecurityException {
    byte[] asRaw = raw((ECPublicKey) as.getPublic());
    KeyAgreement ka = KeyAgreement.getInstance("ECDH");
    ka.init(as.getPrivate());
    ka.doPhase(publicKey(uaRaw), true);
    byte[] ecdh = ka.generateSecret();
    byte[] prkKey = hmac(authSecret, ecdh);
    byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaRaw, asRaw, new byte[] {1});
    byte[] ikm = hmac(prkKey, keyInfo);
    byte[] prk = hmac(salt, ikm);
    byte[] cek = java.util.Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), new byte[] {1})), 16);
    byte[] nonce = java.util.Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), new byte[] {1})), 12);
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
    byte[] cipher = c.doFinal(concat(plain, new byte[] {2})); // 2 = 마지막 레코드
    ByteBuffer head = ByteBuffer.allocate(16 + 4 + 1 + asRaw.length);
    head.put(salt).putInt(4096).put((byte) asRaw.length).put(asRaw);
    return concat(head.array(), cipher);
  }

  // ---------- 키와 바이트 도우미 ----------

  static ECParameterSpec p256() throws GeneralSecurityException {
    AlgorithmParameters p = AlgorithmParameters.getInstance("EC");
    p.init(new ECGenParameterSpec("secp256r1"));
    return p.getParameterSpec(ECParameterSpec.class);
  }

  static KeyPair newKeyPair() throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"));
    return g.generateKeyPair();
  }

  static ECPublicKey publicKey(byte[] raw) throws GeneralSecurityException {
    if (raw.length != 65 || raw[0] != 4) throw new InvalidKeyException("P-256 공개 키가 아니에요");
    ECPoint w = new ECPoint(new BigInteger(1, java.util.Arrays.copyOfRange(raw, 1, 33)), new BigInteger(1, java.util.Arrays.copyOfRange(raw, 33, 65)));
    return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, p256()));
  }

  static ECPrivateKey privateKey(byte[] d) throws GeneralSecurityException {
    return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, d), p256()));
  }

  static byte[] raw(ECPublicKey k) {
    return concat(new byte[] {4}, fixed(k.getW().getAffineX()), fixed(k.getW().getAffineY()));
  }

  /** 32바이트로 맞춘 부호 없는 정수 */
  static byte[] fixed(BigInteger n) {
    byte[] b = n.toByteArray(), out = new byte[32];
    int len = Math.min(b.length, 32);
    System.arraycopy(b, b.length - len, out, 32 - len, len);
    return out;
  }

  static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
    Mac m = Mac.getInstance("HmacSHA256");
    m.init(new SecretKeySpec(key, "HmacSHA256"));
    return m.doFinal(data);
  }

  static byte[] concat(byte[]... parts) {
    int n = 0;
    for (byte[] p : parts) n += p.length;
    ByteBuffer b = ByteBuffer.allocate(n);
    for (byte[] p : parts) b.put(p);
    return b.array();
  }

  static String b64(byte[] b) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  static byte[] unb64(String s) {
    return Base64.getUrlDecoder().decode(s.replace('+', '-').replace('/', '_').replace("=", ""));
  }
}
