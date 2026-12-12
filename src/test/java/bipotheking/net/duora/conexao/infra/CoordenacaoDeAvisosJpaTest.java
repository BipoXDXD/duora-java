package bipotheking.net.duora.conexao.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.notificacao.AutorizacaoDeAvisoDeChamada;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.PendenciaDoAviso;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.ResultadoDaTentativa;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.SituacaoDoClaim;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.SituacaoDoDespacho;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.voz.Chamadas;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.voz.VisaoDaChamada;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.infra.HoraDaVozPostgres;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

class CoordenacaoDeAvisosJpaTest extends BancoDeTeste {
  private static final Instant AGORA = Instant.parse("2026-12-05T15:00:00Z");
  @Autowired private ContasDeTeste contas;
  @Autowired private TransactionTemplate transacao;
  @Autowired private CoordenacaoDeAvisos porta;
  @Autowired private RetencaoDeAvisos retencao;
  @Autowired private bipotheking.net.duora.conexao.LembretesDeConversa lembretes;
  @Autowired private RepositorioDeStreams streams;
  @Autowired private bipotheking.net.duora.push.InscricoesDePush inscricoes;
  @Autowired private Chamadas chamadas;
  @Autowired private Conexoes conexoes;
  @Autowired private List<AutorizacaoDeAvisoDeChamada> autorizacoesChamada;
  @Autowired private EntityManager entidades;
  @Autowired private Outbox outbox;
  @Autowired private GuardasDeContas guardas;
  @Autowired private GeradorDeIds ids;
  @MockitoSpyBean private CoordenacaoDeAvisosJpa coordenacao;
  @MockitoSpyBean private bipotheking.net.duora.eventos.PresencaDeEventos presenca;
  @MockitoSpyBean private HoraDaVozPostgres horaVoz;

  @BeforeEach
  void controlarSomenteTempoDaCoordenacao() {
    doReturn(AGORA).when(coordenacao).agoraDoBanco();
    doReturn(AGORA).when(horaVoz).agora();
  }

  @AfterEach
  void restaurarTempo() {
    reset(coordenacao, presenca, horaVoz);
  }

  @Test
  void claimNaoConsomeCadenciaETokenVencidoNaoAutoriza() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    assertThat(contar("aviso_conversa_cadencia")).isZero();
    assertThat(porta.reivindicar(id).situacao()).isEqualTo(SituacaoDoClaim.OCUPADO);
    doReturn(AGORA.plusSeconds(30)).when(coordenacao).agoraDoBanco();
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    var novo = porta.reivindicar(id).reserva().orElseThrow();
    assertThat(novo.token()).isNotEqualTo(claim.token());
    assertThat(porta.autorizarDespacho(id, novo.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.LIBERADO);
  }

  @Test
  void retryAosNoveMinutosNaoFuraCadencia() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    var primeira = porta.autorizarDespacho(id, claim.token());
    assertThat(primeira.situacao()).isEqualTo(SituacaoDoDespacho.LIBERADO);
    assertThat(
            porta.concluirTentativa(
                id,
                claim.token(),
                primeira.tentativaId().orElseThrow(),
                ResultadoDaTentativa.FALHOU))
        .isTrue();

    doReturn(AGORA.plusSeconds(540)).when(coordenacao).agoraDoBanco();
    var retry = porta.reivindicar(id).reserva().orElseThrow();
    var espera = porta.autorizarDespacho(id, retry.token());
    assertThat(espera.situacao()).isEqualTo(SituacaoDoDespacho.AGUARDAR);
    assertThat(espera.tentarApos()).contains(AGORA.plusSeconds(600));
    assertThat(
            porta.concluirTentativa(
                id,
                claim.token(),
                primeira.tentativaId().orElseThrow(),
                ResultadoDaTentativa.ENTREGUE))
        .isFalse();

