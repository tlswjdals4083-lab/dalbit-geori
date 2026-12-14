package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 행사 전 미리 예약. 지금은 손님이 예약 페이지(네이버 예약·캐치테이블·전화)에서 예약한 뒤 "예약했어요"로 직접 남긴다(source=self).
 * 나중에 예약 플랫폼과 연계하면 source=naver·catchtable로 받아 오고, 앱 안 자체 예약(source=app)으로 넓힌다.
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
  /** self(손님이 남김) | naver | catchtable | app */
  public String source;
  public LocalDateTime createdAt;
  /** 행사 날 가게 QR로 방문을 확인한 시각 */
  public LocalDateTime visitedAt;
}
