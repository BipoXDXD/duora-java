package bipotheking.net.duora.web;

import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Verificação pública de prontidão da aplicação sem expor detalhes internos. */
@RestController
class SaudeController {

  private final HealthEndpoint healthEndpoint;

  SaudeController(HealthEndpoint healthEndpoint) {
    this.healthEndpoint = healthEndpoint;
  }

  record SaudeResposta(boolean ok) {}

  @GetMapping("/api/saude")
  ResponseEntity<SaudeResposta> saude() {
    HealthDescriptor descriptor = healthEndpoint.healthForPath("readiness");
    if (descriptor == null) {
      descriptor = healthEndpoint.health();
    }
    boolean ok = Status.UP.equals(descriptor.getStatus());
    return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
        .body(new SaudeResposta(ok));
  }
}
