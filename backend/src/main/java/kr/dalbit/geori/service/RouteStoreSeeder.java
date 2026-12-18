package kr.dalbit.geori.service;

import java.time.LocalDateTime;
import java.util.*;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 시연용 "집 가는 길" 가게. 여의도에서 많이 가는 귀가 방향의 역(갈아타는 역, 내리는 역) 근처에 가상 상호로 둔다.
 * 역 목록(StationCatalogSync)이 다 들어온 뒤에 부르고, 이름이 같은 가게가 있으면 건너뛴다(여러 번 불러도 한 번만 생김).
 */
@Component
public class RouteStoreSeeder {
  private static final Logger log = LoggerFactory.getLogger(RouteStoreSeeder.class);

  /** {역, 이름, 업종, 소개, 테이블, 빈 테이블, 혜택(없으면 null), 출구, 도보(분), 북쪽(m), 동쪽(m)} */
  static final Object[][] ROWS = {
    {"청량리", "청량리순댓국", "한식", "새벽까지 끓이는 순댓국", 8, 3, "행사 관람객 수육 반 접시 서비스", "2번 출구", 3, 120, 90},
    {"청량리", "청량리포차", "포차", "역 앞 실내 포차, 늦게까지", 10, 4, null, "4번 출구", 4, -150, 110},
    {"왕십리", "왕십리곱창", "고깃집", "소곱창과 볶음밥", 9, 2, "2인 이상 볶음밥 서비스", "6번 출구", 4, 160, -80},
    {"왕십리", "왕십리호프", "호프", "생맥주와 감자튀김", 6, 3, null, "11번 출구", 3, -110, 140},
    {"신도림", "신도림닭갈비", "닭갈비", "철판 닭갈비와 막국수", 8, 3, null, "1번 출구", 4, 140, 120},
    {"신도림", "신도림분식", "분식", "떡볶이, 순대, 김밥", 4, 2, "음식 하나 서비스", "3번 출구", 3, -120, -90},
    {"사당", "사당포차", "포차", "어묵탕과 계란말이", 8, 3, null, "10번 출구", 3, 130, -100},
    {"사당", "사당국밥", "한식", "돼지국밥과 수육", 7, 2, "국밥 곱빼기 무료", "4번 출구", 4, -140, 130},
    {"강남", "강남고깃집", "고깃집", "숯불 삼겹살", 10, 3, null, "11번 출구", 5, 180, 60},
    {"강남", "강남술집", "술집", "안주가 많은 실내 술집", 8, 2, "첫 안주 10%", "10번 출구", 4, -160, -70},
    {"홍대입구", "홍대포차", "포차", "골목 안 작은 포차", 6, 2, null, "9번 출구", 4, 150, -120},
    {"홍대입구", "홍대분식", "분식", "늦게 여는 분식집", 4, 2, null, "8번 출구", 3, -100, 100},
    {"건대입구", "건대양꼬치", "고깃집", "양꼬치와 꿔바로우", 9, 4, "꿔바로우 반값", "5번 출구", 4, 140, 110},
    {"건대입구", "건대호프", "호프", "치킨과 생맥주", 7, 2, null, "2번 출구", 3, -120, -110},
    {"노원", "노원호프", "호프", "동네 호프집", 6, 3, null, "1번 출구", 3, 120, 80},
    {"노원", "노원감자탕", "한식", "24시간 감자탕", 8, 3, "볶음밥 서비스", "9번 출구", 4, -130, -90},
    {"잠실", "잠실횟집", "횟집", "제철 회와 매운탕", 6, 2, null, "3번 출구", 5, 170, 90},
    {"잠실", "잠실호프", "호프", "넓은 단체석", 10, 4, null, "8번 출구", 4, -140, 120},
    {"종로3가", "종로포차", "포차", "익선동 골목 포차", 8, 3, "첫 주문 어묵탕 반값", "6번 출구", 3, 120, -80},
    {"종로3가", "종로닭한마리", "한식", "닭한마리와 칼국수", 7, 2, null, "15번 출구", 4, -110, 120},
    {"동대문", "동대문닭한마리", "한식", "골목 닭한마리", 8, 3, null, "9번 출구", 4, 130, 100},
    {"합정", "합정이자카야", "술집", "꼬치와 하이볼", 6, 2, null, "7번 출구", 3, 110, -90},
    {"신림", "신림순대타운", "한식", "백순대와 볶음", 10, 4, "2인 이상 음료수 서비스", "3번 출구", 4, 140, 100},
    {"천호", "천호쭈꾸미", "한식", "매운 쭈꾸미볶음", 7, 2, null, "7번 출구", 4, -120, 110},
    {"수유", "수유호프", "호프", "옛날 통닭과 생맥주", 6, 3, null, "4번 출구", 3, 120, -90},
    // 서울라이트 DDP 주변(0~2정거장)
    {"동대문역사문화공원", "DDP앞포차", "포차", "DDP 바로 앞 실내 포차", 10, 4, "공연 끝나고 1시간 어묵탕 반값", "1번 출구", 3, 150, 120},
    {"동대문역사문화공원", "광희동양꼬치", "고깃집", "양꼬치와 마라탕", 8, 3, null, "5번 출구", 4, -130, -110},
    {"을지로4가", "을지로노가리", "호프", "노가리와 생맥주, 골목 야외석", 12, 5, "2인 이상 노가리 서비스", "10번 출구", 3, 120, -80},
    {"신당", "신당떡볶이", "분식", "즉석떡볶이 골목", 8, 3, null, "8번 출구", 4, -120, 100},
    {"청구", "청구곱창", "고깃집", "곱창과 막창", 6, 2, null, "3번 출구", 3, 110, 90},
    // 잠실 종합운동장 콘서트 주변(0~2정거장)
    // 예정 행사(광화문) 미리 예약 시연용
    {"광화문", "세종로국밥", "한식", "한우 국밥과 수육, 광장 바로 옆", 8, 3, null, "2번 출구", 3, 120, -90},
    {"광화문", "광화문노가리", "호프", "노가리와 생맥주, 퇴근길 단골집", 10, 4, null, "7번 출구", 4, -130, 110},
    {"종각", "종각이자카야", "술집", "꼬치와 하이볼, 조용한 2층", 7, 2, null, "3-1번 출구", 3, 110, 100},
    {"시청", "시청포차", "포차", "어묵탕과 계란말이, 늦게까지", 8, 3, null, "4번 출구", 4, -120, -100},
    {"경복궁", "서촌막걸리", "한식", "전과 막걸리, 한옥 골목", 6, 2, null, "2번 출구", 5, 130, -110},
    {"종합운동장", "운동장앞치킨", "호프", "공연 날 단골 치킨집", 10, 4, "콘서트 티켓 보여 주면 음료 서비스", "9번 출구", 4, -150, 120},
    {"종합운동장", "종합운동장국밥", "한식", "24시간 국밥", 8, 3, null, "6번 출구", 3, 130, -100},
    {"잠실새내", "새내포차", "포차", "새마을시장 골목 포차", 10, 4, null, "4번 출구", 3, 120, 90},
    {"삼성", "삼성역고깃집", "고깃집", "숯불 소고기", 8, 3, null, "5번 출구", 4, -130, 110},
    {"봉은사", "봉은사분식", "분식", "김밥과 라면", 4, 2, "음식 하나 서비스", "1번 출구", 3, 110, -90},
    {"삼전", "삼전닭갈비", "닭갈비", "철판 닭갈비", 7, 3, null, "2번 출구", 4, -110, 100},
  };

