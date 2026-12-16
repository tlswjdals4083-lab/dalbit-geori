package kr.dalbit.geori.service;

import java.util.*;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 정산(기획안 4-1, 4-7). 상인 수수료는 QR로 방문이 확인된 손님 1팀당 1,000원, 손님이 안 오면 0원.
 * 분산 혜택은 방문이 확인된 건만 가게별로 모아 자치구에 청구하고 자치구가 다음 달에 보전한다(1팀 평균 3,000원 가정).
 * 받는 방법: 행사가 끝난 달의 말일에 가게별 청구서(방문 건수·금액)를 보내고 다음 달 10일까지 계좌이체. 시범 운영 기간은 청구하지 않는다.
 */
@Service
public class SettlementService {
  public static final int FEE_PER_TEAM = 1000;
  /** 분산 혜택 1팀 평균 보전액(기획안 4-7 가정) */
  public static final int PERK_PER_TEAM = 3000;
  public static final String HOW_TO_PAY = "행사가 끝난 달 말일에 가게별 청구서(방문 건수·금액)를 보내고 다음 달 10일까지 계좌이체로 받아요. "
      + "분산 혜택 보전액은 같은 날 방문 확인 기록과 함께 자치구에 청구해요";

  private final HoldRepo holds;
  private final StoreRepo stores;
  private final BookingRepo bookings;
  /** 시범 운영 기간(12개월)은 수수료를 받지 않는다 */
  private final boolean pilotFree;

  public SettlementService(HoldRepo holds, StoreRepo stores, BookingRepo bookings, @Value("${app.pilot-free:true}") boolean pilotFree) {
    this.holds = holds;
    this.stores = stores;
    this.bookings = bookings;
    this.pilotFree = pilotFree;
  }

  public record Line(Long storeId, String store, long visits, int fee, int charged, long perkTeams, int perkRefund) {}

  /** 가게 한 곳의 한 행사 정산 */
  public Line line(Event e, Store s) {
    List<Hold> visited = holds.findByEventIdAndStatus(e.id, "visited").stream().filter(h -> h.storeId.equals(s.id)).toList();
    return line(s, visited, bookedVisits(e, s.id));
  }

  /** 미리 예약하고 와서 QR로 확인된 팀도 방문 1팀으로 센다 */
  long bookedVisits(Event e, Long storeId) {
    return bookings.findByEventIdAndStoreIdAndCancelledAtIsNull(e.id, storeId).stream().filter(b -> b.visitedAt != null).count();
  }

  Line line(Store s, List<Hold> visited, long booked) {
    long visits = visited.size() + booked;
    long perks = visited.stream().filter(h -> h.perk != null).count();
    int fee = (int) visits * FEE_PER_TEAM;
    return new Line(s.id, s.name, visits, fee, pilotFree ? 0 : fee, perks, (int) perks * PERK_PER_TEAM);
  }

  /** 행사 전체: 방문이 확인된 가게만 */
  public List<Line> event(Event e) {
    Map<Long, List<Hold>> byStore = new LinkedHashMap<>();
    for (Hold h : holds.findByEventIdAndStatus(e.id, "visited")) byStore.computeIfAbsent(h.storeId, k -> new ArrayList<>()).add(h);
    for (Booking b : bookings.findByEventId(e.id)) if (b.visitedAt != null) byStore.computeIfAbsent(b.storeId, k -> new ArrayList<>());
    List<Line> out = new ArrayList<>();
    byStore.forEach((id, l) -> stores.findById(id).ifPresent(s -> out.add(line(s, l, bookedVisits(e, id)))));
    out.sort(Comparator.comparingLong(Line::visits).reversed());
    return out;
  }

  public boolean pilotFree() {
    return pilotFree;
  }
}
