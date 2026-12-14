package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "station")
public class Station {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public String name;
  public String line;
  public String lineColor;
  public double lat;
  public double lng;
  /** 행사 출발역에서 이 역 방향 막차 출발 시각(서비스일 기준 분, 24:28 = 1468). 시연값. */
  public int lastTrainMin;
  /** 출발역에서 이 역까지 타는 시간(분). 시연값. */
  public int rideMin;
  /** 서울시 지하철역 정보로 자동으로 넣은 역. 타는 시간과 막차는 노선망으로 어림한 값이다. */
  public Boolean estimated;
  /** 막차를 어디서 얻었나: timetable(서울시 역 시간표로 계산) | estimate(어림) | null(시연값) */
  public String lastTrainSource;
  /** 막차를 시간표로 마지막에 맞춘 날. 일주일 지나면 다시 맞춘다. */
  public LocalDate lastTrainChecked;
  /** 막차를 탔을 때 내릴 역 도착 시각(서비스일 기준 분). 시간표로 계산했을 때만. */
  public Integer lastTrainArriveMin;
}