  /** 시연 가게 메뉴(업종별): {이름, 설명, 가격}. 첫 줄이 대표 메뉴 */
  static final Map<String, Object[][]> MENUS = Map.ofEntries(
      Map.entry("한식", new Object[][] {{"국밥", "진하게 우린 국물", 10000}, {"수육 (소)", "새우젓과 함께", 22000}, {"파전", "", 15000}}),
      Map.entry("포차", new Object[][] {{"어묵탕", "칼칼한 국물에 모둠 어묵", 17000}, {"계란말이", "", 12000}, {"골뱅이무침", "소면 함께", 19000}}),
      Map.entry("호프", new Object[][] {{"후라이드 치킨", "", 19000}, {"생맥주 500cc", "", 5000}, {"감자튀김", "", 8000}}),
      Map.entry("고깃집", new Object[][] {{"삼겹살 (1인)", "숯불에 굽는 국내산", 16000}, {"된장찌개", "", 7000}, {"냉면", "", 9000}}),
      Map.entry("닭갈비", new Object[][] {{"철판 닭갈비 (1인)", "", 14000}, {"볶음밥", "", 3000}, {"막국수", "", 8000}}),
      Map.entry("분식", new Object[][] {{"떡볶이", "", 5000}, {"김밥", "", 4000}, {"순대", "", 5000}}),
      Map.entry("술집", new Object[][] {{"모둠 꼬치", "", 18000}, {"하이볼", "", 8000}, {"나가사키 짬뽕탕", "", 19000}}),
      Map.entry("횟집", new Object[][] {{"모둠회 (중)", "제철 생선", 50000}, {"매운탕", "", 12000}}));

