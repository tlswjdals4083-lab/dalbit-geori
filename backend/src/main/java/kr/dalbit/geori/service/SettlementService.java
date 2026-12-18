package kr.dalbit.geori.service;

import java.util.*;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.springframework.stereotype.Service;

/**
 * 정산(기획안 4-1, 4-7). 상인 수수료는 QR로 방문이 확인된 손님 1팀당 1,000원, 손님이 안 오면 0원.
 * 자치구는 성과 계약(가정)으로 방문이 확인된 1팀당 2,000원을 낸다(1년 상한 2,000만 원). 분산 혜택(할인·서비스)은 상인이 빈 테이블로 내는 것이라 따로 보전하지 않는다.
 * 받는 방법: 행사가 끝난 달의 말일에 가게별 청구서(방문 건수·금액)를 보내고 다음 달 10일까지 계좌이체. 가게마다 손님이 처음 다녀간 행사는 무료.
 */
@Service
public class SettlementService {
  public static final int FEE_PER_TEAM = 1000;
  /** 자치구 성과 계약: 방문이 확인된 1팀당(가정) */
  public static final int DISTRICT_PER_TEAM = 2000;
  public static final String HOW_TO_PAY = "행사가 끝난 달 말일에 가게별 청구서(방문 건수·금액)를 보내고 다음 달 10일까지 계좌이체로 받아요. "
      + "자치구 성과 계약 금액은 같은 날 방문 확인 기록과 함께 자치구에 청구해요";

  private final HoldRepo holds;
  private final StoreRepo stores;
  private final BookingRepo bookings;
  private final EventRepo events;

  public SettlementService(HoldRepo holds, StoreRepo stores, BookingRepo bookings, EventRepo events) {
    this.holds = holds;
    this.stores = stores;
    this.bookings = bookings;
    this.events = events;
  }

  /** perkTeams: 분산 혜택을 받고 온 팀(상인이 낸 혜택, 효과 확인용). districtFee: 자치구 성과 계약 금액 */
  public record Line(Long storeId, String store, long visits, int fee, int charged, long perkTeams, int districtFee) {}

  /** 가게 한 곳의 한 행사 정산 */
  public Line line(Event e, Store s) {
    List<Hold> visited = holds.findByEventIdAndStatus(e.id, "visited").stream().filter(h -> h.storeId.equals(s.id)).toList();
    return line(s, visited, bookedVisits(e, s.id), firstEvent(e, s.id));
  }

  /** 미리 예약하고 와서 QR로 확인된 팀도 방문 1팀으로 센다 */
  long bookedVisits(Event e, Long storeId) {
    return bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, storeId).stream().filter(b -> b.visitedAt != null).count();
  }

  /** 이 가게에 손님이 다녀간 첫 행사인지(첫 행사는 수수료 무료) */
  boolean firstEvent(Event e, Long storeId) {
    return isFirst(e, events.findAll().stream().filter(o -> bookedVisits(o, storeId) > 0
        || holds.findByEventIdAndStatus(o.id, "visited").stream().anyMatch(h -> h.storeId.equals(storeId))).toList());
  }

  /** visited: 손님이 다녀간 행사들. 날짜가 같으면 먼저 등록한 행사가 앞이다 */
  static boolean isFirst(Event e, List<Event> visited) {
    Comparator<Event> order = Comparator.comparing((Event o) -> o.serviceDate).thenComparing(o -> o.id);
    return visited.stream().noneMatch(o -> order.compare(o, e) < 0);
  }

  Line line(Store s, List<Hold> visited, long booked, boolean free) {
    long visits = visited.size() + booked;
    long perks = visited.stream().filter(h -> h.perk != null).count();
    int fee = (int) visits * FEE_PER_TEAM;
    return new Line(s.id, s.name, visits, fee, free ? 0 : fee, perks, (int) visits * DISTRICT_PER_TEAM);
  }

  /** 행사 전체: 방문이 확인된 가게만 */
  public List<Line> event(Event e) {
    Map<Long, List<Hold>> byStore = new LinkedHashMap<>();
    for (Hold h : holds.findByEventIdAndStatus(e.id, "visited")) byStore.computeIfAbsent(h.storeId, k -> new ArrayList<>()).add(h);
    for (Booking b : bookings.findByEventId(e.id)) if (b.visitedAt != null) byStore.computeIfAbsent(b.storeId, k -> new ArrayList<>());
    List<Line> out = new ArrayList<>();
    byStore.forEach((id, l) -> stores.findById(id).ifPresent(s -> out.add(line(s, l, bookedVisits(e, id), firstEvent(e, id)))));
    out.sort(Comparator.comparingLong(Line::visits).reversed());
    return out;
  }
}
