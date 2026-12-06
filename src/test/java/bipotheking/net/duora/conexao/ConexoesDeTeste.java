package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.GuardasDeContas;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Seed exclusivo de testes: sessões reais, perfis completos e conexões sob as guardas atuais. */
@TestConfiguration(proxyBeanMethods = false)
@Import(ContasDeTeste.class)
public class ConexoesDeTeste {
  private final ContasDeTeste contas;
  private final JdbcClient jdbc;
  private final GuardasDeContas guardas;
  private final AberturaDeEncontro abertura;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  public ConexoesDeTeste(
      ContasDeTeste contas,
      JdbcClient jdbc,
      GuardasDeContas guardas,
      AberturaDeEncontro abertura,
      TransactionTemplate transacao,
      Clock relogio) {
    this.contas = contas;
    this.jdbc = jdbc;
    this.guardas = guardas;
    this.abertura = abertura;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  public record Cenario(
      UUID conexao, ContaDeTeste ana, ContaDeTeste bia, ContaDeTeste terceira, UUID outraConexao) {
    @Override
    public String toString() {
      return "Cenario[credenciais omitidas]";
    }
  }

  public Cenario criar() {
    LocalDate nascimento = LocalDate.of(1990, 5, 10);
    ContaDeTeste ana = contas.criar("Ana", nascimento);
    ContaDeTeste bia = contas.criar("Bia", nascimento);
    ContaDeTeste terceira = contas.criar("Carol", nascimento);
    return new Cenario(inserir(ana, bia), ana, bia, terceira, inserir(ana, terceira));
  }

  private UUID inserir(ContaDeTeste a, ContaDeTeste b) {
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          guardas.travar(List.of(a.id(), b.id()));
          abertura.travarEstado();
          UUID id = UUID.randomUUID();
          ParDeContas par = ParDeContas.de(a.id(), b.id());
          jdbc.sql(
                  "insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
              .param("id", id)
              .param("a", par.menor().valor())
              .param("b", par.maior().valor())
              .param(
                  "em",
                  java.time.OffsetDateTime.ofInstant(relogio.instant(), java.time.ZoneOffset.UTC))
              .update();
          return id;
        }));
  }
}