  /** 시연용 예시 리뷰(화면에 "시연용 예시"로 표시) */
  /** 시연 가게 취향 키워드(가상). 아직 키워드가 없는(null) 가게에만 넣는다 */
  static final Map<String, String> KEYWORDS = Map.ofEntries(
      Map.entry("골목순댓국", "조용한"), Map.entry("여의포차", "활기찬,7080 음악"), Map.entry("샛강호프", "활기찬,요즘 K-pop"),
      Map.entry("국회단골고깃집", "조용한"), Map.entry("신길호프", "7080 음악"), Map.entry("나루포차", "활기찬,요즘 K-pop"),
      Map.entry("한강치킨", "7080 음악"), Map.entry("당산닭갈비", "활기찬"), Map.entry("청량리순댓국", "조용한"),
      Map.entry("청량리포차", "활기찬,7080 음악"), Map.entry("왕십리호프", "요즘 K-pop"), Map.entry("강남술집", "조용한,재즈"),
      Map.entry("홍대포차", "활기찬,요즘 K-pop"), Map.entry("건대호프", "활기찬,요즘 K-pop"), Map.entry("종로포차", "7080 음악"),
      Map.entry("합정이자카야", "조용한,재즈"), Map.entry("수유호프", "7080 음악"),
      Map.entry("DDP앞포차", "활기찬,요즘 K-pop"), Map.entry("광희동양꼬치", "활기찬,요즘 K-pop"), Map.entry("을지로노가리", "활기찬,7080 음악"),
      Map.entry("신당떡볶이", "요즘 K-pop"), Map.entry("청구곱창", "조용한,재즈"),
      Map.entry("운동장앞치킨", "활기찬,요즘 K-pop"), Map.entry("종합운동장국밥", "조용한"), Map.entry("새내포차", "활기찬,7080 음악"),
      Map.entry("삼성역고깃집", "조용한,재즈"),
      Map.entry("세종로국밥", "조용한"), Map.entry("광화문노가리", "활기찬,7080 음악"), Map.entry("종각이자카야", "조용한,재즈"),
      Map.entry("시청포차", "활기찬,요즘 K-pop"), Map.entry("서촌막걸리", "조용한,7080 음악"));

  /** 서울사랑상품권을 받는다고 표시할 시연 가게(시연값). 키워드가 시연값 그대로인 가게에만 덧붙인다 */
  static final Set<String> GIFT_CARD = Set.of("골목순댓국", "여의포차", "국회단골고깃집", "나루포차", "당산닭갈비", "청량리순댓국", "왕십리호프",
      "건대호프", "종로포차", "수유호프", "광희동양꼬치", "신당떡볶이", "종합운동장국밥", "새내포차", "세종로국밥", "서촌막걸리");

