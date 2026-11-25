package kr.encore.alley.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import kr.encore.alley.common.ApiException;
import kr.encore.alley.domain.Consent;
import kr.encore.alley.domain.Repos.ConsentRepo;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 동의 기록(R-22). 회원가입 없이 기기 ID 또는 가게 단위로 항목별 동의를 남긴다. */
@Service
public class ConsentService {
  public static final String VERSION = "2026.11";

  /** docType -> 필수 여부 */
  public static final Map<String, Boolean> CITIZEN_DOCS =
      Map.of("citizen_privacy", true, "citizen_station_stats", false);
  public static final Map<String, Boolean> MERCHANT_DOCS =
      Map.of("merchant_terms", true, "merchant_info", true, "merchant_contact", false);

  private final ConsentRepo repo;

  public ConsentService(ConsentRepo repo) {
    this.repo = repo;
  }

  public record Item(String docType, boolean agreed) {}

  public void record(String subjectType, String subjectId, List<Item> items, Map<String, Boolean> docs) {
    for (var d : docs.entrySet()) {
      boolean agreed = items.stream().anyMatch(i -> i.docType().equals(d.getKey()) && i.agreed());
      if (d.getValue() && !agreed) throw ApiException.bad("REQUIRED_CONSENT_MISSING", "필수 항목에 동의해 주세요");
    }
    for (Item i : items) {
      if (!docs.containsKey(i.docType())) continue;
      Consent c = new Consent();
      c.subjectType = subjectType;
      c.subjectId = subjectId;
      c.docType = i.docType();
      c.version = VERSION;
      c.agreed = i.agreed();
      c.at = Instant.now();
      repo.save(c);
    }
  }

  /** 문서별 가장 최근 기록 기준으로, 현재 버전 필수 항목에 모두 동의했는가. */
  public boolean hasRequired(String subjectType, String subjectId, Map<String, Boolean> docs) {
    List<Consent> all = repo.findBySubjectTypeAndSubjectIdOrderByIdAsc(subjectType, subjectId);
    return docs.entrySet().stream().filter(Map.Entry::getValue).allMatch(d -> {
      Consent last = null;
      for (Consent c : all) if (c.docType.equals(d.getKey())) last = c;
      return last != null && last.agreed && VERSION.equals(last.version);
    });
  }

  public void requireCitizen(String deviceId) {
    if (!hasRequired("device", deviceId, CITIZEN_DOCS))
      throw new ApiException(HttpStatus.FORBIDDEN, "AGREEMENT_REQUIRED", "먼저 동의 화면에서 필수 항목에 동의해 주세요");
  }

  /** 내 기록 지우기: 동의 철회 기록만 남긴다. */
  public void withdrawCitizen(String deviceId) {
    for (String doc : CITIZEN_DOCS.keySet()) {
      Consent c = new Consent();
      c.subjectType = "device";
      c.subjectId = deviceId;
      c.docType = doc;
      c.version = VERSION;
      c.agreed = false;
      c.at = Instant.now();
      repo.save(c);
    }
  }
}
