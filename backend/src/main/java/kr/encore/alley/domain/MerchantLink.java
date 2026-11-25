package kr.encore.alley.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "merchant_link")
public class MerchantLink {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long storeId;
  public String tokenHash;
  public Instant createdAt;
  public Instant revokedAt;
  public Instant lastUsedAt;
}