  /** 야장(야외 테이블)이 있다고 표시할 시연 가게(시연값). 키워드가 시연값 그대로인 가게에만 넣는다 */
  static final Set<String> YAJANG = Set.of("여의포차", "나루포차", "새내포차", "건대호프", "을지로노가리", "광화문노가리", "청량리포차");

  /** 미리 예약을 받는 시연 가게(행사마다 3팀). 아직 정하지 않은 가게에만 넣고, 목록에 없으면 당일 자리 맡기만 */
  static final Set<String> PRE_BOOK = Set.of("세종로국밥", "광화문노가리", "종각이자카야", "서촌막걸리", "종로포차", "종로닭한마리",
      "합정이자카야", "왕십리곱창", "신도림닭갈비", "강남술집", "홍대포차", "건대양꼬치", "동대문닭한마리", "청량리순댓국", "광희동양꼬치");

  /** 예정 행사(미리 예약 시연): 늘 며칠 뒤로 둔다. {이름, 장소, 위도, 경도, 출발역, 도시데이터 장소, 시작 시, 끝 시} */
  static final Object[] UPCOMING = {"서울윈터페스타 광화문 (시연)", "광화문광장", 37.5725, 126.9769, "광화문", "광화문·덕수궁", 17, 21};

  /** 시연 행사의 본보기인 실제 축제(서울윈터페스티벌, 광화문광장 등) 공식 페이지 */
  static final String UPCOMING_TICKET = "https://www.winta.co.kr/";

  /** 예정 행사를 만들고, 날짜가 3일 안으로 다가오면 5일 뒤로 다시 민다(시연 때 늘 "행사 전"이게) */
  void upcoming(List<Station> all) {
    String name = (String) UPCOMING[0];
    Event u = events.findAll().stream().filter(x -> x.name.equals(name)).findFirst().orElse(null);
    java.time.LocalDate today = java.time.LocalDate.now(EventService.SEOUL);
    if (u == null) {
      Station st = all.stream().filter(x -> x.name.equals(UPCOMING[4])).findFirst().orElse(null);
      if (st == null) return;
      u = new Event();
      u.name = name;
      u.venueName = (String) UPCOMING[1];
      u.venueLat = (double) UPCOMING[2];
      u.venueLng = (double) UPCOMING[3];
      u.originStationId = st.id;
      u.cityArea = (String) UPCOMING[5];
      u.mode = "live";
      u.serviceDate = today.plusDays(5);
      u.scheduledStart = u.serviceDate.atTime((int) UPCOMING[6], 0);
      u.scheduledEnd = u.serviceDate.atTime((int) UPCOMING[7], 0);
      u.scenarioEndAt = u.scheduledEnd;
      u.ticketUrl = UPCOMING_TICKET;
      events.save(u);
      log.info("예정 행사 {}를 만들었어요", name);
    } else if (u.serviceDate.isBefore(today.plusDays(3))) {
      long shift = java.time.temporal.ChronoUnit.DAYS.between(u.serviceDate, today.plusDays(5));
      u.serviceDate = u.serviceDate.plusDays(shift);
      if (u.scheduledStart != null) u.scheduledStart = u.scheduledStart.plusDays(shift);
      if (u.scheduledEnd != null) u.scheduledEnd = u.scheduledEnd.plusDays(shift);
      if (u.scenarioEndAt != null) u.scenarioEndAt = u.scenarioEndAt.plusDays(shift);
      u.endedAt = null;
    }
    if (u.ticketUrl == null) u.ticketUrl = UPCOMING_TICKET; // 이 칸이 생기기 전에 만든 행사
  }

  /** 시연 영상에서 사장님이 등록하는 가게. 배포 사이트도 영상과 같게 보이도록 정보·사진·메뉴를 채운다 */
  static final String SHOWCASE = "광희동양꼬치";
  /** 처음 넣은 소개 그대로일 때만(사장님이 고친 뒤나 시연 녹화용으로 비운 가게는 건드리지 않음) */
  static final String SHOWCASE_SEED_INTRO = "양꼬치와 마라탕";

