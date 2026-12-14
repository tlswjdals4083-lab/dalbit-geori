package kr.dalbit.geori.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 시연용 데이터. DB가 비어 있을 때 한 번만 넣는다.
 *
 * <p>막차 시각, 탑승 시간, 가게는 모두 시연값이다(가게 이름은 가상). 실제 막차는 서울 열린데이터광장
 * SearchLastTrainTimeByIDService로 바꿔 넣는다. 역별 승차 배수와 달빛야장 후보 숫자는 기획 단계에서 분석한
 * 실제 값이다.
 *
 * <p>개발용 로그인 정보(배포 전 반드시 바꿀 것): 행정 기본 계정 admin / encore-demo-2026(.env에 ADMIN_LOGIN_ID·ADMIN_PASSWORD가 있으면 서버가 뜰 때 그 값으로 바뀜), 상인 링크 토큰 demo-store-{가게ID}
 */
@Component
@ConditionalOnProperty(name = "app.seed-demo", havingValue = "true", matchIfMissing = true)
public class DemoSeeder implements CommandLineRunner {
  private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
  static final String ADMIN_PASSWORD = "encore-demo-2026";

  private final EventRepo events;
  private final StationRepo stations;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final MerchantLinkRepo links;
  private final QueueRepo queue;
  private final AdminUserRepo admins;
  private final StationStatRepo stats;
  private final SiteRepo sites;
  private final ConsentRepo consents;
  private final MenuRepo menus;
  private final ReviewRepo reviews;

  public DemoSeeder(EventRepo events, StationRepo stations, StoreRepo stores, StoreDayRepo days,
      MerchantLinkRepo links, QueueRepo queue, AdminUserRepo admins, StationStatRepo stats,
      SiteRepo sites, ConsentRepo consents, MenuRepo menus, ReviewRepo reviews) {
    this.events = events;
    this.stations = stations;
    this.stores = stores;
    this.days = days;
    this.links = links;
    this.queue = queue;
    this.admins = admins;
    this.stats = stats;
    this.sites = sites;
    this.consents = consents;
    this.menus = menus;
    this.reviews = reviews;
  }

