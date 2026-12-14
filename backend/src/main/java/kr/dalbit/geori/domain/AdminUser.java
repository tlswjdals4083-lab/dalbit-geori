package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "admin_user")
public class AdminUser {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public String loginId;
  public String passwordHash;
  public String name;
  public String org;
}