  void showcase(Store s) {
    s.category = "고깃집";
    s.intro = "숯불 양꼬치와 마라탕, 새벽까지 해요";
    s.tableCount = 8;
    s.lastOrderMin = 25 * 60 + 30; // 01:30
    s.avgPrice = 18000;
    s.benefitText = "행사 끝나고 1시간 동안 10% 할인";
    s.benefitHidden = false;
    s.keywords = "활기찬,요즘 K-pop";
    s.photoUrls = seedPhoto(s, "shop") + "," + seedPhoto(s, "room");
    menus.deleteAll(menus.findByStoreIdOrderBySortOrderAsc(s.id));
    Object[][] items = {{"양꼬치 10개", "숯불에 직접 구워 드세요", 13000, "m1"}, {"마라탕", "맵기 1~3단계", 9000, "m2"}};
    for (int i = 0; i < items.length; i++) {
      Menu mi = new Menu();
      mi.storeId = s.id;
      mi.name = (String) items[i][0];
      mi.description = (String) items[i][1];
      mi.price = (int) items[i][2];
      mi.signature = i == 0;
      mi.sortOrder = i;
      mi.photoUrl = seedPhoto(s, (String) items[i][3]);
      menus.save(mi);
    }
    log.info("시연 가게 {}를 영상과 같게 채웠어요", s.name);
  }

  /** resources/seed/showcase-{name}.jpg를 가게 사진으로 넣고 주소를 돌려준다 */
  String seedPhoto(Store s, String name) {
    try (var in = getClass().getResourceAsStream("/seed/showcase-" + name + ".jpg")) {
      Photo p = new Photo();
      p.storeId = s.id;
      p.contentType = "image/jpeg";
      p.data = in.readAllBytes();
      p.createdAt = java.time.Instant.now();
      photos.save(p);
      return "/api/v1/photos/" + p.id;
    } catch (java.io.IOException | NullPointerException e) {
      throw new IllegalStateException("시연 사진이 없어요: " + name, e);
    }
  }

  static final Object[][] REVIEWS = {
    {5, "행사 끝나고 한 정거장 와서 바로 앉았어요"}, {4, "행사장 앞보다 훨씬 한산했어요"}, {4, "자리 맡아 두고 가니 기다리지 않았어요"},
    {5, "막차 시간 맞춰 나오기 좋았어요"}, {4, "사장님이 친절해요"},
  };

  /** 시연 행사: {이름, 장소, 위도, 경도, 행사장 역, 도시데이터 장소명, 예정 종료(시), (분)} */
  static final Object[][] EVENTS = {
    {"서울라이트 DDP (시연)", "동대문디자인플라자(DDP)", 37.5665, 127.0092, "동대문역사문화공원", "DDP(동대문디자인플라자)", 22, 0},
    {"잠실 종합운동장 콘서트 (시연)", "잠실종합운동장", 37.5153, 127.0728, "종합운동장", "잠실종합운동장", 21, 40},
  };

  private final EventRepo events;
  private final StationRepo stations;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final MenuRepo menus;
  private final ReviewRepo reviews;
  private final PhotoRepo photos;
  private final boolean seedDemo;

  public RouteStoreSeeder(EventRepo events, StationRepo stations, StoreRepo stores, StoreDayRepo days,
      MenuRepo menus, ReviewRepo reviews, PhotoRepo photos, @Value("${app.seed-demo:true}") boolean seedDemo) {
    this.menus = menus;
    this.reviews = reviews;
    this.photos = photos;
    this.events = events;
    this.stations = stations;
    this.stores = stores;
    this.days = days;
    this.seedDemo = seedDemo;
  }

