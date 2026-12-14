package kr.dalbit.geori.api;

import java.time.Duration;
import kr.dalbit.geori.common.ApiException;
import kr.dalbit.geori.domain.Photo;
import kr.dalbit.geori.domain.Repos.PhotoRepo;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 사장님이 올린 사진 보여 주기(손님 화면의 img src). 사진은 바뀌지 않으므로 오래 캐시한다. */
@RestController
@RequestMapping("/api/v1/photos")
public class PhotoApi {
  private final PhotoRepo photos;

  public PhotoApi(PhotoRepo photos) {
    this.photos = photos;
  }

  @GetMapping("/{id}")
  public ResponseEntity<byte[]> get(@PathVariable Long id) {
    Photo p = photos.findById(id).orElseThrow(() -> ApiException.notFound("PHOTO_NOT_FOUND", "사진을 찾을 수 없어요"));
    return ResponseEntity.ok().contentType(MediaType.parseMediaType(p.contentType))
        .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
        .header("X-Content-Type-Options", "nosniff").body(p.data);
  }
}
