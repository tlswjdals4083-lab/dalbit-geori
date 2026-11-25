package kr.encore.alley.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "store_event_status")
public class StoreDay {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long eventId;
  public Long storeId;
  /** accept | decline | null(아직 응답 없음) */
  public String reply;
  public LocalDateTime repliedAt;
  public int freeTables;
  public LocalDateTime pausedUntil;
  public boolean queueOpen = true;
  /** 행사 중 미리 맡기를 받을 테이블 수. -1이면 빈 테이블의 절반. */
  public int preHoldMax = -1;
  /** 사장님이 응답할 때 알린 빈 테이블 수. 시연 "처음으로" 때 되돌린다. */
  public int repliedFreeTables = -1;
}
