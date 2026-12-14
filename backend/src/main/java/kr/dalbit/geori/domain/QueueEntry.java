package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "queue_entry")
public class QueueEntry {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long eventId;
  public Long storeId;
  public String deviceId;
  public int partySize;
  /** waiting | offered | accepted | expired | left */
  public String status;
  public LocalDateTime createdAt;
  public LocalDateTime offerExpiresAt;
}
