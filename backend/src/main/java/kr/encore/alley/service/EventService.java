package kr.encore.alley.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import kr.encore.alley.common.ApiException;
import kr.encore.alley.common.Util;
import kr.encore.alley.domain.*;
import kr.encore.alley.domain.Repos.*;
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

  public static String hhmm(Event e, LocalDateTime t) {
    return t == null ? null : Util.hhmm(minutes(e, t));
  }

  @Transactional
  public Event end(Long eventId, String source, String adminName) {
    Event e = get(eventId);
    if (e.endedAt != null) throw ApiException.conflict("EVENT_ALREADY_ENDED", "이 행사는 이미 끝났어요");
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
        holds.deleteByEventId(e.id);
        queue.deleteByEventId(e.id);
        trips.deleteByEventId(e.id);
        acts.deleteByEventId(e.id);
        push.resetEvent(e.id);
        for (StoreDay d : days.findByEventId(e.id)) {
          d.pausedUntil = null;
          if (d.repliedFreeTables >= 0) d.freeTables = d.repliedFreeTables;
        }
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
      if (e.endedAt == null && e.scenarioEndAt != null && !now.isBefore(e.scenarioEndAt)) {
        e.endedAt = e.scenarioEndAt;
        e.endSource = "scenario";
        realTimeAfterEnd(e);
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
