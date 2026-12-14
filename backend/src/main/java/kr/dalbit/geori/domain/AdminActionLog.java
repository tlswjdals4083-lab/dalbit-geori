package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "admin_action_log")
public class AdminActionLog {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public String adminName;
  public Instant at;
  public String action;
  public String targetType;
  public String targetId;
  public String note;
}