  @Override
  @Transactional
  public void run(String... args) {
    if (events.count() > 0) return;

    String c5 = "#996CAC", c9 = "#BDB092";
    Station yeouido = station("여의도", "5호선", c5, 37.5216, 126.9244, 0, 0);
    station("신길", "5호선", c5, 37.5170, 126.9177, 1468, 2);
    station("영등포구청", "5호선", c5, 37.5255, 126.8966, 1462, 6);
    station("까치산", "5호선", c5, 37.5317, 126.8466, 1450, 16);
    station("김포공항", "5호선", c5, 37.5622, 126.8013, 1435, 24);
    station("광화문", "5호선", c5, 37.5710, 126.9768, 1475, 14);
    station("왕십리", "5호선", c5, 37.5612, 127.0371, 1470, 24);
    station("군자", "5호선", c5, 37.5571, 127.0794, 1460, 30);
    station("상일동", "5호선", c5, 37.5567, 127.1667, 1445, 44);
    station("노량진", "9호선", c9, 37.5133, 126.9426, 1478, 4);
    station("고속터미널", "9호선", c9, 37.5049, 127.0049, 1470, 12);
    station("신논현", "9호선", c9, 37.5045, 127.0250, 1468, 15);
    station("당산", "9호선", c9, 37.5338, 126.9024, 1480, 5);
    Long singil = stations.findAll().stream().filter(s -> s.name.equals("신길")).findFirst().get().id;
    Long dangsan = stations.findAll().stream().filter(s -> s.name.equals("당산")).findFirst().get().id;

    Event e = new Event();
    e.name = "2026 여의도 불꽃축제 (시연)";
    e.serviceDate = LocalDate.of(2026, 9, 5);
    e.venueName = "여의도 한강공원";
    e.venueLat = 37.5266;
    e.venueLng = 126.9341;
    e.originStationId = yeouido.id;
    e.cityArea = "여의도한강공원";
    e.originCityArea = "여의도";
    e.scheduledEnd = LocalDateTime.of(2026, 9, 5, 21, 30);
    e.scenarioEndAt = LocalDateTime.of(2026, 9, 5, 21, 34);
    e.mode = "simulation";
    e.simOriginAt = LocalDateTime.of(2026, 9, 5, 21, 0);
    e.simAnchorVirtual = e.simOriginAt;
    e.simAnchorReal = Instant.now();
    e.simPaused = true;
    e.simSpeed = 10;
    events.save(e);

    // 가게: 이름은 가상, 위치는 행사 권역 근처. {이름, 업종, 소개, 테이블, 라스트오더(분), 혜택, 역, 출구, 도보(분), 응답, 빈 테이블}
    Object[][] rows = {
      {"골목순댓국", "한식", "1986년부터 한자리, 순댓국과 수육", 8, 1410, "불꽃쇼 끝나고 1시간 동안 음식 10%", yeouido.id, "3번 출구", 4, "accept", 2, 37.5224, 126.9262},
      {"여의포차", "포차", "어묵탕과 계란말이가 나오는 실내 포차", 10, 1440, "2인 이상 어묵탕 서비스", yeouido.id, "5번 출구", 6, "accept", 4, 37.5203, 126.9268},
      {"샛강호프", "호프", "생맥주와 치킨, 단체석 있음", 6, 1425, null, yeouido.id, "1번 출구", 5, "accept", 3, 37.5197, 126.9229},
      {"대방어집", "횟집", "제철 회와 매운탕", 5, 1410, null, yeouido.id, "4번 출구", 7, null, 0, 37.5232, 126.9281},
      {"국회단골고깃집", "고깃집", "숯불 돼지갈비, 점심엔 백반", 10, 1420, "2인 이상 된장찌개 서비스", yeouido.id, "6번 출구", 8, "accept", 0, 37.5247, 126.9218},
      {"여의도분식", "분식", "떡볶이와 김밥", 4, 1380, null, yeouido.id, "2번 출구", 3, "decline", 0, 37.5211, 126.9236},
      {"신길호프", "호프", "동네 사랑방 같은 호프집", 6, 1500, "22:10 이후 오면 15%", singil, "1번 출구", 3, "accept", 4, 37.5178, 126.9165},
      {"신길분식", "분식", "늦게까지 여는 분식집", 4, 1410, "음식 하나 서비스", singil, "2번 출구", 6, "accept", 1, 37.5160, 126.9190},
      {"나루포차", "포차", "한강 바람 맞으며 한잔, 야외 테이블", 8, 1440, "불꽃쇼 끝나고 첫 주문 어묵탕 반값", yeouido.id, "여의나루 2번 출구", 3, "accept", 3, 37.5280, 126.9318},
      {"한강치킨", "호프", "바삭한 옛날 통닭과 생맥주", 6, 1440, null, yeouido.id, "여의나루 3번 출구", 4, "accept", 2, 37.5259, 126.9315},
      {"당산닭갈비", "닭갈비", "철판 닭갈비와 볶음밥", 7, 1440, null, dangsan, "4번 출구", 4, "accept", 3, 37.5346, 126.9010},
    };
    for (Object[] r : rows) {
      Store s = new Store();
      s.name = (String) r[0];
      s.category = (String) r[1];
      s.intro = (String) r[2];
      s.tableCount = (int) r[3];
      s.lastOrderMin = (int) r[4];
      s.benefitText = (String) r[5];
      s.stationId = (Long) r[6];
      s.exitName = (String) r[7];
      s.walkMin = (int) r[8];
      s.lat = (double) r[11];
      s.lng = (double) r[12];
      s.consentVersion = "2026.11";
      s.avgPrice = AVG_PRICE.getOrDefault(s.name, 15000);
      s.verifyStatus = s.name.equals("대방어집") ? "pending" : "verified"; // 대방어집: 인증 대기 시연용
      if (s.name.equals("대방어집")) { s.bizRegNo = "1234567891"; s.ownerName = "[대표자]"; s.openDate = "2019-03-02"; }
      stores.save(s);
      int order = 0;
      for (Object[] m : MENUS.getOrDefault(s.name, new Object[0][])) {
        Menu mi = new Menu();
        mi.storeId = s.id;
        mi.name = (String) m[0];
        mi.description = (String) m[1];
        mi.price = (int) m[2];
        mi.signature = order == 0;
        mi.sortOrder = order++;
        menus.save(mi);
      }
      for (Object[] rv : REVIEWS.getOrDefault(s.name, new Object[0][])) {
        Review rev = new Review();
        rev.storeId = s.id;
        rev.eventId = e.id;
        rev.rating = (int) rv[0];
        rev.text = (String) rv[1];
        rev.createdAt = Instant.now().minusSeconds(86400L * (3 + rev.text.length() % 20));
        rev.demo = true;
        reviews.save(rev);
      }
      s.qrCode = kr.dalbit.geori.common.Util.storeQr(s.id);

      StoreDay d = new StoreDay();
      d.eventId = e.id;
      d.storeId = s.id;
      d.reply = (String) r[9];
      d.repliedAt = d.reply == null ? null : LocalDateTime.of(2026, 9, 5, 20, 10);
      d.freeTables = (int) r[10];
      d.repliedFreeTables = d.freeTables;
      days.save(d);

      MerchantLink l = new MerchantLink();
      l.storeId = s.id;
      l.tokenHash = Util.sha256("demo-store-" + s.id);
      l.createdAt = Instant.now();
      links.save(l);

      for (String doc : new String[] {"merchant_terms", "merchant_info"}) {
        Consent c = new Consent();
        c.subjectType = "store";
        c.subjectId = String.valueOf(s.id);
        c.docType = doc;
        c.version = "2026.11";
        c.agreed = true;
        c.at = Instant.now();
        consents.save(c);
      }

      if (s.name.equals("국회단골고깃집")) { // 꽉 찬 가게: 대기 줄 2팀
        for (int i = 0; i < 2; i++) {
          QueueEntry q = new QueueEntry();
          q.eventId = e.id;
          q.storeId = s.id;
          q.deviceId = UUID.randomUUID().toString();
          q.partySize = i == 0 ? 4 : 2;
          q.status = "waiting";
          q.createdAt = LocalDateTime.of(2026, 9, 5, 20, 55 + i);
          queue.save(q);
        }
      }
    }

    AdminUser a = new AdminUser();
    a.loginId = "admin";
    a.passwordHash = new BCryptPasswordEncoder().encode(ADMIN_PASSWORD);
    a.name = "김담당";
    a.org = "영등포구 야간경제팀";
    admins.save(a);

    stat(e.id, "5호선", "여의도", 2.9, false);
    stat(e.id, "9호선", "국회의사당", 2.8, false);
    stat(e.id, "9호선", "여의도", 1.9, false);
    stat(e.id, "5호선", "여의나루", 1.1, true);

    site("S-JAMSIL3", "잠실3동", "송파구", 177, 4.0, 41000);
    site("S-JAMSIL6", "잠실6동", "송파구", 329, 5.2, 29000);
    site("S-SINDAEBANG2", "신대방2동", "동작구", 198, 6.3, 23000);
    site("S-YEONHUI", "연희동", "서대문구", 255, 7.2, 38000);
    site("S-JEGI", "제기동", "동대문구", 179, 7.9, 30000);

    log.info("시연 데이터를 넣었어요. 행사 ID {}, 가게 {}곳", e.id, rows.length);
  }

