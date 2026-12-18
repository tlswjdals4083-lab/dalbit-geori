package kr.dalbit.geori.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import kr.dalbit.geori.service.AiService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MerchantAiApiTest {
  @Test
  void 매출_시뮬레이션은_할인_없음과_할인_두_줄() {
    // 테이블 4개 × 2회전 × 50%(기록 없음 가정) = 4팀, 할인하면 × 1.2 = 4.8 → 5팀
    var sim = MerchantAiApi.simulate(4, 2, null, null, 2.5, 20000, 10, false);
    Map<String, Object> none = sim.rows().get(0), off = sim.rows().get(1);
    assertEquals(4L, none.get("teams"));
    assertEquals(10L, none.get("people"));
    assertEquals(200000L, none.get("sales"));
    assertEquals(4000L, none.get("fee"));
    assertEquals(196000L, none.get("net"));
    assertEquals(5L, off.get("teams"));
    assertEquals(13L, off.get("people")); // 12.5 → 13
    assertEquals(26000L, off.get("discount"));
    assertEquals(260000L - 26000L - 5000L, off.get("net"));
  }

  @Test
  void 첫_행사는_수수료_0원이고_기록은_범위_안으로() {
    var sim = MerchantAiApi.simulate(3, 1, 3.0, 9.0, 2, 10000, 0, true);
    assertEquals(1, sim.rows().size()); // 할인 0%면 한 줄
    assertEquals(0L, sim.rows().get(0).get("fee"));
    assertEquals(0.95, sim.fill()); // 기록이 이상해도 95%를 넘지 않음
    assertEquals(1.6, sim.lift());
  }

  @Test
  void AI_답에서_생각_과정은_빼고_글만() {
    var root = JsonMapper.builder().build().readTree("""
        {"candidates":[{"content":{"parts":[{"text":"생각","thought":true},{"text":"• 팁 하나"},{"text":"\\n• 팁 둘"}]}}]}""");
    assertEquals("• 팁 하나\n• 팁 둘", AiService.text(root));
  }
}
