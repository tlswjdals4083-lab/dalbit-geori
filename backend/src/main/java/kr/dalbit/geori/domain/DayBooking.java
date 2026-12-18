package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 평소 날 예약: 행사가 없는 날에도 손님이 날짜·시각·인원을 골라 가게를 예약한다.
 * 사장님이 정한 하루 팀 수(preBookTeams)와 받는 시간대 안에서 바로 확정된다. 손님이 취소하면 지우고, 가게가 취소하면 cancelledAt을 남긴다.
 */
@Entity
@Table(name = "day_booking", uniqueConstraints = @UniqueConstraint(columnNames = {"storeId", "deviceId", "bookDate"}))
public class DayBooking {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;
  public Long storeId;
  public String deviceId;
  public LocalDate bookDate;
  /** 예약 시각(서비스일 기준 분, 25:30 = 1530) */
  public int bookAtMin;
  public int partySize;
  public LocalDateTime createdAt;
  /** 가게 사정으로 사장님이 취소한 시각 */
  public LocalDateTime cancelledAt;
}