  /** 1인 평균 금액과 메뉴: 시연값 */
  static final java.util.Map<String, Integer> AVG_PRICE = java.util.Map.ofEntries(
      java.util.Map.entry("골목순댓국", 14000),
      java.util.Map.entry("여의포차", 22000),
      java.util.Map.entry("샛강호프", 18000),
      java.util.Map.entry("대방어집", 35000),
      java.util.Map.entry("국회단골고깃집", 28000),
      java.util.Map.entry("여의도분식", 9000),
      java.util.Map.entry("나루포차", 21000),
      java.util.Map.entry("한강치킨", 19000),
      java.util.Map.entry("신길호프", 17000),
      java.util.Map.entry("신길분식", 8000),
      java.util.Map.entry("당산닭갈비", 16000));

  static final java.util.Map<String, Object[][]> MENUS = java.util.Map.ofEntries(
      java.util.Map.entry("골목순댓국", new Object[][] {{"순댓국", "사골 국물에 직접 만든 순대", 10000}, {"수육 (중)", "삶은 머릿고기와 새우젓", 25000}, {"순대 모둠", "찹쌀순대와 내장", 15000}}),
      java.util.Map.entry("여의포차", new Object[][] {{"어묵탕", "칼칼한 국물에 모둠 어묵", 18000}, {"계란말이", "두툼하게 만 계란말이", 13000}, {"닭똥집 볶음", "마늘과 고추를 넣어 볶음", 16000}}),
      java.util.Map.entry("샛강호프", new Object[][] {{"반반 치킨", "후라이드 반, 양념 반", 21000}, {"생맥주 500cc", "", 5000}, {"감자튀김", "", 9000}}),
      java.util.Map.entry("대방어집", new Object[][] {{"모둠회 (중)", "제철 생선 세 가지", 55000}, {"매운탕", "회를 먹은 뒤 끓여 드려요", 12000}}),
      java.util.Map.entry("국회단골고깃집", new Object[][] {{"숯불 돼지갈비 (1인)", "양념에 하루 재운 갈비", 17000}, {"된장찌개", "", 7000}, {"냉면", "", 9000}}),
      java.util.Map.entry("여의도분식", new Object[][] {{"떡볶이", "", 5000}, {"김밥", "", 4000}}),
      java.util.Map.entry("신길호프", new Object[][] {{"골뱅이 무침", "소면 포함", 19000}, {"노가리", "", 12000}, {"생맥주 500cc", "", 4500}}),
      java.util.Map.entry("신길분식", new Object[][] {{"라볶이", "", 6500}, {"튀김 모둠", "", 6000}, {"순대", "", 5000}}),
      java.util.Map.entry("당산닭갈비", new Object[][] {{"철판 닭갈비 (1인)", "", 14000}, {"볶음밥", "", 3000}, {"치즈 추가", "", 4000}}),
      java.util.Map.entry("나루포차", new Object[][] {{"어묵탕", "국물 넉넉한 모둠 어묵", 17000}, {"골뱅이 소면", "", 18000}, {"계란말이", "", 12000}}),
      java.util.Map.entry("한강치킨", new Object[][] {{"옛날 통닭", "한 마리 통째로 튀김", 18000}, {"생맥주 500cc", "", 5000}}));

