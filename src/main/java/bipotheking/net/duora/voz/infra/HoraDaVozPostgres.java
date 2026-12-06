package bipotheking.net.duora.voz.infra;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

/** Fonte única de tempo compartilhado da voz via {@code clock_timestamp()} do PostgreSQL. */
@Component
public class HoraDaVozPostgres {

  private final EntityManager entityManager;

  public HoraDaVozPostgres(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  public Instant agora() {
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery("select clock_timestamp()", Instant.class)
        .getSingleResult();
  }
}
