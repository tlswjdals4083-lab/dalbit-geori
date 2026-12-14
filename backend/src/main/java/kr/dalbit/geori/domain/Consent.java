package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "consent_record")
public class Consent {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  /** device | store */
  public String subjectType;
  public String subjectId;
  public String docType;
  public String version;
  public boolean agreed;
  public Instant at;
}
