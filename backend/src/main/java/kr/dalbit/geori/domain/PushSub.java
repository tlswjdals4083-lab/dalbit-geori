package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** 웹 푸시 구독(F-C04). 기기·행사마다 하나. 알림 주소는 브라우저 푸시 서비스의 주소라 개인을 알아볼 수 없다. */
@Entity
@Table(name = "push_subscription")
public class PushSub {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;
  public Long eventId;
  public String deviceId;
  @Column(length = 1000)
  public String endpoint;
  public String p256dh;
  public String auth;
  /** 알림 차례(R-05): 0, 1, 2 → 종료 뒤 0, 10, 20분 */
  public int wave;
  public boolean endNotified;
  /** 사장님 알림 구독이면 가게 id(eventId는 비어 있음). 손님이 자리를 맡거나 줄을 서면 알린다. */
  public Long storeId;
  /** 취향 행사 알림이면 고른 장르와 시간대("kpop,jazz|저녁,밤|낮"). 알림을 켠 사람만 서버에 둔다 */
  @Column(length = 200)
  public String taste;
  /** 이미 알린 서울 행사(제목 해시, 쉼표로). 같은 행사를 두 번 알리지 않는다 */
  @Column(length = 4000)
  public String seen;
  public Instant createdAt;
}
