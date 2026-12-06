package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.voz.CotasDeVoz;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada;
import bipotheking.net.duora.web.CodigoWeb;
import jakarta.persistence.EntityManager;
import java.io.Serial;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.hibernate.Session;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cotas móveis por conta compartilhadas no PostgreSQL 18 para {@code VOZ_SINAL} (60/10s) e {@code
 * VOZ_CREDENCIAIS} (20/1h).
 */
@Repository
class CotasDeVozJpa implements CotasDeVoz {

  private final EntityManager entityManager;
  private final HoraDaVozPostgres hora;
  private final GeradorDeIds ids;

  CotasDeVozJpa(EntityManager entityManager, HoraDaVozPostgres hora, GeradorDeIds ids) {
    this.entityManager = entityManager;
    this.hora = hora;
    this.ids = ids;
  }

  @Override
  @Transactional
  public void exigir(ContaId conta, String regra) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(regra, "regra");
    ConfigCota config = configPara(regra);

    entityManager.flush();
    // Serializa por conta entre JVMs; namespace distinto de GuardasDeContas e StreamsJdbc.
    entityManager
        .unwrap(Session.class)
        .createNativeQuery(
            """
            select true from (
              select pg_advisory_xact_lock(hashtext('duora.voz.cota'), hashtext(cast(:conta as text)))
            ) trava
            """,
            Boolean.class)
        .setParameter("conta", conta.valor())
        .getSingleResult();

    Instant agora = hora.agora();
    Instant inicioJanela = agora.minus(config.janela());
    Object[] resumo =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select count(*) as total, min(em) as mais_antigo from voz_consumo_taxa
                where conta_id = :conta and regra = :regra and em > :inicio
                """,
                Object[].class)
            .addScalar("total", Long.class)
            .addScalar("mais_antigo", Instant.class)
            .setParameter("conta", conta.valor())
            .setParameter("regra", regra)
            .setParameter("inicio", inicioJanela)
            .getSingleResult();

    long usados = ((Number) resumo[0]).longValue();
    if (usados >= config.limite()) {
      Instant maisAntigo = (Instant) resumo[1];
      Duration espera =
          maisAntigo == null
              ? config.janela()
              : Duration.between(agora, maisAntigo.plus(config.janela()));
      if (espera.isNegative() || espera.isZero()) {
        espera = Duration.ofSeconds(1);
      } else if (espera.getNano() > 0) {
        espera = Duration.ofSeconds(espera.getSeconds() + 1);
      }
      throw new LimiteDeVozExcedido(espera);
    }

    int inseridas =
        entityManager
            .createNativeQuery(
                """
                insert into voz_consumo_taxa (id, conta_id, regra, em)
                values (:id, :conta, :regra, :em)
                """)
            .setParameter("id", ids.novo())
            .setParameter("conta", conta.valor())
            .setParameter("regra", regra)
            .setParameter("em", agora)
            .executeUpdate();
    if (inseridas != 1) {
      throw new IllegalStateException("Falha ao registrar consumo de cota de voz");
    }
  }

  int apagarAntigos(Instant limite) {
    entityManager.flush();
    int apagadas =
        entityManager
            .createNativeQuery(
                """
                delete from voz_consumo_taxa where id in (
                  select id from voz_consumo_taxa where em < :limite
                  order by em, id limit 1000 for update skip locked
                )
                """)
            .setParameter("limite", limite)
            .executeUpdate();
    entityManager.clear();
    return apagadas;
  }

  @Transactional(readOnly = true)
  long contarAntigos(Instant limite) {
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery("select count(*) from voz_consumo_taxa where em < :limite", Long.class)
        .setParameter("limite", limite)
        .getSingleResult();
  }

  private static ConfigCota configPara(String regra) {
    return switch (regra) {
      case SINAL -> new ConfigCota(RegrasDeChamada.LIMITE_SINAL, RegrasDeChamada.JANELA_SINAL);
      case CREDENCIAIS ->
          new ConfigCota(RegrasDeChamada.LIMITE_CREDENCIAIS, RegrasDeChamada.JANELA_CREDENCIAIS);
      default -> throw new IllegalArgumentException("Regra de cota de voz inválida: " + regra);
    };
  }

  private record ConfigCota(int limite, Duration janela) {}

  private static final class LimiteDeVozExcedido extends ErroDeNegocio {
    @Serial private static final long serialVersionUID = 1L;

    LimiteDeVozExcedido(Duration espera) {
      super(
          CodigoWeb.LIMITE_DE_TAXA,
          "Muitas tentativas de voz. Aguarde alguns segundos.",
          Map.of(),
          espera);
    }
  }
}