    doReturn(AGORA.plusSeconds(599)).when(coordenacao).agoraDoBanco();
    var antes = porta.reivindicar(id).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(id, antes.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.AGUARDAR);
    doReturn(AGORA.plusSeconds(600)).when(coordenacao).agoraDoBanco();
    var noLimite = porta.reivindicar(id).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(id, noLimite.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.LIBERADO);
  }

  @Test
  void claimSemEnvioAteNoveMinutosEmpurraBParaDezenove() {
    var c = cenario();
    UUID a = mensagem(c, AGORA);
    UUID b = mensagem(c, AGORA.plusSeconds(1));
    porta.reivindicar(a);
    doReturn(AGORA.plusSeconds(540)).when(coordenacao).agoraDoBanco();
    var retomada = porta.reivindicar(a).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(a, retomada.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.LIBERADO);
    doReturn(AGORA.plusSeconds(600)).when(coordenacao).agoraDoBanco();
    var outro = porta.reivindicar(b).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(b, outro.token()).tentarApos())
        .contains(AGORA.plusSeconds(1140));
  }

  @Test
  void permissaoVenceAosCincoSegundosENaoRenovaJanela() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    var despacho = porta.autorizarDespacho(id, claim.token());
    UUID tentativa = despacho.tentativaId().orElseThrow();
    assertThat(despacho.validaAte()).contains(AGORA.plusSeconds(5));
    doReturn(AGORA.plusMillis(4999)).when(coordenacao).agoraDoBanco();
    assertThat(porta.permissaoVigente(id, claim.token(), tentativa)).isTrue();
    doReturn(AGORA.plusSeconds(5)).when(coordenacao).agoraDoBanco();
    assertThat(porta.permissaoVigente(id, claim.token(), tentativa)).isFalse();
    assertThat(contar("aviso_conversa_cadencia")).isOne();
  }

  @Test
  void leituraDepoisDoClaimDescartaSemConsumirCadencia() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    jdbc.sql(
            """
            insert into leitura_conexao(conexao_id,conta_id,ultima_lida_seq,atualizada_em)
            select conexao_id,:destino,seq,clock_timestamp() from mensagem_conexao
            """)
        .param("destino", c.destino().valor())
        .update();
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(contar("aviso_conversa_cadencia")).isZero();
    assertThat(
            jdbc.sql("select count(*) from outbox where carga is not null")
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void silencioETtlSaoExclusivosNosLimites() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    doReturn(AGORA.plusSeconds(3600)).when(coordenacao).agoraDoBanco();
    assertThat(porta.reivindicar(id).situacao()).isEqualTo(SituacaoDoClaim.TERMINAL);
    UUID noturno = mensagem(c, Instant.parse("2026-12-06T00:59:59Z"));
    doReturn(Instant.parse("2026-12-06T01:00:00Z")).when(coordenacao).agoraDoBanco();
    var claim = porta.reivindicar(noturno).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(noturno, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
  }

  @Test
  void excluirIntencaoInvalidaCasSemRessuscitar() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    var tentativa = porta.autorizarDespacho(id, claim.token()).tentativaId().orElseThrow();
    transacao.executeWithoutResult(s -> porta.excluirDaConta(c.destino().valor()));
    assertThat(porta.reivindicar(id).situacao()).isEqualTo(SituacaoDoClaim.TERMINAL);
    assertThat(porta.concluirTentativa(id, claim.token(), tentativa, ResultadoDaTentativa.ENTREGUE))
        .isFalse();
    assertThat(contar("aviso_conversa_intencao")).isZero();
    assertThat(contar("aviso_conversa_cadencia")).isZero();
  }

  @Test
  void relogioProdutivoVemDoPostgresMesmoComJvmDivergente() {
    reset(coordenacao);
    var antes =
        jdbc.sql("select clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
    var pg = porta.agora();
    var depois =
        jdbc.sql("select clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
    assertThat(pg).isBetween(antes, depois);
    assertThat(pg).isNotEqualTo(relogio.instant());
  }

  @Test
  void tresConversasGeramUmaIntencaoDiariaESemRepetirPendencia() {
    var destino = contas.criarAtiva().id();
    var a = cenario(destino);
    var b = cenario(destino);
    var c = cenario(destino);
    envelhecerConexoes();
    var pendencias = List.of(primeira(a), primeira(b), primeira(c));
    assertThat(
            porta.reservarLembrete(destino.valor(), pendencias, LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    assertThat(
            porta.reservarLembrete(destino.valor(), pendencias, LocalDate.of(2026, 12, 5), AGORA))
        .isFalse();
    assertThat(contar("lembrete_conversa_dia")).isOne();
    assertThat(contar("lembrete_conversa_cobertura")).isEqualTo(3);
    assertThat(
            jdbc.sql("select count(*) from outbox where tipo = 'lembrete-de-conversa'")
                .query(Long.class)
                .single())
        .isOne();
    doReturn(AGORA.plusSeconds(86400)).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.reservarLembrete(
                destino.valor(), pendencias, LocalDate.of(2026, 12, 6), AGORA.plusSeconds(86400)))
        .isFalse();
    assertThat(contar("lembrete_conversa_dia")).isOne();
  }

  @Test
  void perderQuotaNaoConsomePendencias() {
    var a = cenario();
    var b = cenario(a.destino());
    envelhecerConexoes();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(), List.of(primeira(a)), LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(), List.of(primeira(b)), LocalDate.of(2026, 12, 5), AGORA))
        .isFalse();
    assertThat(contar("lembrete_conversa_cobertura")).isOne();
    assertThat(contar("aviso_conversa_intencao")).isOne();
    doReturn(AGORA.plusSeconds(86400)).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(),
                List.of(primeira(b)),
                LocalDate.of(2026, 12, 6),
                AGORA.plusSeconds(86400)))
        .isTrue();
    assertThat(contar("lembrete_conversa_cobertura")).isEqualTo(2);
  }

  @Test
  void seguimentosNaoCriamNovaPendenciaEUsamAUltimaMensagem() {
    var c = cenario();
    UUID primeira = inserirTexto(c, c.autor(), AGORA.minusSeconds(49 * 3600));
    inserirTexto(c, c.autor(), AGORA.minusSeconds(48 * 3600));
    String esperada = "R:" + c.conexao() + ":" + primeira;
    var candidato =
        porta.candidatosDeLembrete(Optional.empty(), 100).stream()
            .filter(p -> p.destino().equals(c.destino().valor()))
            .findFirst()
            .orElseThrow();
    assertThat(candidato.pendencias()).containsExactly(new PendenciaDoAviso(c.conexao(), esperada));
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(), candidato.pendencias(), LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    inserirTexto(c, c.autor(), AGORA.minusSeconds(1));
    UUID id =
        jdbc.sql("select id from aviso_conversa_intencao where tipo = 'LEMBRETE'")
            .query(UUID.class)
            .single();
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(contar("lembrete_conversa_cobertura")).isZero();
  }

  @Test
  void lembreteOcultoDepoisDoClaimNaoEnvia() {
    var c = cenario();
    envelhecerConexoes();
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(), List.of(primeira(c)), LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    UUID id =
        jdbc.sql("select id from aviso_conversa_intencao where tipo = 'LEMBRETE'")
            .query(UUID.class)
            .single();
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    jdbc.sql("update preferencia_conversa set oculta_em = clock_timestamp(),versao = versao+1")
        .update();
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(contar("lembrete_conversa_cobertura")).isZero();
  }

  @Test
  void duasConexoesPostgresDisputamUmaQuotaDiaria() throws Exception {
    var a = cenario();
    var b = cenario(a.destino());
    envelhecerConexoes();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var primeira =
          executor.submit(() ->
              porta.reservarLembrete(
                  a.destino().valor(), List.of(primeira(a)), LocalDate.of(2026, 12, 5), AGORA));
      var segunda =
          executor.submit(() ->
              porta.reservarLembrete(
                  a.destino().valor(), List.of(primeira(b)), LocalDate.of(2026, 12, 5), AGORA));
      assertThat(List.of(primeira.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    }
    assertThat(contar("lembrete_conversa_cobertura")).isOne();
    assertThat(contar("aviso_conversa_intencao")).isOne();
  }

  @Test
  void sseAbertoDepoisDoClaimImpedeDespachoEmOutroAdaptador() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 hour'").update();
    UUID sessao =
        jdbc.sql("select id from sessao where conta_id = :conta")
            .param("conta", c.destino().valor())
            .query(UUID.class)
            .single();
    streams.abrir(
        UUID.randomUUID(),
        UUID.randomUUID(),
        c.destino(),
        sessao,
        Duration.ofSeconds(30),
        Duration.ofHours(1));
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(contar("aviso_conversa_cadencia")).isZero();
  }

  @Test
  void coletarOrfasEVencidasTerminalizaFilaAntesDaRetencao() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    jdbc.sql("update outbox set carga = null,enviada_em = clock_timestamp()").update();
    assertThat(retencao.expirar(AGORA.minusSeconds(30 * 86400))).isZero();
    assertThat(
            jdbc.sql("select estado from aviso_conversa_intencao where id = :id")
                .param("id", id)
                .query(String.class)
                .single())
        .isEqualTo("DESCARTADO");
    doReturn(AGORA.plusSeconds(31 * 86400)).when(coordenacao).agoraDoBanco();
    assertThat(retencao.tamanho()).isOne();
    assertThat(retencao.expirar(AGORA.plusSeconds(86400))).isOne();
    assertThat(porta.reivindicar(id).situacao()).isEqualTo(SituacaoDoClaim.TERMINAL);
  }

  @Test
  void transporteFalsoRecebeSomenteTipoEConexaoForaDeTransacao() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var chamadas = new java.util.concurrent.atomic.AtomicInteger();
    bipotheking.net.duora.push.EnvioDePush falso =
        new bipotheking.net.duora.push.EnvioDePush() {
          @Override
          public bipotheking.net.duora.push.ResultadoDoEnvio enviar(
              bipotheking.net.duora.push.InscricaoDePush inscricao,
              bipotheking.net.duora.push.TipoDePush tipo) {
            throw new AssertionError("O handler deve preservar também a referência da conversa");
          }

          @Override
          public bipotheking.net.duora.push.ResultadoDoEnvio enviar(
              bipotheking.net.duora.push.InscricaoDePush inscricao,
              bipotheking.net.duora.push.ConteudoDePush conteudo) {
            assertThat(
                    org.springframework.transaction.support.TransactionSynchronizationManager
                        .isActualTransactionActive())
                .isFalse();
            assertThat(conteudo.tipo()).isEqualTo(bipotheking.net.duora.push.TipoDePush.MENSAGEM);
            assertThat(conteudo.conexaoId()).contains(c.conexao());
            assertThat(conteudo.idioma()).isEqualTo(bipotheking.net.duora.nucleo.Idioma.EN);
            assertThat(inscricao.conta()).isEqualTo(c.destino());
            chamadas.incrementAndGet();
            return bipotheking.net.duora.push.ResultadoDoEnvio.ENTREGUE;
          }
        };
    new bipotheking.net.duora.push.infra.ManipuladorDeAvisoDeConversa(
            porta, inscricoes, falso, _ -> bipotheking.net.duora.nucleo.Idioma.EN)
        .processar(
            new bipotheking.net.duora.notificacao.AvisoDeConversa.Carga(id), UUID.randomUUID());
    assertThat(chamadas.get()).isOne();
    assertThat(
            jdbc.sql("select estado from aviso_conversa_intencao where id = :id")
                .param("id", id)
                .query(String.class)
                .single())
        .isEqualTo("ENVIADO");
  }

  @Test
  void falhaRealNaoReembolsaJanelaERetryAdiaSemChamarProvedor() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var chamadas = new java.util.concurrent.atomic.AtomicInteger();
    var handler =
        new bipotheking.net.duora.push.infra.ManipuladorDeAvisoDeConversa(
            porta,
            inscricoes,
            (inscricao, tipo) -> {
              chamadas.incrementAndGet();
              return bipotheking.net.duora.push.ResultadoDoEnvio.FALHOU;
            },
            _ -> bipotheking.net.duora.nucleo.Idioma.PT);
    assertThatThrownBy(() ->
            handler.processar(
                new bipotheking.net.duora.notificacao.AvisoDeConversa.Carga(id), UUID.randomUUID()))
        .isInstanceOf(IllegalStateException.class);
    doReturn(AGORA.plusSeconds(540)).when(coordenacao).agoraDoBanco();
    assertThatThrownBy(() ->
            handler.processar(
                new bipotheking.net.duora.notificacao.AvisoDeConversa.Carga(id), UUID.randomUUID()))
        .isInstanceOf(bipotheking.net.duora.notificacao.AdiarMensagemDaOutbox.class);
    assertThat(chamadas.get()).isOne();
    assertThat(
            jdbc.sql("select proxima_permitida_em from aviso_conversa_cadencia")
                .query(OffsetDateTime.class)
                .single()
                .toInstant())
        .isEqualTo(AGORA.plusSeconds(600));
  }

  @ParameterizedTest
  @ValueSource(strings = {"revogar", "avisos", "pausa", "inscricao"})
  void mudancaDepoisDoClaimImpedeDespacho(String mudanca) {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    switch (mudanca) {
      case "revogar" ->
          jdbc.sql("update conexao set desfeita_em = clock_timestamp(),versao = versao+1").update();
      case "avisos" ->
          jdbc.sql(
                  "insert into preferencia_conversa(conexao_id,conta_id,avisos) values(:c,:d,false)")
              .param("c", c.conexao())
              .param("d", c.destino().valor())
              .update();
      case "pausa" ->
          jdbc.sql(
                  """
                  insert into perfil(conta_id,apelido,quer_amizade,quer_namoro,versao,criado_em,atualizado_em,pausada_em)
                  values(:d,'Pessoa',true,false,1,clock_timestamp(),clock_timestamp(),clock_timestamp())
                  """)
              .param("d", c.destino().valor())
              .update();
      case "inscricao" -> jdbc.sql("delete from push_inscricao").update();
      default -> throw new AssertionError(mudanca);
    }
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(contar("aviso_conversa_cadencia")).isZero();
  }

  @Test
  void lerDepoisDaAutorizacaoRevogaPermissaoSemReembolsarCadencia() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    var tentativa = porta.autorizarDespacho(id, claim.token()).tentativaId().orElseThrow();
    jdbc.sql(
            """
            insert into leitura_conexao(conexao_id,conta_id,ultima_lida_seq,atualizada_em)
            select conexao_id,:destino,seq,clock_timestamp() from mensagem_conexao
            """)
        .param("destino", c.destino().valor())
        .update();
    assertThat(porta.permissaoVigente(id, claim.token(), tentativa)).isFalse();
    assertThat(contar("aviso_conversa_cadencia")).isOne();
    assertThat(porta.concluirTentativa(id, claim.token(), tentativa, ResultadoDaTentativa.ENTREGUE))
        .isFalse();
  }

  @Test
  void duasTransacoesNoDecimoMinutoAutorizamApenasUmaTentativa() throws Exception {
    var c = cenario();
    UUID a = mensagem(c, AGORA);
    UUID b = mensagem(c, AGORA);
    var inicial = porta.reivindicar(a).reserva().orElseThrow();
    var tentativa = porta.autorizarDespacho(a, inicial.token()).tentativaId().orElseThrow();
    porta.concluirTentativa(a, inicial.token(), tentativa, ResultadoDaTentativa.INCERTO);
    doReturn(AGORA.plusSeconds(600)).when(coordenacao).agoraDoBanco();
    var claimA = porta.reivindicar(a).reserva().orElseThrow();
    var claimB = porta.reivindicar(b).reserva().orElseThrow();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var primeira = executor.submit(() -> porta.autorizarDespacho(a, claimA.token()).situacao());
      var segunda = executor.submit(() -> porta.autorizarDespacho(b, claimB.token()).situacao());
      assertThat(List.of(primeira.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(SituacaoDoDespacho.LIBERADO, SituacaoDoDespacho.AGUARDAR);
    }
  }

  @Test
  void fronteirasDoSilencioSaoDeterministicasNoFusoDaPessoa() {
    assertThat(CoordenacaoDeAvisosJpa.silencio(Instant.parse("2026-12-05T10:59:59Z"))).isTrue();
    assertThat(CoordenacaoDeAvisosJpa.silencio(Instant.parse("2026-12-05T11:00:00Z"))).isFalse();
    assertThat(CoordenacaoDeAvisosJpa.silencio(Instant.parse("2026-12-06T00:59:59Z"))).isFalse();
    assertThat(CoordenacaoDeAvisosJpa.silencio(Instant.parse("2026-12-06T01:00:00Z"))).isTrue();
  }

  @Test
  void jobUsaFachadaRealEReservaConjuntoUmaVezPorPessoa() {
    var a = cenario();
    cenario(a.destino());
    envelhecerConexoes();
    var job = new bipotheking.net.duora.conexao.ManipuladorDeLembrete(lembretes);
    job.preparar();
    job.preparar();
    assertThat(
            jdbc.sql("select count(*) from aviso_conversa_intencao where tipo = 'LEMBRETE'")
                .query(Long.class)
                .single())
        .isOne();
    assertThat(contar("lembrete_conversa_cobertura")).isEqualTo(2);
    assertThat(contar("lembrete_conversa_dia")).isOne();
  }

  @Test
  void workerQuePerdeLeaseNaoFinalizaOutboxDoNovoClaim() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var tokenNovo = new java.util.concurrent.atomic.AtomicReference<UUID>();
    var handler =
        new bipotheking.net.duora.push.infra.ManipuladorDeAvisoDeConversa(
            porta,
            inscricoes,
            (inscricao, tipo) -> {
              doReturn(AGORA.plusSeconds(31)).when(coordenacao).agoraDoBanco();
              tokenNovo.set(porta.reivindicar(id).reserva().orElseThrow().token());
              return bipotheking.net.duora.push.ResultadoDoEnvio.ENTREGUE;
            },
            _ -> bipotheking.net.duora.nucleo.Idioma.PT);
    assertThatThrownBy(() ->
            handler.processar(
                new bipotheking.net.duora.notificacao.AvisoDeConversa.Carga(id), UUID.randomUUID()))
        .isInstanceOf(bipotheking.net.duora.notificacao.AdiarMensagemDaOutbox.class);
    assertThat(
            jdbc.sql("select claim_token from aviso_conversa_intencao where id = :id")
                .param("id", id)
                .query(UUID.class)
                .single())
        .isEqualTo(tokenNovo.get());
    assertThat(
            jdbc.sql("select count(*) from outbox where carga is not null")
                .query(Long.class)
                .single())
        .isOne();
  }

  @Test
  void ocultarDepoisDaAutorizacaoRetiraAssociacaoSemReabrirPendenciaAmanha() {
    var c = cenario();
    envelhecerConexoes();
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(), List.of(primeira(c)), LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    UUID id =
        jdbc.sql("select id from aviso_conversa_intencao where tipo = 'LEMBRETE'")
            .query(UUID.class)
            .single();
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    var tentativa = porta.autorizarDespacho(id, claim.token()).tentativaId().orElseThrow();
    jdbc.sql("update preferencia_conversa set oculta_em = clock_timestamp(),versao = versao+1")
        .update();
    assertThat(porta.permissaoVigente(id, claim.token(), tentativa)).isFalse();
    assertThat(
            jdbc.sql("select count(*) from lembrete_conversa_cobertura where intencao_id = :id")
                .param("id", id)
                .query(Long.class)
                .single())
        .isZero();
    jdbc.sql("update preferencia_conversa set oculta_em = null,versao = versao+1").update();
    doReturn(AGORA.plusSeconds(86400)).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(),
                List.of(primeira(c)),
                LocalDate.of(2026, 12, 6),
                AGORA.plusSeconds(86400)))
        .isFalse();
  }

  @Test
  void sseDepoisDoClaimRetiraCoberturaNaoAutorizadaESoPermiteOutraIntencaoNoProximoDia() {
    var c = cenario();
    envelhecerConexoes();
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(), List.of(primeira(c)), LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    UUID id =
        jdbc.sql("select id from aviso_conversa_intencao where tipo = 'LEMBRETE'")
            .query(UUID.class)
            .single();
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 hour'").update();
    UUID sessao =
        jdbc.sql("select id from sessao where conta_id = :conta")
            .param("conta", c.destino().valor())
            .query(UUID.class)
            .single();
    streams.abrir(
        UUID.randomUUID(),
        UUID.randomUUID(),
        c.destino(),
        sessao,
        Duration.ofSeconds(30),
        Duration.ofHours(1));
    assertThat(porta.autorizarDespacho(id, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(
            jdbc.sql("select count(*) from lembrete_conversa_cobertura where intencao_id = :id")
                .param("id", id)
                .query(Long.class)
                .single())
        .isZero();
    streams.fecharInstancia(
        jdbc.sql("select instancia_id from stream_sse").query(UUID.class).single());
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(), List.of(primeira(c)), LocalDate.of(2026, 12, 5), AGORA))
        .isFalse();
    doReturn(AGORA.plusSeconds(86400)).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(),
                List.of(primeira(c)),
                LocalDate.of(2026, 12, 6),
                AGORA.plusSeconds(86400)))
        .isTrue();
  }

  @Test
  void explicaSelecaoECoberturaComDadosSinteticosSemTexto() throws Exception {
    var c = cenario();
    jdbc.sql(
            """
            insert into mensagem_conexao(id,conexao_id,autor,tipo,texto,criada_em)
            select md5(:conexao || ':' || n)::uuid,cast(:conexao as uuid),:autor,'TEXTO','sintetico',:criada
            from generate_series(1,1000) n
            """)
        .param("conexao", c.conexao().toString())
        .param("autor", c.autor().valor())
        .param("criada", OffsetDateTime.ofInstant(AGORA.minusSeconds(48 * 3600), ZoneOffset.UTC))
        .update();
    jdbc.sql("analyze mensagem_conexao").update();
    String sql =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            CoordenacaoDeAvisosJpa.class, "sqlDasPendencias");
    assertThat(sql).isNotNull();
    var selecao =
        jdbc.sql("explain (analyze,buffers) " + sql)
            .param("conexoes", List.of(c.conexao()))
            .param("destino", c.destino().valor())
            .param("agora", OffsetDateTime.ofInstant(AGORA, ZoneOffset.UTC))
            .query(String.class)
            .list();
    var pendencias =
        porta.candidatosDeLembrete(Optional.empty(), 100).stream()
            .filter(p -> p.destino().equals(c.destino().valor()))
            .findFirst()
            .orElseThrow()
            .pendencias();
    assertThat(
            porta.reservarLembrete(
                c.destino().valor(), pendencias, LocalDate.of(2026, 12, 5), AGORA))
        .isTrue();
    UUID id =
        jdbc.sql("select id from aviso_conversa_intencao where tipo = 'LEMBRETE'")
            .query(UUID.class)
            .single();
    var cobertura =
        jdbc.sql(
                """
                explain (analyze,buffers) select conexao_id,pendencia_id from lembrete_conversa_cobertura
                where intencao_id = :id order by conexao_id
                """)
            .param("id", id)
            .query(String.class)
            .list();
    java.nio.file.Files.createDirectories(java.nio.file.Path.of("target"));
    java.nio.file.Files.writeString(
        java.nio.file.Path.of("target/avisos-explain.txt"),
        "Seleção de pendência, 1000 mensagens sintéticas\n"
            + String.join("\n", selecao)
            + "\n\nCobertura do agregado\n"
            + String.join("\n", cobertura)
            + "\n");
    assertThat(selecao).anySatisfy(l -> assertThat(l).contains("mensagem_conexao"));
    assertThat(cobertura).anySatisfy(l -> assertThat(l).contains("lembrete_conversa"));
  }

  @Test
  void permissaoNaoSobreviveAoTempoGastoNaUltimaRevalidacao() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var claim = porta.reivindicar(id).reserva().orElseThrow();
    UUID tentativa = porta.autorizarDespacho(id, claim.token()).tentativaId().orElseThrow();
    var tempo = new java.util.concurrent.atomic.AtomicReference<>(AGORA);
    doAnswer(chamada -> tempo.get()).when(coordenacao).agoraDoBanco();
    doAnswer(
            chamada -> {
              var resultado = chamada.callRealMethod();
              tempo.set(AGORA.plusSeconds(5));
              return resultado;
            })
        .when(presenca)
        .conectadas(List.of(c.destino()));
    assertThat(porta.permissaoVigente(id, claim.token(), tentativa)).isFalse();
  }

  @Test
  void validadeNuncaUltrapassaLeaseNemLimiteOriginal() {
    var c = cenario();
    UUID quaseVencida = mensagem(c, AGORA.minusSeconds(3599));
    var curta = porta.reivindicar(quaseVencida).reserva().orElseThrow();
    assertThat(porta.autorizarDespacho(quaseVencida, curta.token()).validaAte())
        .contains(AGORA.plusSeconds(1));
    var outro = cenario();
    UUID nova = mensagem(outro, AGORA);
    var claim = porta.reivindicar(nova).reserva().orElseThrow();
    doReturn(AGORA.plusSeconds(29)).when(coordenacao).agoraDoBanco();
    assertThat(porta.autorizarDespacho(nova, claim.token()).validaAte())
        .contains(AGORA.plusSeconds(30));
  }

  @Test
  void quotaSegueDiaCivilDeSaoPauloMesmoDepoisDaViradaUtc() {
    var a = cenario();
    var b = cenario(a.destino());
    envelhecerConexoes();
    Instant noite = Instant.parse("2026-12-06T00:30:00Z");
    doReturn(noite).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(), List.of(primeira(a)), LocalDate.of(2026, 12, 6), noite))
        .isFalse();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(), List.of(primeira(a)), LocalDate.of(2026, 12, 5), noite))
        .isTrue();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(), List.of(primeira(b)), LocalDate.of(2026, 12, 5), noite))
        .isFalse();
    Instant manha = Instant.parse("2026-12-06T11:00:00Z");
    doReturn(manha).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.reservarLembrete(
                a.destino().valor(), List.of(primeira(b)), LocalDate.of(2026, 12, 6), manha))
        .isTrue();
    assertThat(
            jdbc.sql("select dia from lembrete_conversa_dia order by dia")
                .query(LocalDate.class)
                .list())
        .containsExactly(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6));
  }

  @Test
  void transporteSemConfirmacaoPermaneceIncerto() {
    var c = cenario();
    UUID id = mensagem(c, AGORA);
    var handler =
        new bipotheking.net.duora.push.infra.ManipuladorDeAvisoDeConversa(
            porta,
            inscricoes,
            (inscricao, tipo) -> bipotheking.net.duora.push.ResultadoDoEnvio.FALHOU,
            _ -> bipotheking.net.duora.nucleo.Idioma.PT);
    assertThatThrownBy(() ->
            handler.processar(
                new bipotheking.net.duora.notificacao.AvisoDeConversa.Carga(id), UUID.randomUUID()))
        .isInstanceOf(IllegalStateException.class);
    assertThat(
            jdbc.sql("select tentativa_resultado from aviso_conversa_intencao where id = :id")
                .param("id", id)
                .query(String.class)
                .single())
        .isEqualTo("INCERTO");
    assertThat(contar("aviso_conversa_cadencia")).isOne();
  }

  private void envelhecerConexoes() {
    jdbc.sql("update conexao set criada_em = :criada")
        .param("criada", OffsetDateTime.ofInstant(AGORA.minusSeconds(86400), ZoneOffset.UTC))
        .update();
  }

  private PendenciaDoAviso primeira(Cenario c) {
    return new PendenciaDoAviso(c.conexao(), "P:" + c.conexao());
  }

  private UUID inserirTexto(Cenario c, ContaId autor, Instant criada) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into mensagem_conexao(id,conexao_id,autor,tipo,texto,criada_em)
            values(:id,:conexao,:autor,'TEXTO','sintetico',:criada)
            """)
        .param("id", id)
        .param("conexao", c.conexao())
        .param("autor", autor.valor())
        .param("criada", OffsetDateTime.ofInstant(criada, ZoneOffset.UTC))
        .update();
    return id;
  }

  private Cenario cenario() {
    return cenario(contas.criarAtiva().id());
  }

  private Cenario cenario(ContaId destino) {
    ContaId autor = contas.criarAtiva().id();
    var par = ParDeContas.de(autor, destino);
    UUID conexao = UUID.randomUUID();
    jdbc.sql("insert into conexao(id,conta_menor,conta_maior,criada_em) values(:id,:a,:b,:agora)")
        .param("id", conexao)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(AGORA.minusSeconds(7 * 86400), ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into push_inscricao(id,conta_id,endpoint,p256dh,auth,criada_em,atualizada_em)
            values(:id,:destino,:endpoint,'chave-de-teste','auth-de-teste',clock_timestamp(),clock_timestamp())
            on conflict(endpoint) do nothing
            """)
        .param("id", UUID.randomUUID())
        .param("destino", destino.valor())
        .param("endpoint", "https://push.test.invalid/" + destino.valor())
        .update();
    return new Cenario(conexao, autor, destino);
  }

  private UUID mensagem(Cenario c, Instant criada) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into mensagem_conexao(id,conexao_id,autor,tipo,texto,criada_em)
            values(:id,:conexao,:autor,'TEXTO','sintetico',:criada)
            """)
        .param("id", id)
        .param("conexao", c.conexao())
        .param("autor", c.autor().valor())
        .param("criada", OffsetDateTime.ofInstant(criada, ZoneOffset.UTC))
        .update();
    return transacao.execute(
        s -> porta.registrarIntencaoDeMensagem(c.destino().valor(), c.conexao(), id, criada));
  }

  @Test
  void exatamenteUmProviderDeAutorizacaoDeChamadaEZeroNegaMaisDeUmFalha() {
    assertThat(autorizacoesChamada).hasSize(1);
    assertThatThrownBy(() ->
            new CoordenacaoDeAvisosJpa(
                entidades,
                outbox,
                guardas,
                presenca,
                ids,
                List.of(autorizacoesChamada.getFirst(), autorizacoesChamada.getFirst())))
        .isInstanceOf(IllegalStateException.class);

    relogio.ajustar(AGORA);
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectarComPush(ana, bia);
    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            UUID.randomUUID());
    UUID intencaoId = intencaoDaChamada(visao.chamadaId());

    CoordenacaoDeAvisosJpa semProvider =
        new CoordenacaoDeAvisosJpa(entidades, outbox, guardas, presenca, ids, List.of());
    var claim = porta.reivindicar(intencaoId).reserva().orElseThrow();
    assertThat(
            transacao
                .execute(_ -> semProvider.autorizarDespacho(intencaoId, claim.token()))
                .situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
  }

  @Test
  void chamadaATerminalEBNaMesmaConexaoNuncaReautorizaA() {
    relogio.ajustar(AGORA);
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectarComPush(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    VisaoDaChamada chamadaA =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            clienteAna);
    UUID intencaoA = intencaoDaChamada(chamadaA.chamadaId());

    var claimA = porta.reivindicar(intencaoA).reserva().orElseThrow();
    // Token vencido não autoriza.
    doReturn(AGORA.plusSeconds(30)).when(coordenacao).agoraDoBanco();
    assertThat(porta.autorizarDespacho(intencaoA, claimA.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);

    // Reinício após claim revalida A enquanto ainda TOCANDO, mas após encerramento de A e abertura
    // de B, A fica terminal.
    relogio.ajustar(AGORA.plusSeconds(15));
    doReturn(AGORA.plusSeconds(15)).when(horaVoz).agora();
    chamadas.atualizar(chamadaA.chamadaId(), sessaoDe(ana), clienteAna, 0, AcaoDaChamada.BATIMENTO);
    relogio.ajustar(AGORA.plusSeconds(31));
    doReturn(AGORA.plusSeconds(31)).when(coordenacao).agoraDoBanco();
    doReturn(AGORA.plusSeconds(31)).when(horaVoz).agora();
    var novoClaimA = porta.reivindicar(intencaoA).reserva().orElseThrow();
    chamadas.atualizar(chamadaA.chamadaId(), sessaoDe(ana), clienteAna, 0, AcaoDaChamada.ENCERRAR);
    VisaoDaChamada chamadaB =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            clienteAna);
    assertThat(chamadaB.chamadaId()).isNotEqualTo(chamadaA.chamadaId());
    assertThat(porta.autorizarDespacho(intencaoA, novoClaimA.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(estadoDaIntencao(intencaoA)).isEqualTo("DESCARTADO");
  }

  @Test
  void prazoDe45SegundosPermiteAos44999msEDescartaAos45s() {
    relogio.ajustar(AGORA);
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectarComPush(ana, bia);
    UUID clienteAna = UUID.randomUUID();

    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            clienteAna);
    UUID intencaoId = intencaoDaChamada(visao.chamadaId());

    // Mantém lease do iniciador ativo além de 45s com batimento aos 20s.
    relogio.ajustar(AGORA.plusSeconds(20));
    doReturn(AGORA.plusSeconds(20)).when(horaVoz).agora();
    chamadas.atualizar(visao.chamadaId(), sessaoDe(ana), clienteAna, 0, AcaoDaChamada.BATIMENTO);

    Instant limite45s = AGORA.plusSeconds(45);
    Instant aos44999 = limite45s.minusMillis(1);
    relogio.ajustar(aos44999);
    doReturn(aos44999).when(coordenacao).agoraDoBanco();
    var claim = porta.reivindicar(intencaoId).reserva().orElseThrow();
    var despacho = porta.autorizarDespacho(intencaoId, claim.token());
    assertThat(despacho.situacao()).isEqualTo(SituacaoDoDespacho.LIBERADO);
    assertThat(despacho.validaAte()).contains(limite45s);
    assertThat(
            porta.permissaoVigente(intencaoId, claim.token(), despacho.tentativaId().orElseThrow()))
        .isTrue();

    // Exatamente aos 45.000s fica terminal e descarta intenção.
    relogio.ajustar(limite45s);
    doReturn(limite45s).when(coordenacao).agoraDoBanco();
    assertThat(
            porta.permissaoVigente(intencaoId, claim.token(), despacho.tentativaId().orElseThrow()))
        .isFalse();
    assertThat(porta.autorizarDespacho(intencaoId, claim.token()).situacao())
        .isEqualTo(SituacaoDoDespacho.TERMINAL);
    assertThat(porta.reivindicar(intencaoId).situacao()).isEqualTo(SituacaoDoClaim.TERMINAL);
    assertThat(estadoDaIntencao(intencaoId)).isEqualTo("DESCARTADO");
  }

  @Test
  void aceiteRecusaRevogacaoDescartamESilencioPreferenciaSseNaoImpedemToqueInApp() {
    relogio.ajustar(AGORA);
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectarComPush(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    // Silêncio (23:00 BRT), preferência de avisos desligada e SSE conectado NÃO impedem toque
    // in-app.
    jdbc.sql(
            "insert into preferencia_conversa (conexao_id, conta_id, avisos) values (:c, :d, false)")
        .param("c", conexao)
        .param("d", bia.id().valor())
        .update();
    doReturn(Set.of(bia.id())).when(presenca).conectadas(List.of(bia.id()));
    Instant noite = Instant.parse("2026-12-06T02:00:00Z"); // 23:00 BRT
    doReturn(noite).when(coordenacao).agoraDoBanco();
    doReturn(noite).when(horaVoz).agora();
    relogio.ajustar(noite);

    VisaoDaChamada tocando =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            clienteAna);
    assertThat(tocando.estado()).isEqualTo(bipotheking.net.duora.voz.EstadoDaChamada.TOCANDO);
    assertThat(chamadas.atual(sessaoDe(bia), clienteBia)).isPresent();
    UUID intencaoAceita = intencaoDaChamada(tocando.chamadaId());

    // Aceitar descarta intenção na mesma TX.
    chamadas.atualizar(tocando.chamadaId(), sessaoDe(bia), clienteBia, 0, AcaoDaChamada.ACEITAR);
    assertThat(estadoDaIntencao(intencaoAceita)).isEqualTo("DESCARTADO");

    chamadas.atualizar(tocando.chamadaId(), sessaoDe(bia), clienteBia, 1, AcaoDaChamada.ENCERRAR);

    // Recusa também descarta intenção.
    VisaoDaChamada recusada =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            clienteAna);
    UUID intencaoRecusada = intencaoDaChamada(recusada.chamadaId());
    chamadas.atualizar(recusada.chamadaId(), sessaoDe(bia), clienteBia, 0, AcaoDaChamada.RECUSAR);
    assertThat(estadoDaIntencao(intencaoRecusada)).isEqualTo("DESCARTADO");

    // Desfazer conexão (revogação) descarta intenção.
    VisaoDaChamada revogada =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoDe(ana),
            clienteAna);
    UUID intencaoRevogada = intencaoDaChamada(revogada.chamadaId());
    conexoes.desfazer(conexao, ana.id());
    assertThat(estadoDaIntencao(intencaoRevogada)).isEqualTo("DESCARTADO");
  }

  private UUID conectarComPush(ContaDeTeste ana, ContaDeTeste bia) {
    UUID conexao = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(ana.id(), bia.id());
    jdbc.sql("insert into conexao(id,conta_menor,conta_maior,criada_em) values(:id,:a,:b,:agora)")
        .param("id", conexao)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(AGORA.minusSeconds(3600), ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into push_inscricao(id,conta_id,endpoint,p256dh,auth,criada_em,atualizada_em)
            values(:id,:destino,:endpoint,'chave-de-teste','auth-de-teste',clock_timestamp(),clock_timestamp())
            on conflict(endpoint) do nothing
            """)
        .param("id", UUID.randomUUID())
        .param("destino", bia.id().valor())
        .param("endpoint", "https://push.test.invalid/" + bia.id().valor())
        .update();
    return conexao;
  }

  private SessaoAtiva sessaoDe(ContaDeTeste conta) {
    String token = conta.cookie().substring("duora_sessao=".length());
    UUID id =
        jdbc.sql("select id from sessao where token_hash = :hash")
            .param("hash", Resumos.sha256(token))
            .query(UUID.class)
            .single();
    return new SessaoAtiva(id, conta.id(), EstadoConta.ATIVA, false);
  }

  private UUID intencaoDaChamada(UUID chamadaId) {
    return jdbc.sql(
            "select id from aviso_conversa_intencao where chamada_id = :chamada and tipo = 'CHAMADA'")
        .param("chamada", chamadaId)
        .query(UUID.class)
        .single();
  }

  private String estadoDaIntencao(UUID intencaoId) {
    return jdbc.sql("select estado from aviso_conversa_intencao where id = :id")
        .param("id", intencaoId)
        .query(String.class)
        .single();
  }

  private long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }

  private record Cenario(UUID conexao, ContaId autor, ContaId destino) {}
}
