package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "seat_hold")
public class Hold {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long eventId;
  public Long storeId;
  public String deviceId;
  public int partySize;
  /** held | visited | expired | cancelled */
  public String status;
  public LocalDateTime createdAt;
  public LocalDateTime expiresAt;
  /** 행사 중에 미리 맡은 자리. 종료 뒤 confirmBy까지 출발을 눌러야 유지된다. */
  public boolean preHold;
  public LocalDateTime confirmBy;
  public LocalDateTime departedAt;
  /** 막차 재알림(F-C11)을 보냈는지 */
  // 기본값이 있어야 행이 이미 있는 DB에 열을 더할 때 실패하지 않는다
  @Column(columnDefinition = "boolean default false not null")
  public boolean lastTrainNotified;
  /** 자리를 맡을 때 약속한 분산 혜택(1~2정거장 가게, 없으면 null) */
  public String perk;
  /** QR로 방문 확인한 시각(행사 시계) */
  public LocalDateTime visitedAt;
  /** 손님이 나가 테이블을 돌려준 시각. 사장님이 누르거나, 방문 뒤 오래 지나면 자동 */
  public LocalDateTime leftAt;
}
