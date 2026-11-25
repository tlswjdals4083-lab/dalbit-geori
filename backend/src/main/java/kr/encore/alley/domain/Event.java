package kr.encore.alley.domain;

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
  public LocalDateTime scheduledEnd;
  /** 시연 시나리오의 종료 시각. 이 가상 시각이 되면 자동 종료(F-S03 대체). */
  public LocalDateTime scenarioEndAt;
  public LocalDateTime endedAt;
  public String endSource;
  /** simulation | live */
  public String mode;
  public LocalDateTime simOriginAt;
  public int simSpeed = 10;
  public Instant simAnchorReal;
  public LocalDateTime simAnchorVirtual;
  public boolean simPaused = true;
}
