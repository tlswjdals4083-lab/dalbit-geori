package kr.dalbit.geori.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.dalbit.geori.api.SeoulEventsApi;
import kr.dalbit.geori.domain.PushSub;
import kr.dalbit.geori.domain.Repos.PushSubRepo;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 취향 행사 알림: 고른 장르·시간대에 맞는 서울 행사가 새로 올라오면 알린다. 화면 쪽 같은 규칙은 citizen/taste.js */
@Service
public class TasteService {
  /** 장르 키 → 서울 문화행사 분류(앞부분이 같으면 맞음)와 제목 낱말 */
  static final Map<String, List<String>> CATS = Map.of(
      "kpop", List.of("콘서트"), "jazz", List.of("클래식", "독주/독창회", "국악"),
      "musical", List.of("뮤지컬/오페라", "연극", "무용"), "festival", List.of("축제"),
      "exhibit", List.of("전시/미술"), "sports", List.of());
  static final Map<String, List<String>> WORDS = Map.of(
      "kpop", List.of("K-pop", "케이팝", "K-POP"), "jazz", List.of("재즈"),
      "sports", List.of("야구", "축구", "농구", "배구", "마라톤", "e스포츠"));
  static final Pattern HOUR = Pattern.compile("(\\d{1,2})\\s*(?::|시)");

  private final PushSubRepo subs;
  private final PushService push;
  private final SeoulEventsApi seoul;

  public TasteService(PushSubRepo subs, PushService push, SeoulEventsApi seoul) {
    this.subs = subs;
    this.push = push;
    this.seoul = seoul;
  }

  /** taste: "장르들|평일 시간대들|주말 시간대들". 시간대는 낮·저녁·밤, 비면 아무 때나 */
  public static boolean matches(String taste, Map<String, Object> e, LocalDate today) {
    String[] p = (taste + "||").split("\\|", -1);
    List<String> genres = list(p[0]), weekday = list(p[1]), weekend = list(p[2]);
    String cat = String.valueOf(e.get("category")), title = String.valueOf(e.get("title"));
    boolean genre = genres.stream().anyMatch(g -> CATS.getOrDefault(g, List.of()).stream().anyMatch(cat::startsWith)
        || WORDS.getOrDefault(g, List.of()).stream().anyMatch(title::contains));
    if (!genre) return false;
    if (weekday.isEmpty() && weekend.isEmpty()) return true;
    String slot = slot(String.valueOf(e.get("time")));
    LocalDate from = LocalDate.parse((String) e.get("start")), to = LocalDate.parse((String) e.get("end"));
    if (from.isBefore(today)) from = today;
    boolean wd = false, we = false;
    for (LocalDate d = from; !d.isAfter(to) && d.isBefore(from.plusDays(7)); d = d.plusDays(1)) {
      if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) we = true;
      else wd = true;
    }
    return wd && (slot == null ? !weekday.isEmpty() : weekday.contains(slot)) || we && (slot == null ? !weekend.isEmpty() : weekend.contains(slot));
  }

  /** 행사 시간 글에서 첫 시각으로 낮(~16시)·저녁(17~20시)·밤(21시~). 못 읽으면 null(시간대로 거르지 않는다) */
  static String slot(String time) {
    Matcher m = HOUR.matcher(time == null ? "" : time);
    if (!m.find()) return null;
    int h = Integer.parseInt(m.group(1));
    if (time.contains("오후") && h < 12) h += 12;
    return h < 17 ? "낮" : h < 21 ? "저녁" : "밤";
  }

  static List<String> list(String s) {
    return s == null || s.isBlank() ? List.of() : List.of(s.split(","));
  }

  /** 지금 맞는 행사 중 아직 안 알린 것을 알리고 본 것으로 적는다. first면 켠 직후 확인 알림 */
  @Transactional
  public int notify(PushSub s, boolean first) {
    LocalDate today = LocalDate.now(EventService.SEOUL);
    Set<String> seen = new LinkedHashSet<>(list(s.seen));
    List<Map<String, Object>> fresh = seoul.cached().stream()
        .filter(e -> !LocalDate.parse((String) e.get("end")).isBefore(today) && matches(s.taste, e, today))
        .filter(e -> !seen.contains(Integer.toHexString(e.get("title").hashCode()))).toList();
    if (fresh.isEmpty() && !first) return 0;
    for (Map<String, Object> e : fresh) seen.add(Integer.toHexString(e.get("title").hashCode()));
    List<String> keep = new ArrayList<>(seen);
    s.seen = String.join(",", keep.subList(Math.max(0, keep.size() - 400), keep.size()));
    subs.save(s);
    String title = first ? "취향 행사 알림을 켰어요" : "취향에 맞는 행사가 올라왔어요";
    String body = fresh.isEmpty() ? "맞는 행사가 올라오면 알려 드릴게요"
        : fresh.get(0).get("title") + (fresh.size() > 1 ? " 외 " + (fresh.size() - 1) + "개" : "");
    push.send(s, title, body, "/events");
    return fresh.size();
  }

  /** 서울 행사 목록은 1시간마다 새로 받으니 같은 주기로 본다 */
  @Scheduled(fixedDelay = 3_600_000, initialDelay = 300_000)
  public void tick() {
    seoul.load();
    for (PushSub s : subs.findByTasteIsNotNull()) notify(s, false);
  }
}
