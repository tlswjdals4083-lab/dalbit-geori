package kr.encore.alley.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** 사장님이 올린 가게·메뉴 사진. 화면에서 1024px JPEG로 줄여 올리고, /api/v1/photos/{id}로 보여 준다. */
@Entity
@Table(name = "store_photo")
public class Photo {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;
  public Long storeId;
  public String contentType;
  @Column(columnDefinition = "bytea") // PostgreSQL·H2(PostgreSQL 모드) 둘 다 되는 이진 형식
  public byte[] data;
  public Instant createdAt;
}
