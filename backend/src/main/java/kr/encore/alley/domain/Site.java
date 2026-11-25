package kr.encore.alley.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** 달빛야장 후보 행정동. 현장 확인(site_check)은 MVP에서 같은 행에 둔다. */
@Entity
@Table(name = "site")
public class Site {
  @Id
  public String dongCd;
  public String name;
  public String gu;
  public String quarter;
  public double salesEok;
  public double nightShare;
  public int nightPop;
  public boolean checked;
  public Instant checkedAt;
}
