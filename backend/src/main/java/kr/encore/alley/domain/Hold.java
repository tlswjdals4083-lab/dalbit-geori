package kr.encore.alley.domain;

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
  public boolean lastTrainNotified;
}
