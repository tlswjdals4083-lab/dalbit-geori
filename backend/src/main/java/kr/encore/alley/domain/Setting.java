package kr.encore.alley.domain;

import jakarta.persistence.*;

/** 서버가 스스로 만든 값(웹 푸시 VAPID 키 등)을 남겨 두는 곳. */
@Entity
@Table(name = "app_setting")
public class Setting {
  @Id
  public String settingKey;
  @Column(length = 500)
  public String settingValue;
}
