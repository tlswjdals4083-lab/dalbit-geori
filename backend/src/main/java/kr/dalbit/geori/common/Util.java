package kr.dalbit.geori.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

public final class Util {
  /** "3번 출구"면 "여의도역 3번 출구", 출구 이름에 역이 들어 있으면("여의나루 3번 출구") "여의나루역 3번 출구" */
  public static String exitLabel(String stationName, String exitName) {
    if (exitName == null || exitName.isBlank()) return stationName + "역";
    if (Character.isDigit(exitName.charAt(0))) return stationName + "역 " + exitName;
    return exitName.contains("역 ") ? exitName : exitName.replaceFirst(" ", "역 ");
  }

  private Util() {}

  private static final SecureRandom RANDOM = new SecureRandom();

  /** 상인 링크 토큰은 원문 대신 SHA-256 해시만 저장한다. */
  public static String sha256(String s) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** 가게 방문 확인 QR 값: 번호만으로는 알아낼 수 없게 임의 문자를 붙인다. */
  public static String storeQr(Long storeId) {
    return "S" + storeId + "-" + randomToken().substring(0, 12);
  }

  public static String randomToken() {
    byte[] b = new byte[24];
    RANDOM.nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  /** 서비스일 기준 분을 "24:28" 형태로. */
  public static String hhmm(int minutes) {
    return String.format("%02d:%02d", minutes / 60, minutes % 60);
  }

  /** 두 좌표 사이 거리(m). PostGIS 대신 서버에서 계산한다. */
  public static double meters(double lat1, double lng1, double lat2, double lng2) {
    double r = 6371000, p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
    double dp = p2 - p1, dl = Math.toRadians(lng2 - lng1);
    double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
    return 2 * r * Math.asin(Math.sqrt(a));
  }

  /** 2026 서울 달빛야장 6곳(2026.9.14 선정). 이름, 상권 중심 좌표 */
  static final Object[][] MOON_MARKETS = {
    {"건대맛의거리", 37.5410, 127.0680}, {"상봉먹자골목", 37.5960, 127.0860}, {"창동역 상점가", 37.6531, 127.0477},
    {"사당1동 먹자골목", 37.4815, 126.9790}, {"사당오락 달빛야장", 37.4745, 126.9815}, {"신사 세로수길", 37.5205, 127.0225}};

  /**
   * 달빛상품권을 쓸 수 있는 가게면 달빛야장 상권 이름, 아니면 null.
   * 달빛상품권은 달빛야장 행정동의 서울사랑상품권 가맹점에서 17~24시에 쓴다.
   * shortcut: 행정동 경계 대신 상권 중심 600m로 어림한다, 가게 행정동을 저장하게 되면 그걸로 바꾼다
   */
  public static String moonMarket(double lat, double lng, String keywords) {
    if (keywords == null || !keywords.contains("서울사랑상품권")) return null;
    for (Object[] m : MOON_MARKETS) if (meters(lat, lng, (double) m[1], (double) m[2]) <= 600) return (String) m[0];
    return null;
  }

  public static boolean isUuid(String s) {
    return s != null && s.matches("[0-9a-fA-F-]{36}");
  }
}
