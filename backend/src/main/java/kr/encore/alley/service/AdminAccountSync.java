package kr.encore.alley.service;

import kr.encore.alley.domain.AdminUser;
import kr.encore.alley.domain.Repos.AdminUserRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 행정 계정을 .env의 ADMIN_LOGIN_ID / ADMIN_PASSWORD로 맞춘다(서버가 뜰 때마다).
 * 비밀번호는 코드에 두지 않고 .env(깃에 올리지 않음)에만 둔다. 값이 없으면 기존 계정을 그대로 쓴다.
 */
@Component
public class AdminAccountSync {
  private static final Logger log = LoggerFactory.getLogger(AdminAccountSync.class);

  private final AdminUserRepo admins;
  private final String loginId;
  private final String password;
  private final String displayName;

  public AdminAccountSync(AdminUserRepo admins, @Value("${ADMIN_LOGIN_ID:}") String loginId, @Value("${ADMIN_PASSWORD:}") String password,
      @Value("${ADMIN_NAME:}") String displayName) {
    this.displayName = displayName == null || displayName.isBlank() ? null : displayName.strip();
    this.admins = admins;
    this.loginId = loginId == null ? "" : loginId.strip();
    this.password = password == null ? "" : password.strip();
  }

  @EventListener(ApplicationReadyEvent.class)
  @Transactional
  public void sync() {
    if (loginId.isEmpty() || password.isEmpty()) return;
    BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
    AdminUser a = admins.findByLoginId(loginId)
        .or(() -> admins.findAll().stream().findFirst())
        .orElseGet(() -> {
          AdminUser n = new AdminUser();
          n.name = "김담당";
          n.org = "영등포구 야간경제팀";
          return n;
        });
    String name = displayName != null ? displayName : loginId;
    if (loginId.equals(a.loginId) && name.equals(a.name) && a.passwordHash != null && bcrypt.matches(password, a.passwordHash)) return;
    a.loginId = loginId;
    a.name = name;
    if (a.passwordHash == null || !bcrypt.matches(password, a.passwordHash)) a.passwordHash = bcrypt.encode(password);
    admins.save(a);
    log.info("행정 계정을 .env 설정({})으로 맞췄어요", loginId);
  }
}
