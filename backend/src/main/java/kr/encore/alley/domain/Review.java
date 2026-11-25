package kr.encore.alley.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** 방문 확인(QR)한 손님만 남길 수 있는 리뷰. demo=true는 시연용 예시. */
@Entity
@Table(name = "review")
public class Review {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;
  public Long storeId;
  public Long eventId;
  public Long holdId;
  public String deviceId;
  public int rating;
  @Column(length = 300)
  public String text;
  public Instant createdAt;
  public boolean demo;
}
