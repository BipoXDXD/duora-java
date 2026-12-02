package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.encontro.RepositorioDeEncontros.Origem;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.web.BancoDeTeste;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

class ExclusaoDosEncontrosTest extends BancoDeTeste {
  @Autowired private Encontros salas;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private ContasDeTeste contas;
  @Autowired private RepositorioDeEncontros encontrosRepo;
  @Autowired private TransactionTemplate transacao;

  @Test
  void exclusaoEncerraTodasAsSalasLegadasDaContaComMotivoHonesto() {
    ContaId ana = contas.criarAtiva().id();
    ContaId bruno = contas.criarAtiva().id();
    ContaId caio = contas.criarAtiva().id();
    ContaId davi = contas.criarAtiva().id();
    // O protocolo novo impede duplicatas no PG. Esta porta de teste conserva a regressão
    // de limpeza de aggregates legados, sem enfraquecer a constraint produtiva de conta única.
    Encontro primeira = pareada("primeira", ana, bruno);
    Encontro segunda = pareada("segunda", ana, caio);
    Encontro alheia = pareada("alheia", bruno, davi);
    FixtureDeSalas.Memoria legado = new FixtureDeSalas.Memoria(relogio);
    String tokenPrimeiro = Segredos.resumo("legado-primeiro");
    String tokenSegundo = Segredos.resumo("legado-segundo");
    primeira.reivindicar(bruno, tokenPrimeiro);
    segunda.reivindicar(caio, tokenSegundo);
    for (Encontro sala : Set.of(primeira, segunda, alheia)) {
      legado.gravar(sala.registro());
    }
    Object anterior = ReflectionTestUtils.getField(salas, "repositorio");
    ReflectionTestUtils.setField(salas, "repositorio", legado);
    try {
      exclusao.excluir(ana, true);

      for (String token : Set.of("legado-primeiro", "legado-segundo")) {
        assertThatThrownBy(() -> salas.consultar(java.util.Optional.of(token)))
            .isInstanceOfSatisfying(
                ErroApi.class,
                erro -> {
                  assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE);
                });
      }
      for (String id : Set.of("primeira", "segunda")) {
        var encerrada = legado.porId(id).orElseThrow();
        assertThat(encerrada.motivo()).isEqualTo("CONTA_EXCLUIDA");
        assertThat(encerrada.conteudo()).isNull();
      }
      assertThat(salas.encontroAtivo("alheia")).isTrue();
    } finally {
      ReflectionTestUtils.setField(salas, "repositorio", anterior);
    }
  }

  @Test
  void exclusaoRedigeApelidoEFotoDeEncontroJaEncerrado() {
    ContaId ana = contas.criarAtiva().id();
    ContaId bruno = contas.criarAtiva().id();
    String encontroId = UUID.randomUUID().toString();
    FotoId fotoAna = new FotoId(UUID.fromString("00000000-0000-4000-8000-000000000099"));
    RetratoGravado retrato =
        new RetratoGravado(
            "ENCERRADO",
            Estado.inicial(),
            Map.of(
                Assento.A,
                new ParticipanteGravado(Assento.A, ana, "Ana Sigilosa", Optional.of(fotoAna)),
                Assento.B,
                new ParticipanteGravado(Assento.B, bruno, "Bruno Visivel", Optional.empty())),
            Optional.empty(),
            Set.of());
    transacao.executeWithoutResult(_ -> {
      encontrosRepo.inserir(encontroId, Origem.PUBLICO, Terraco.ID, Optional.empty(), retrato);
      encontrosRepo.encerrar(encontroId, 0, retrato, relogio.instant(), "SAIU");
    });

    exclusao.excluir(ana, true);

    String estadoJson =
        jdbc.sql("select estado::text from encontro where id = :id")
            .param("id", UUID.fromString(encontroId))
            .query(String.class)
            .single();
    assertThat(estadoJson).doesNotContain("Ana Sigilosa", fotoAna.valor().toString());
    assertThat(estadoJson).contains("Conta excluída", "Bruno Visivel");
    RetratoGravado atualizado = encontrosRepo.porId(encontroId).orElseThrow().retrato();
    assertThat(atualizado.participantes().get(Assento.A).apelido()).isEqualTo("Conta excluída");
    assertThat(atualizado.participantes().get(Assento.A).fotoEleita()).isEmpty();
    assertThat(atualizado.participantes().get(Assento.B).apelido()).isEqualTo("Bruno Visivel");
    assertThat(
            jdbc.sql("select count(*) from participante_encontro where conta_id = :conta")
                .param("conta", ana.valor())
                .query(Integer.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from participante_encontro where conta_id = :conta")
                .param("conta", bruno.valor())
                .query(Integer.class)
                .single())
        .isOne();
  }

  private Encontro pareada(String id, ContaId a, ContaId b) {
    return Encontro.pareada(
        id,
        new Participante(Assento.A, Apelido.de("Pessoa A"), "a", a),
        new Participante(Assento.B, Apelido.de("Pessoa B"), "b", b),
        Terraco.CENARIO,
        relogio,
        LimitesSala.PADRAO);
  }
}
