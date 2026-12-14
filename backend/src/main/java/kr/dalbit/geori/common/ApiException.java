package kr.dalbit.geori.common;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** API 명세서 7장의 오류 코드를 그대로 돌려준다: {"code": "...", "message": "..."} */
public class ApiException extends RuntimeException {
  public final HttpStatus status;
  public final String code;

  public ApiException(HttpStatus status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public static ApiException notFound(String code, String message) {
    return new ApiException(HttpStatus.NOT_FOUND, code, message);
  }

  public static ApiException conflict(String code, String message) {
    return new ApiException(HttpStatus.CONFLICT, code, message);
  }

  public static ApiException bad(String code, String message) {
    return new ApiException(HttpStatus.BAD_REQUEST, code, message);
  }

  @RestControllerAdvice
  public static class Handler {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, String>> api(ApiException e) {
      return ResponseEntity.status(e.status).body(Map.of("code", e.code, "message", e.getMessage()));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<Map<String, String>> header(MissingRequestHeaderException e) {
      String h = e.getHeaderName();
      HttpStatus s = "X-Device-Id".equals(h) ? HttpStatus.BAD_REQUEST : HttpStatus.UNAUTHORIZED;
      return ResponseEntity.status(s)
          .body(Map.of("code", "AUTH_REQUIRED", "message", h + " 헤더가 필요해요"));
    }
  }
}