  /** 시연용 예시 리뷰 (화면에 "시연용 예시"로 표시) */
  static final java.util.Map<String, Object[][]> REVIEWS = java.util.Map.of(
      "골목순댓국", new Object[][] {{5, "불꽃축제 끝나고 바로 앉았어요. 국물이 진해요"}, {4, "막차 시간 맞춰 나오기 좋았어요"}},
      "여의포차", new Object[][] {{4, "어묵탕 양이 많아요"}, {5, "자리 맡아 두고 가니 기다리지 않았어요"}},
      "샛강호프", new Object[][] {{4, "역에서 가까워요"}},
      "국회단골고깃집", new Object[][] {{5, "줄 서도 먹을 만해요. 갈비가 부드러워요"}, {4, "대기 알림이 와서 편했어요"}},
      "신길호프", new Object[][] {{5, "집 앞이라 막차 걱정 없이 마셨어요"}},
      "신길분식", new Object[][] {{4, "늦게까지 열어서 좋아요"}},
      "당산닭갈비", new Object[][] {{4, "볶음밥까지 먹으면 배불러요"}});

  private Station station(String name, String line, String color, double lat, double lng, int lastTrain, int ride) {
    Station s = new Station();
    s.name = name;
    s.line = line;
    s.lineColor = color;
    s.lat = lat;
    s.lng = lng;
    s.lastTrainMin = lastTrain;
    s.rideMin = ride;
    return stations.save(s);
  }

  private void stat(Long eventId, String line, String station, double ratio, boolean blocked) {
    StationStat s = new StationStat();
    s.eventId = eventId;
    s.line = line;
    s.station = station;
    s.ratio = ratio;
    s.blocked = blocked;
    stats.save(s);
  }

  private void site(String cd, String name, String gu, double salesEok, double share, int pop) {
    Site s = new Site();
    s.dongCd = cd;
    s.name = name;
    s.gu = gu;
    s.quarter = "20253";
    s.salesEok = salesEok;
    s.nightShare = share;
    s.nightPop = pop;
    sites.save(s);
  }
}
