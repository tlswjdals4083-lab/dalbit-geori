package kr.dalbit.geori.api;

import java.util.*;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.domain.Repos.*;
import kr.dalbit.geori.service.EventService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 구청이 부적절한 리뷰를 지운다(욕설·시험 글 등). 지운 일은 작업 기록에 이유와 함께 남는다. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminReviewApi {
  private final AdminApi admin;
  private final ReviewRepo reviews;
  private final EventService events;

  public AdminReviewApi(AdminApi admin, ReviewRepo reviews, EventService events) {
    this.admin = admin;
    this.reviews = reviews;
    this.events = events;
  }

  /** 가게의 최근 리뷰 20개 */
  @GetMapping("/stores/{storeId}/reviews")
  public List<Map<String, Object>> list(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long storeId) {
    admin.auth(auth);
    return reviews.findTop20ByStoreIdOrderByIdDesc(storeId).stream().map(r -> {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("reviewId", r.id);
      m.put("rating", r.rating);
      m.put("text", r.text);
      m.put("demo", r.demo);
      return m;
    }).toList();
  }

  /** 리뷰 지우기: 이유가 꼭 있어야 한다 */
  @DeleteMapping("/reviews/{reviewId}")
  @Transactional
  public Map<String, Object> delete(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long reviewId,
      @RequestParam(required = false) String reason) {
    String who = admin.auth(auth);
    String why = AdminApi.reason(reason);
    var r = reviews.findById(reviewId).orElseThrow(() -> ApiException.notFound("REVIEW_NOT_FOUND", "리뷰를 찾을 수 없어요"));
    reviews.delete(r);
    events.log(who, "review_deleted", "store", r.storeId, why);
    return Map.of("ok", true);
  }
}
