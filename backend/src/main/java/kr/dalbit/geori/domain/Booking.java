package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 행사 전 미리 예약. 앱에서 예약하면 사장님이 정한 팀 수 안에서 바로 확정된다(source=app).
 * 손님이 취소하면 지우고, 가게가 취소하면 cancelledAt을 남겨 손님 화면에 알린다.
 */
@Entity
@Table(name = "pre_booking", uniqueConstraints = @UniqueConstraint(columnNames = {"eventId", "storeId", "deviceId"}))
public class Booking {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;
  public Long eventId;
  public Long storeId;
  public String deviceId;
  /** 예약한 시각(서비스일 기준 분, 25:30 = 1530) */
  public int bookAtMin;
  public int partySize;
  /** app(앱에서 예약) | self(예전 방식: 손님이 직접 남김) */
  public String source;
  public LocalDateTime createdAt;
  /** 행사 날 가게 QR로 방문을 확인한 시각 */
  public LocalDateTime visitedAt;
  /** 가게 사정으로 사장님이 취소한 시각 */
  public LocalDateTime cancelledAt;
  /** 손님이 나가 테이블을 돌려준 시각 */
  public LocalDateTime leftAt;
}
