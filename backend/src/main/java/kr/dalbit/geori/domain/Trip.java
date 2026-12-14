package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "trip")
public class Trip {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long eventId;
  public String deviceId;
  public Long destStationId;
  /** recommended(추천 동선) | fastest(가장 빠른 동선) */
  public String routeKind;
  /** 이 동선에서 타는 역(정할 때의 혼잡·무정차를 보고 고름) */
  public String boardName;
  public Double boardLat;
  public Double boardLng;
  public LocalDateTime createdAt;
}
