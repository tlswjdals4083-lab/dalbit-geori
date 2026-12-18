package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "event")
public class Event {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public String name;
  public LocalDate serviceDate;
  public String venueName;
  public double venueLat;
  public double venueLng;
  public Long originStationId;
  /** 실시간 도시데이터 장소 이름: 행사장 쪽, 출발역 쪽 */
  public String cityArea;
  public String originCityArea;
  /** 행사 자체의 예매·안내 페이지(없으면 버튼을 안 보인다) */
  public String ticketUrl;
  /** 앱에서 예매 페이지로 넘어간 횟수(누가 눌렀는지는 남기지 않는다). 구단·예매처에 보여 줄 송객 실적 */
  public Integer ticketClicks;
  /** 행사 시작. 실시간 행사는 행정 화면에서 시작·종료를 정한다. */
  public LocalDateTime scheduledStart;
  public LocalDateTime scheduledEnd;
  /** 분산 혜택 효과 비교: 켜면 기기의 절반에게만 혜택을 보여 주고 두 묶음의 1~2정거장 방문을 비교한다 */
  @Column(columnDefinition = "boolean default false not null")
  public boolean perkTest;
  /** 실시간 행사에서 도시데이터로 종료를 감지한 시각. 검증용 기록이고 종료 처리는 예정 시각·행정이 한다. */
  public LocalDateTime detectedAt;
  /** 시연 시나리오의 종료 시각. 이 가상 시각이 되면 자동 종료(F-S03 대체). */
  public LocalDateTime scenarioEndAt;
  public LocalDateTime endedAt;
  public String endSource;
  /** simulation(배속 시연) | live(실제 시각) */
  public String mode;
  public LocalDateTime simOriginAt;
  public int simSpeed = 10;
  public Instant simAnchorReal;
  public LocalDateTime simAnchorVirtual;
  public boolean simPaused = true;
}
