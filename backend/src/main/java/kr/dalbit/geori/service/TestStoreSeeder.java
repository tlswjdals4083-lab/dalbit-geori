package kr.dalbit.geori.service;

import java.time.Instant;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사장님 흐름 시험용 임시 가게. 서버가 뜰 때마다 없으면 만든다(이미 있으면 그대로 둔다).
 * 약관 동의, 사업자 확인, 가게 설정을 처음부터 해 볼 수 있게 아무것도 안 된 상태로 만든다.
 * 가게 코드: test-01 ~ test-05.
 *
 * <p>시연용 링크 켜고 끄기(app.demo-links, .env의 DEMO_LINKS): 끄면 누구나 아는 시연용 사장님 링크
 * (demo-store-{가게ID}, test-01~05)를 막고, 켜면 다시 연다. 배포 서버는 기본으로 꺼져 있다.
 */
@Component
@ConditionalOnProperty(name = "app.seed-demo", havingValue = "true", matchIfMissing = true)
public class TestStoreSeeder {
  private static final Logger log = LoggerFactory.getLogger(TestStoreSeeder.class);
  public static final String[] CODES = {"test-01", "test-02", "test-03", "test-04", "test-05"};

  private final EventRepo events;
  private final StationRepo stations;
  private final StoreRepo stores;
  private final StoreDayRepo days;
  private final MerchantLinkRepo links;
  private final boolean demoLinks;

  public TestStoreSeeder(EventRepo events, StationRepo stations, StoreRepo stores, StoreDayRepo days, MerchantLinkRepo links,
      @Value("${app.demo-links:true}") boolean demoLinks) {
    this.demoLinks = demoLinks;
    this.events = events;
    this.stations = stations;
    this.stores = stores;
    this.days = days;
    this.links = links;
  }

  @EventListener(ApplicationReadyEvent.class)
  @Transactional
  public void ensure() {
    Event e = events.findFirstByOrderByIdAsc().orElse(null);
    if (e == null) return;
    // 시연용 링크를 설정대로 막거나 연다
    java.util.List<String> demo = new java.util.ArrayList<>(java.util.List.of(CODES));
    for (Store st : stores.findAll()) demo.add("demo-store-" + st.id);
    int changed = 0;
    for (String code : demo) {
      for (MerchantLink l : links.findByTokenHash(Util.sha256(code))) {
        if (demoLinks && l.revokedAt != null) { l.revokedAt = null; changed++; }
        if (!demoLinks && l.revokedAt == null) { l.revokedAt = Instant.now(); changed++; }
      }
    }
    if (changed > 0) log.info("시연용 사장님 링크 {}개를 {}", changed, demoLinks ? "다시 열었어요" : "막았어요");
    if (!demoLinks) return; // 꺼져 있으면 시험가게도 만들지 않는다
    Long yeouido = stations.findAll().stream().filter(s -> s.name.equals("여의도")).map(s -> s.id).findFirst().orElse(e.originStationId);
    for (int i = 0; i < CODES.length; i++) {
      String code = CODES[i];
      String place = i == 0 ? "venue" : i == 1 ? "home" : null; // 시험가게 1은 행사장 앞, 2는 집 가는 길에 늘 나온다
      var link = links.findByTokenHashAndRevokedAtIsNull(Util.sha256(code));
      if (link.isPresent()) {
        stores.findById(link.get().storeId).filter(st -> !java.util.Objects.equals(st.demoPlace, place)).ifPresent(st -> st.demoPlace = place);
        continue;
      }
      Store s = new Store();
      s.name = "시험가게 " + (i + 1);
      s.category = "한식";
      s.intro = "사장님 화면 시험용 가게";
      s.tableCount = 0; // 0이면 가게 설정 단계부터 시작
      s.lastOrderMin = 1440;
      s.stationId = yeouido;
      s.exitName = "2번 출구";
      s.walkMin = 4 + i;
      s.lat = 37.5208 + i * 0.0006;
      s.lng = 126.9252 + i * 0.0007;
      s.avgPrice = 15000;
      s.verifyStatus = "none";
      s.demoPlace = place;
      stores.save(s);
      s.qrCode = kr.dalbit.geori.common.Util.storeQr(s.id);

      StoreDay d = new StoreDay();
      d.eventId = e.id;
      d.storeId = s.id;
      days.save(d);

      MerchantLink l = new MerchantLink();
      l.storeId = s.id;
      l.tokenHash = Util.sha256(code);
      l.createdAt = Instant.now();
      links.save(l);
      log.info("시험용 가게 {} 만듦 (가게 코드 {})", s.name, code);
    }
  }
}
