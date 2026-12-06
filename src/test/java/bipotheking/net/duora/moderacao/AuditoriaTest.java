package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class AuditoriaTest extends BancoDeTeste {

  @Autowired private Auditoria auditoria;
  @Autowired private ContasDeTeste contas;
  @Autowired private PlatformTransactionManager gerenciador;

  @Test
  void registraNaTransacaoCorrente() {
    ContaDeTeste admin = contas.criar("Mod", LocalDate.of(1990, 1, 1));
    ContaDeTeste alvo = contas.criar("Alvo", LocalDate.of(1992, 2, 2));

    new TransactionTemplate(gerenciador)
        .executeWithoutResult(_ ->
            auditoria.registrar(
                admin.id(),
                TipoDeAcao.DENUNCIA_CONFIRMADA,
                Optional.of(alvo.id()),
                Optional.of("denuncia-1"),
                Nota.de("Violou termos")));

    PaginaDeAuditoria pagina = auditoria.pagina(Optional.empty(), 50);
    assertThat(pagina.itens()).hasSize(1);
    RegistroDeAuditoria reg = pagina.itens().getFirst();
    assertThat(reg.adminApelido()).isEqualTo("Mod");
    assertThat(reg.tipo()).isEqualTo(TipoDeAcao.DENUNCIA_CONFIRMADA);
    assertThat(reg.alvoApelido()).contains("Alvo");
    assertThat(reg.referencia()).contains("denuncia-1");
    assertThat(reg.nota()).contains("Violou termos");
    assertThat(reg.criadaEm()).isEqualTo(relogio.instant());
    assertThat(pagina.proximaAntesDe()).isEmpty();
  }

  @Test
  void foraDeTransacaoFalha() {
    ContaDeTeste admin = contas.criar("Mod", LocalDate.of(1990, 1, 1));

    assertThatThrownBy(() ->
            auditoria.registrar(
                admin.id(),
                TipoDeAcao.CONTA_BANIDA,
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  @Test
  void auditoriaRecusaUpdateEDelete() {
    ContaDeTeste admin = contas.criar("Mod", LocalDate.of(1990, 1, 1));
    new TransactionTemplate(gerenciador)
        .executeWithoutResult(_ ->
            auditoria.registrar(
                admin.id(),
                TipoDeAcao.FOTO_APROVADA,
                Optional.empty(),
                Optional.of("foto-1"),
                Optional.empty()));

    long seq = jdbc.sql("select seq from acao_admin").query(Long.class).single();

    assertThatThrownBy(() ->
            jdbc.sql("update acao_admin set nota = 'adulterada' where seq = :seq")
                .param("seq", seq)
                .update())
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("acao_admin é somente inclusão");

    assertThatThrownBy(
            () -> jdbc.sql("delete from acao_admin where seq = :seq").param("seq", seq).update())
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("acao_admin é somente inclusão");

    assertThat(jdbc.sql("select count(*) from acao_admin").query(Long.class).single()).isOne();
  }

  @Test
  void acaoQueFalhaNaoDeixaAuditoriaEAuditoriaQueFalhaDesfazAcao() {
    ContaDeTeste admin = contas.criar("Mod", LocalDate.of(1990, 1, 1));
    ContaDeTeste alvo = contas.criar("Alvo", LocalDate.of(1992, 2, 2));

    assertThatThrownBy(() ->
            new TransactionTemplate(gerenciador)
                .executeWithoutResult(_ -> {
                  auditoria.registrar(
                      admin.id(),
                      TipoDeAcao.CONTA_BANIDA,
                      Optional.of(alvo.id()),
                      Optional.empty(),
                      Optional.empty());
                  jdbc.sql("update conta set estado = :estado where id = :id")
                      .param("estado", EstadoConta.BANIDA.name())
                      .param("id", alvo.id().valor())
                      .update();
                  throw new IllegalStateException("falha depois de auditar");
                }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(jdbc.sql("select count(*) from acao_admin").query(Long.class).single()).isZero();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", alvo.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("ATIVA");
  }

  @Test
  void paginaPorKeysetSemRepetirEFallbackParaContaExcluida() {
    ContaDeTeste admin = contas.criar("Mod", LocalDate.of(1990, 1, 1));
    ContaDeTeste excluida = contas.criar(EstadoConta.EXCLUIDA, LocalDate.of(1992, 2, 2));

    new TransactionTemplate(gerenciador)
        .executeWithoutResult(_ -> {
          for (int i = 0; i < 120; i++) {
            relogio.avancar(Duration.ofSeconds(1));
            auditoria.registrar(
                admin.id(),
                TipoDeAcao.DENUNCIA_DESCARTADA,
                Optional.of(excluida.id()),
                Optional.of("ref-" + i),
                Optional.empty());
          }
        });

    PaginaDeAuditoria p1 = auditoria.pagina(Optional.empty(), 50);
    assertThat(p1.itens()).hasSize(50);
    assertThat(p1.proximaAntesDe()).isPresent();
    assertThat(p1.itens().getFirst().alvoApelido()).contains("Conta excluída");

    PaginaDeAuditoria p2 = auditoria.pagina(p1.proximaAntesDe(), 50);
    assertThat(p2.itens()).hasSize(50);
    assertThat(p2.proximaAntesDe()).isPresent();

    PaginaDeAuditoria p3 = auditoria.pagina(p2.proximaAntesDe(), 50);
    assertThat(p3.itens()).hasSize(20);
    assertThat(p3.proximaAntesDe()).isEmpty();

    List<Long> seqs = new ArrayList<>();
    p1.itens().forEach(r -> seqs.add(r.seq()));
    p2.itens().forEach(r -> seqs.add(r.seq()));
    p3.itens().forEach(r -> seqs.add(r.seq()));

    assertThat(seqs).hasSize(120).doesNotHaveDuplicates();
    for (int i = 1; i < seqs.size(); i++) {
      assertThat(seqs.get(i)).isLessThan(seqs.get(i - 1));
    }
  }
}