  @org.springframework.beans.factory.annotation.Autowired MerchantLinkRepo links;
  @org.springframework.beans.factory.annotation.Autowired ConsentRepo consentRows;
  @org.springframework.beans.factory.annotation.Autowired ConsentService consents;
  @org.springframework.beans.factory.annotation.Value("${app.demo-links:true}") boolean demoLinks;

  /** 시연 가게(ROWS)에 사장님 주소 demo-store-{가게ID}를 연다. 실제로 등록한 가게에는 누구나 아는 주소를 만들지 않는다. */
  void ownerLinks() {
    if (!demoLinks) return;
    java.util.Set<String> seeded = new java.util.HashSet<>();
    for (Object[] r : ROWS) seeded.add((String) r[1]);
    for (Store s : stores.findAll()) {
      if (!seeded.contains(s.name) || !"verified".equals(s.verifyStatus)) continue;
      String hash = Util.sha256("demo-store-" + s.id);
      if (links.findByTokenHash(hash).isEmpty()) {
        MerchantLink l = new MerchantLink();
        l.storeId = s.id;
        l.tokenHash = hash;
        l.createdAt = java.time.Instant.now();
        links.save(l);
      }
      if (consents.hasRequired("store", String.valueOf(s.id), ConsentService.MERCHANT_DOCS)) continue;
      for (String doc : new String[] {"merchant_terms", "merchant_info"}) {
        Consent c = new Consent();
        c.subjectType = "store";
        c.subjectId = String.valueOf(s.id);
        c.docType = doc;
        c.version = ConsentService.VERSION;
        c.agreed = true;
        c.at = java.time.Instant.now();
        consentRows.save(c);
      }
    }
  }

