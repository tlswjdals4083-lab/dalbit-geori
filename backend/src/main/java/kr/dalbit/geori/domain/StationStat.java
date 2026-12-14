package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "station_stat")
public class StationStat {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long eventId;
  public String line;
  public String station;
  public double ratio;
  public boolean blocked;
}
