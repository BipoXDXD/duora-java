package bipotheking.net.duora.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "management.endpoint.health.probes.enabled=true",
      "management.endpoint.health.group.readiness.include=readinessState,db",
      "management.endpoint.health.show-details=never"
    })
@AutoConfigureMockMvc
class SaudeApiTest {

  @Autowired private MockMvc mvc;
  @Autowired private HealthContributorRegistry registry;

  @Test
  void saudeSemSessaoDa200() throws Exception {
    mvc.perform(get("/api/saude"))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"ok\":true}", JsonCompareMode.STRICT));
  }

  @Test
  void saudeComBancoForaDa503() throws Exception {
    HealthContributor original = registry.unregisterContributor("db");
    try {
      registry.registerContributor("db", (HealthIndicator) () -> Health.down().build());
      mvc.perform(get("/api/saude"))
          .andExpect(status().isServiceUnavailable())
          .andExpect(content().json("{\"ok\":false}", JsonCompareMode.STRICT));
    } finally {
      registry.unregisterContributor("db");
      if (original != null) {
        registry.registerContributor("db", original);
      }
    }
  }
}