  @Transactional
  public void ensure() {
    if (!seedDemo) return;
    Event e = events.findFirstByOrderByIdAsc().orElse(null);
    if (e == null || !"simulation".equals(e.mode)) return;
    java.util.Set<String> have = new java.util.HashSet<>();
    stores.findAll().forEach(s -> have.add(s.name));
    java.util.List<Station> all = stations.findAll();
    int made = 0;
    for (Object[] r : ROWS) {
      if (have.contains((String) r[1])) continue;
      Station st = all.stream().filter(x -> x.name.equals(r[0])).findFirst().orElse(null);
      if (st == null) continue;
      Store s = new Store();
      s.name = (String) r[1];
      s.category = (String) r[2];
      s.intro = (String) r[3];
      s.tableCount = (int) r[4];
      s.lastOrderMin = 1500; // 25:00
      s.benefitText = (String) r[6];
      s.stationId = st.id;
      s.exitName = (String) r[7];
      s.walkMin = (int) r[8];
      s.lat = st.lat + (int) r[9] / 110540.0;
      s.lng = st.lng + (int) r[10] / (111320.0 * Math.cos(Math.toRadians(st.lat)));
      s.consentVersion = "2026.11";
      s.avgPrice = 15000;
      s.verifyStatus = "verified";
      stores.save(s);
      s.qrCode = Util.storeQr(s.id);
      StoreDay d = new StoreDay();
      d.eventId = e.id;
      d.storeId = s.id;
      d.reply = "accept";
      d.repliedAt = LocalDateTime.of(2026, 9, 5, 20, 10);
      d.freeTables = (int) r[5];
      d.repliedFreeTables = d.freeTables;
      days.save(d);
      made++;
    }
    if (made > 0) log.info("집 가는 길 시연 가게 {}곳을 만들었어요", made);
    // 이미 만든 DB의 옛 이름은 실제 행사 이름으로 바꾼다(새로 하나 더 만들지 않게)
    events.findAll().stream().filter(x -> "DDP 나이트 페스타 (시연)".equals(x.name)).forEach(x -> x.name = (String) EVENTS[0][0]);
    for (Object[] r : EVENTS) {
      if (events.findAll().stream().anyMatch(x -> x.name.equals(r[0]))) continue;
      Station st = all.stream().filter(x -> x.name.equals(r[4])).findFirst().orElse(null);
      if (st == null) continue;
      Event n = new Event();
      n.name = (String) r[0];
      n.venueName = (String) r[1];
      n.venueLat = (double) r[2];
      n.venueLng = (double) r[3];
      n.originStationId = st.id;
      n.cityArea = (String) r[5];
      n.serviceDate = e.serviceDate;
      n.scheduledEnd = e.serviceDate.atTime((int) r[6], (int) r[7]);
      n.scenarioEndAt = n.scheduledEnd.plusMinutes(4);
      n.mode = "simulation";
      n.simOriginAt = e.serviceDate.atTime(21, 0);
      n.simAnchorVirtual = n.simOriginAt;
      n.simAnchorReal = java.time.Instant.now();
      n.simPaused = true;
      n.simSpeed = 10;
      events.save(n);
      log.info("시연 행사 {}를 만들었어요", n.name);
    }
    upcoming(all);
    // 시연 가게는 모든 시연 행사에 참여(받을게요): 행사장 주변뿐 아니라 집 가는 길 가게도 상세·자리 맡기가 되게
    for (Event ev : events.findAll()) {
      if (!"simulation".equals(ev.mode)) continue;
      for (Store s : stores.findAll()) {
        if (!"verified".equals(s.verifyStatus) || s.name.startsWith("시험가게")) continue;
        if (days.findByEventIdAndStoreId(ev.id, s.id).isPresent()) continue;
        StoreDay d = new StoreDay();
        d.eventId = ev.id;
        d.storeId = s.id;
        d.reply = "accept";
        d.repliedAt = ev.serviceDate.atTime(20, 10);
        d.freeTables = Math.max(1, Math.round(s.tableCount * 0.4f));
        d.repliedFreeTables = d.freeTables;
        days.save(d);
      }
    }
    for (Store s : stores.findAll()) {
      if (s.keywords == null && KEYWORDS.containsKey(s.name)) s.keywords = KEYWORDS.get(s.name);
      if (s.preBookTeams == null && PRE_BOOK.contains(s.name)) s.preBookTeams = 3;
      if (SHOWCASE.equals(s.name) && SHOWCASE_SEED_INTRO.equals(s.intro) && "verified".equals(s.verifyStatus)) showcase(s);
      if (GIFT_CARD.contains(s.name) && KEYWORDS.get(s.name).equals(s.keywords)) s.keywords += ",서울사랑상품권";
      String base = KEYWORDS.get(s.name);
      if (YAJANG.contains(s.name) && s.keywords != null && (s.keywords.equals(base) || s.keywords.equals(base + ",서울사랑상품권")))
        s.keywords = base + ",야장" + s.keywords.substring(base.length());
    }
    ownerLinks();
    // 메뉴·리뷰가 하나도 없는 시연 가게에 업종별 메뉴와 예시 리뷰를 넣는다(사장님 시험가게는 빈 채로 둔다)
    int i = 0;
    for (Store s : stores.findAll()) {
      if (s.name.startsWith("시험가게") || !"verified".equals(s.verifyStatus)) continue;
      if (menus.findByStoreIdOrderBySortOrderAsc(s.id).isEmpty()) {
        int order = 0;
        for (Object[] m : MENUS.getOrDefault(s.category, MENUS.get("한식"))) {
          Menu mi = new Menu();
          mi.storeId = s.id;
          mi.name = (String) m[0];
          mi.description = (String) m[1];
          mi.price = (int) m[2];
          mi.signature = order == 0;
          mi.sortOrder = order++;
          menus.save(mi);
        }
      }
      if (reviews.countByStoreId(s.id) == 0) {
        for (int k = 0; k < 2; k++) {
          Object[] rv = REVIEWS[(i + k) % REVIEWS.length];
          Review r = new Review();
          r.storeId = s.id;
          r.eventId = e.id;
          r.rating = (int) rv[0];
          r.text = (String) rv[1];
          r.createdAt = java.time.Instant.now().minusSeconds(86400L * (3 + i % 20));
          r.demo = true;
          reviews.save(r);
        }
      }
      i++;
    }
  }
}
