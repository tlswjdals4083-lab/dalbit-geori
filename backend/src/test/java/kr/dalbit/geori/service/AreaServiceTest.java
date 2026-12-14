package kr.dalbit.geori.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.dalbit.geori.domain.Event;
import org.junit.jupiter.api.Test;

/** 1~2정거장 세기, 인파 어림, 나가는 시각별 역 붐빔. */
class AreaServiceTest {
  @Test
  void hopsCountStopsButNotTransfers() {
    // A(1호선) - B(1호선) - C(1호선) - D(1호선), C(2호선) - E(2호선). C끼리는 갈아타기
    List<SubwayRouteService.Node> ns = List.of(
        new SubwayRouteService.Node(0, "A", "1", 0, 0, "a"), new SubwayRouteService.Node(1, "B", "1", 0, 0, "b"),
        new SubwayRouteService.Node(2, "C", "1", 0, 0, "c1"), new SubwayRouteService.Node(3, "D", "1", 0, 0, "d"),
        new SubwayRouteService.Node(4, "C", "2", 0, 0, "c2"), new SubwayRouteService.Node(5, "E", "2", 0, 0, "e"));
    List<List<SubwayRouteService.Edge>> g = new ArrayList<>();
    for (int i = 0; i < ns.size(); i++) g.add(new ArrayList<>());
    int[][] links = {{0, 1}, {1, 2}, {2, 3}, {2, 4}, {4, 5}};
    for (int[] l : links) {
      g.get(l[0]).add(new SubwayRouteService.Edge(l[1], 1));
      g.get(l[1]).add(new SubwayRouteService.Edge(l[0], 1));
    }
    Map<String, Integer> h = SubwayRouteService.hops(ns, g, "A", 2);
    assertEquals(Map.of("A", 0, "B", 1, "C", 2), h); // D, E는 3정거장이라 빠짐
    Map<String, Integer> fromB = SubwayRouteService.hops(ns, g, "B", 2);
    assertEquals(2, fromB.get("E")); // B→C(1), C 갈아타기(0), C→E(2)
    assertEquals(2, fromB.get("D"));
  }

  @Test
  void crowdIsWorstRightAfterEndAtTheVenue() {
    assertEquals(4, AreaService.modelRank(5, 0));
    assertEquals(3, AreaService.modelRank(5, 1));
    assertEquals(2, AreaService.modelRank(5, 2));
    assertEquals(2, AreaService.modelRank(-60, 0)); // 행사 중
    assertEquals(1, AreaService.modelRank(-60, 2));
  }

  @Test
  void leaveSlotsMarkNow() {
    Event e = new Event();
    e.serviceDate = LocalDate.of(2026, 9, 5);
    e.scheduledEnd = LocalDateTime.of(2026, 9, 5, 21, 30);
    List<AreaService.Slot> s = AreaService.leave(e, LocalDateTime.of(2026, 9, 5, 21, 10)); // 종료 20분 전
    assertEquals(6, s.size());
    assertEquals("21:00", s.get(0).at());
    assertTrue(s.get(0).now()); // -30 칸
    assertTrue(s.get(2).waitMin() > s.get(1).waitMin()); // 종료 시각이 15분 전보다 붐빔
    assertTrue(AreaService.leave(e, LocalDateTime.of(2026, 9, 5, 22, 40)).isEmpty()); // 끝나고 70분
  }
}
