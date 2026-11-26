package kr.encore.alley;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableJpaRepositories(considerNestedRepositories = true)
public class BackendApplication {

  public static void main(String[] args) {
    jdbcFromDatabaseUrl(System.getenv("DATABASE_URL")).forEach(System::setProperty);
    SpringApplication.run(BackendApplication.class, args);
  }

  /**
   * Render PostgreSQL의 연결 문자열(postgresql://사용자:비밀번호@호스트[:포트]/DB)을 스프링 설정으로 바꾼다.
   * 없으면 빈 Map → 지금처럼 H2 파일 DB(재배포하면 비어 다시 시연 데이터로 시작).
   */
  static java.util.Map<String, String> jdbcFromDatabaseUrl(String url) {
    if (url == null || url.isBlank()) return java.util.Map.of();
    java.net.URI u = java.net.URI.create(url.strip().replaceFirst("^postgres(ql)?://", "postgresql://"));
    String[] cred = u.getRawUserInfo() == null ? new String[] {"", ""} : u.getRawUserInfo().split(":", 2);
    String dec0 = java.net.URLDecoder.decode(cred[0], java.nio.charset.StandardCharsets.UTF_8);
    String dec1 = cred.length > 1 ? java.net.URLDecoder.decode(cred[1], java.nio.charset.StandardCharsets.UTF_8) : "";
    return java.util.Map.of(
        "spring.datasource.url", "jdbc:postgresql://" + u.getHost() + ":" + (u.getPort() < 0 ? 5432 : u.getPort()) + u.getPath(),
        "spring.datasource.username", dec0,
        "spring.datasource.password", dec1);
  }
}
