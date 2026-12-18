package kr.dalbit.geori.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.common.Util;
import kr.dalbit.geori.domain.*;
import kr.dalbit.geori.domain.Repos.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 행사, 시뮬레이션 시계(F-S07), 종료 처리(F-S03, F-A13). */
@Service
public class EventService {
  public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private final EventRepo events;
  private final StoreDayRepo days;
  private final HoldRepo holds;
  private final QueueRepo queue;
  private final TripRepo trips;
  private final ActivityRepo acts;
  private final ActionLogRepo actionLogs;
  private final SeatService seats;
  private final PushService push;

  public EventService(EventRepo events, StoreDayRepo days, HoldRepo holds, QueueRepo queue,
      TripRepo trips, ActivityRepo acts, ActionLogRepo actionLogs, SeatService seats, PushService push) {
    this.push = push;
    this.events = events;
    this.days = days;
    this.holds = holds;
    this.queue = queue;
    this.trips = trips;
    this.acts = acts;
    this.actionLogs = actionLogs;
    this.seats = seats;
  }

  public Event current() {
    return events.findFirstByOrderByIdAsc()
        .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "진행 중인 행사가 없어요"));
  }

  public java.util.List<Event> all() {
    return events.findAll();
  }

  /** 예매 페이지로 넘어간 횟수 하나 더하기. shortcut: 기기마다 거르지 않는다, 실적으로 돈을 받게 되면 기기·하루 단위로 한 번만 센다 */
  @org.springframework.transaction.annotation.Transactional
  public void ticketClick(Long id) {
    Event e = get(id);
    e.ticketClicks = (e.ticketClicks == null ? 0 : e.ticketClicks) + 1;
    events.save(e);
  }

  public Event get(Long id) {
    return events.findById(id)
        .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "행사를 찾을 수 없어요"));
  }

  /** 서버 전체가 "지금 시각"을 여기서만 가져간다. 시연 행사면 가상 시각. */
  public static LocalDateTime now(Event e) {
    if (!"simulation".equals(e.mode) || e.simAnchorVirtual == null) return LocalDateTime.now(SEOUL);
    if (e.simPaused) return e.simAnchorVirtual;
    long ms = Duration.between(e.simAnchorReal, Instant.now()).toMillis() * e.simSpeed;
    return e.simAnchorVirtual.plus(Duration.ofMillis(ms));
  }

  public static int minutes(Event e, LocalDateTime t) {
    return (int) Duration.between(e.serviceDate.atStartOfDay(), t).toMinutes();
  }

  /** 서비스일 0시 기준 "HH:MM"(자정 넘으면 24시 이상). 서비스일보다 앞선 기록(행사 날짜를 옮기기 전 응답 등)은 null. */
  public static String hhmm(Event e, LocalDateTime t) {
    if (t == null) return null;
    int m = minutes(e, t);
    return m < 0 ? null : Util.hhmm(m);
  }

  @Transactional
  public Event end(Long eventId, String source, String adminName) {
    Event e = get(eventId);
    if (e.endedAt != null) throw ApiException.conflict("EVENT_ALREADY_ENDED", "이 행사는 이미 끝났어요");
    if ("live".equals(e.mode) && e.scheduledStart != null && now(e).isBefore(e.scheduledStart))
      throw ApiException.conflict("EVENT_NOT_STARTED", "아직 시작하지 않은 행사예요");
    e.endedAt = now(e);
    e.endSource = source;
    realTimeAfterEnd(e);
    if (adminName != null) log(adminName, "event_end_manual", "event", e.id, null);
    return e;
  }

  /** A9 시뮬레이션 제어: start | pause | resume | speed | reset */
  @Transactional
  public Event simulation(Long eventId, String action, LocalDateTime originAt, Integer speed, String adminName) {
    Event e = get(eventId);
    if (!"simulation".equals(e.mode)) throw ApiException.conflict("NOT_SIMULATION", "시연용 행사에서만 쓸 수 있어요");
    LocalDateTime now = now(e);
    switch (action) {
      case "start" -> {
        if (originAt != null) e.simOriginAt = originAt;
        if (speed != null) e.simSpeed = checkSpeed(speed);
        e.simAnchorVirtual = e.simOriginAt;
        e.simAnchorReal = Instant.now();
        e.simPaused = false;
        log(adminName, "sim_started", "event", e.id, "배속 " + e.simSpeed);
      }
      case "pause" -> {
        e.simAnchorVirtual = now;
        e.simPaused = true;
        log(adminName, "sim_paused", "event", e.id, null);
      }
      case "resume" -> {
        e.simAnchorReal = Instant.now();
        e.simPaused = false;
        log(adminName, "sim_resumed", "event", e.id, null);
      }
      case "speed" -> {
        e.simAnchorVirtual = now;
        e.simAnchorReal = Instant.now();
        e.simSpeed = checkSpeed(speed);
      }
      case "reset" -> {
        clearRecords(e);
        e.endedAt = null;
        e.endSource = null;
        e.simAnchorVirtual = e.simOriginAt;
        e.simAnchorReal = Instant.now();
        e.simPaused = true;
        log(adminName, "sim_reset", "event", e.id, null);
      }
      default -> throw ApiException.bad("BAD_ACTION", "action은 start, pause, resume, speed, reset 중 하나예요");
    }
    return e;
  }

  /** 이 행사의 자리 맡기·방문·대기·내릴 역 기록을 비우고 가게 빈 테이블을 응답 때 값으로 되돌린다. */
  private void clearRecords(Event e) {
    holds.deleteByEventId(e.id);
    queue.deleteByEventId(e.id);
    trips.deleteByEventId(e.id);
    acts.deleteByEventId(e.id);
    push.resetEvent(e.id);
    for (StoreDay d : days.findByEventId(e.id)) {
      d.pausedUntil = null;
      if (d.repliedFreeTables >= 0) d.freeTables = d.repliedFreeTables;
    }
  }

  /**
   * 행정이 정하는 행사 방식과 시간. live는 실제 시각으로 돌고 종료 시각이 되면 저절로 끝난다.
   * simulation은 종료 30분 전부터 배속으로 다시 틀어 본다. 방식을 바꾸면 이 행사의 기록을 비운다(가상 시각과 실제 시각 기록이 섞이지 않게).
   */
  @Transactional
  public Event schedule(Long eventId, String mode, LocalDateTime start, LocalDateTime end, String adminName) {
    Event e = get(eventId);
    if (!"live".equals(mode) && !"simulation".equals(mode)) throw ApiException.bad("BAD_MODE", "방식은 live(실시간) 또는 simulation(시연)이에요");
    if (start == null || end == null || !end.isAfter(start)) throw ApiException.bad("BAD_SCHEDULE", "종료 시각은 시작 시각보다 뒤여야 해요");
    if (Duration.between(start, end).toHours() >= 24) throw ApiException.bad("BAD_SCHEDULE", "행사는 24시간 안에 끝나야 해요");
    if (!mode.equals(e.mode)) clearRecords(e);
    e.mode = mode;
    e.serviceDate = start.toLocalDate();
    e.scheduledStart = start;
    e.scheduledEnd = end;
    e.detectedAt = null;
    e.endedAt = null;
    e.endSource = null;
    if ("live".equals(mode)) {
      if (!end.isAfter(LocalDateTime.now(SEOUL))) { // 이미 지난 시간으로 정하면 끝난 행사로 둔다
        e.endedAt = end;
        e.endSource = "schedule";
      }
    } else {
      e.scenarioEndAt = end.plusMinutes(4);
      e.simOriginAt = end.minusMinutes(30);
      e.simAnchorVirtual = e.simOriginAt;
      e.simAnchorReal = Instant.now();
      e.simPaused = true;
    }
    log(adminName, "event_schedule", "event", e.id, mode + " " + start + " ~ " + end);
    return e;
  }

  /** 분산 혜택 효과 비교 켜기/끄기 */
  @Transactional
  public Event perkTest(Long eventId, boolean on, String adminName) {
    Event e = get(eventId);
    e.perkTest = on;
    log(adminName, on ? "perk_test_on" : "perk_test_off", "event", e.id, null);
    return e;
  }

  /**
   * 시연 중 행사가 끝나면 60배속은 10배속으로 낮춘다(60배속이면 출발 확인 5분이 5초라 누를 수 없다).
   * 10배속이면 5분이 30초라 누를 수 있고, 자리 맡기·대기 변화도 몇 분 안에 다 볼 수 있다. 1배속은 그대로 둔다.
   * 멈춘 채로 "행사 종료"를 눌러도 시계를 다시 움직인다. 멈춰 있으면 출발 확인 5분이 영영 줄지 않는다.
   */
  static void realTimeAfterEnd(Event e) {
    if (!"simulation".equals(e.mode) || e.simAnchorVirtual == null) return;
    e.simAnchorVirtual = now(e);
    e.simAnchorReal = Instant.now();
    e.simSpeed = Math.min(e.simSpeed, 10);
    e.simPaused = false;
  }

  /** 시연 시계가 넘지 않는 시각: 서비스일 다음 날 새벽 2시(26:00). 막차가 다 끊긴 뒤라 더 돌릴 이유가 없다. */
  public static LocalDateTime simLimit(Event e) {
    return e.serviceDate.plusDays(1).atTime(2, 0);
  }

  private int checkSpeed(Integer s) {
    if (s == null || !(s == 1 || s == 10 || s == 60)) throw ApiException.bad("BAD_SPEED", "배속은 1, 10, 60 중 하나예요");
    return s;
  }

  public void log(String adminName, String action, String targetType, Object targetId, String note) {
    AdminActionLog l = new AdminActionLog();
    l.adminName = adminName;
    l.at = Instant.now();
    l.action = action;
    l.targetType = targetType;
    l.targetId = String.valueOf(targetId);
    l.note = note;
    actionLogs.save(l);
  }

  /** 1초마다: 시나리오 종료 시각 확인, 지난 홀드·대기 제안 정리, 빈 자리를 다음 대기 손님에게. */
  @Scheduled(fixedDelay = 1000)
  @Transactional
  public void tick() {
    for (Event e : events.findAll()) {
      LocalDateTime now = now(e);
      if ("simulation".equals(e.mode) && e.endedAt == null && e.scenarioEndAt != null && !now.isBefore(e.scenarioEndAt)) {
        e.endedAt = e.scenarioEndAt;
        e.endSource = "scenario";
        realTimeAfterEnd(e);
      }
      // 실시간 행사: 행정이 정한 종료 시각이 되면 끝난다(더 일찍 끝나면 행정이 "지금 행사 끝남"을 누른다)
      if ("live".equals(e.mode) && e.endedAt == null && e.scheduledEnd != null && !now.isBefore(e.scheduledEnd)) {
        e.endedAt = e.scheduledEnd;
        e.endSource = "schedule";
      }
      if ("simulation".equals(e.mode) && !e.simPaused && !now.isBefore(simLimit(e))) {
        e.simAnchorVirtual = simLimit(e);
        e.simPaused = true;
        now = e.simAnchorVirtual;
      }
      seats.tick(e, now);
      push.tick(e, now);
    }
  }
}
