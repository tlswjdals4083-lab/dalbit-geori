package kr.encore.alley.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "activity_log")
public class Activity {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long eventId;
  public LocalDateTime at;
  public String type;
  public Long storeId;
  public String deviceId;
}
