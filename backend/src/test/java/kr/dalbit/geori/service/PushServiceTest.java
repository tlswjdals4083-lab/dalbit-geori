package kr.dalbit.geori.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import org.junit.jupiter.api.Test;

/** 웹 푸시 암호화를 RFC 8291 5장의 예시 값과 바이트 단위로 맞춰 본다. */
class PushServiceTest {
  @Test
  void encryptMatchesRfc8291Example() throws Exception {
    KeyPair as = new KeyPair(
        PushService.publicKey(PushService.unb64("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8")),
        PushService.privateKey(PushService.unb64("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw")));
    byte[] body = PushService.encrypt(
        "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8),
        PushService.unb64("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"),
        PushService.unb64("BTBZMqHH6r4Tts7J_aSIgg"), as, PushService.unb64("DGv6ra1nlYgDCS1FRnbzlw"));
    assertEquals("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN",
        PushService.b64(body));
  }

  @Test
  void onlyBrowserPushServices() {
    assertTrue(PushService.allowedEndpoint("https://fcm.googleapis.com/fcm/send/abc"));
    assertTrue(PushService.allowedEndpoint("https://web.push.apple.com/QGx"));
    assertTrue(PushService.allowedEndpoint("https://updates.push.services.mozilla.com/wpush/v2/x"));
    assertFalse(PushService.allowedEndpoint("http://fcm.googleapis.com/x")); // https만
    assertFalse(PushService.allowedEndpoint("https://evil.example/fcm.googleapis.com"));
    assertFalse(PushService.allowedEndpoint("https://fcm.googleapis.com.evil.example/x"));
    assertFalse(PushService.allowedEndpoint("https://localhost:8080/api"));
    assertFalse(PushService.allowedEndpoint("https://fcm.googleapis.com:8443/x"));
  }
}
