package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.eventos.PresencaDeEventos;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.push.ConteudoDePush;
import bipotheking.net.duora.push.EnvioDePush;
import bipotheking.net.duora.push.InscricaoDePush;
import bipotheking.net.duora.push.ResultadoDoEnvio;
import bipotheking.net.duora.push.TipoDePush;
import bipotheking.net.duora.sala.GuardasDeContas;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** Import explícito SOMENTE pelo test main E5; nenhum scan/flag/migration de produto. */
@TestConfiguration(proxyBeanMethods = false)
public class ConfiguracaoDeAvisosEntreJvms {
  public static final Instant INICIO = Instant.parse("2026-12-05T18:00:00Z"); // 15h em São Paulo

  @Bean
  @Primary
  @DependsOnDatabaseInitialization
  Clock relogioDosAvisosEntreJvms(JdbcClient jdbc) {
    // Flyway já aplicou o schema real. Estes objetos pertencem só à fixture/schema descartável.
    jdbc.sql(
            "create table if not exists fixture_aviso_relogio (id boolean primary key check(id), agora timestamptz not null)")
        .update();
    jdbc.sql("insert into fixture_aviso_relogio values (true,:agora) on conflict do nothing")
        .param("agora", INICIO.atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            "create table if not exists fixture_push_entrega (id bigint generated always as identity primary key, destino uuid not null, carga jsonb not null)")
        .update();
    jdbc.sql(
            "create table if not exists fixture_push_resultado (id boolean primary key check(id), resultado text not null)")
        .update();
    jdbc.sql("insert into fixture_push_resultado values (true,'ENTREGUE') on conflict do nothing")
        .update();
    return new Clock() {
      @Override
      public ZoneId getZone() {
        return ZoneOffset.UTC;
      }

      @Override
      public Clock withZone(ZoneId zona) {
        Clock origem = this;
        return new Clock() {
          @Override
          public ZoneId getZone() {
            return zona;
          }

          @Override
          public Clock withZone(ZoneId outra) {
            return origem.withZone(outra);
          }

          @Override
          public Instant instant() {
            return origem.instant();
          }
        };
      }

      @Override
      public Instant instant() {
        return ConfiguracaoDeAvisosEntreJvms.agora(jdbc);
      }
    };
  }

  @Bean
  @Primary
  @DependsOn("relogioDosAvisosEntreJvms")
  CoordenacaoDeAvisos coordenacaoComTempoDaFixture(
      EntityManager entidades,
      Outbox outbox,
      GuardasDeContas guardas,
      PresencaDeEventos presenca,
      GeradorDeIds ids,
      JdbcClient jdbc) {
    return new CoordenacaoComTempoDaFixture(entidades, outbox, guardas, presenca, ids, jdbc);
  }

  @Bean
  @Primary
  @DependsOn("relogioDosAvisosEntreJvms")
  EnvioDePush envioDePushSomenteNaTabela(JdbcClient jdbc, JsonMapper json) {
    return new EnvioDePush() {
      @Override
      public ResultadoDoEnvio enviar(InscricaoDePush inscricao, TipoDePush tipo) {
        return gravar(inscricao, Map.of("tipo", tipo.valor()));
      }

      @Override
      public ResultadoDoEnvio enviar(InscricaoDePush inscricao, ConteudoDePush conteudo) {
        Map<String, Object> carga = new java.util.HashMap<>();
        carga.put("tipo", conteudo.tipo().valor());
        conteudo.conexaoId().ifPresent(id -> carga.put("conexaoId", id));
        return gravar(inscricao, carga);
      }

      private ResultadoDoEnvio gravar(InscricaoDePush inscricao, Map<String, ?> carga) {
        // A fronteira externa é falsa; coordenação/claims/guards/outbox e os dois processos são
        // reais.
        jdbc.sql(
                "insert into fixture_push_entrega(destino,carga) values (:destino,cast(:carga as jsonb))")
            .param("destino", inscricao.conta().valor())
            .param("carga", json.writeValueAsString(carga))
            .update();
        String resultado =
            jdbc.sql("select resultado from fixture_push_resultado where id")
                .query(String.class)
                .single();
        if (resultado.equals("INCERTO"))
          throw new IllegalStateException("Falha simulada na fronteira externa");
        return ResultadoDoEnvio.valueOf(resultado);
      }
    };
  }

  private static Instant agora(JdbcClient jdbc) {
    return jdbc.sql("select agora from fixture_aviso_relogio where id")
        .query(OffsetDateTime.class)
        .single()
        .toInstant();
  }

  static class CoordenacaoComTempoDaFixture extends CoordenacaoDeAvisosJpa {
    private final JdbcClient jdbc;

    CoordenacaoComTempoDaFixture(
        EntityManager entidades,
        Outbox outbox,
        GuardasDeContas guardas,
        PresencaDeEventos presenca,
        GeradorDeIds ids,
        JdbcClient jdbc) {
      super(entidades, outbox, guardas, presenca, ids);
      this.jdbc = jdbc;
    }

    @Override
    Instant agoraDoBanco() {
      return ConfiguracaoDeAvisosEntreJvms.agora(jdbc);
    }
  }
}
