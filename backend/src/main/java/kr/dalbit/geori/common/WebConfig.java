package kr.dalbit.geori.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
  @Value("${app.cors-origin}")
  String origin; // 쉼표로 여러 주소(주소를 옮기는 동안 옛 주소도 받기)

  @Override
  public void addCorsMappings(CorsRegistry registry) {
    registry.addMapping("/api/**").allowedOrigins(origin.split("\\s*,\\s*")).allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE");
  }
}
