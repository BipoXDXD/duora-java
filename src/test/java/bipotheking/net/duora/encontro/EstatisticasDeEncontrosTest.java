package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.sala.Fila;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;

@Import(EncontrosDeTeste.class)
class EstatisticasDeEncontrosTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1994, 5, 10);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private AberturaDeEncontro abertura;
  @Autowired private Fila fila;
  @Autowired private EntregaEspia espia;
  @Autowired private EstatisticasDeEncontros estatisticas;
  @Autowired private ParticipacaoEmEncontros participacao;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void contaPublicosPrivadosConcluidosEstreiasERetornosSemExcluidas() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criarReal("Carol", NASCIMENTO);
    ContaDeTeste davi = contas.criarReal("Davi", NASCIMENTO);
    ContaDeTeste testeA = contas.criar("TesteA", NASCIMENTO);
    ContaDeTeste testeB = contas.criar("TesteB", NASCIMENTO);

    LocalDate dia1 = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    IntervaloDeDia intervaloDia1 = IntervaloDeDia.de(dia1);

    // 1. Encontro público no dia 1, encerrado por acordo (conta em publicos, concluidos e estreia)
    String publicoId = pares.parear(ana, bia);
    entrar(ana);
    entrar(bia);
    encerrarPorAcordo(ana, bia, publicoId);

    // 2. Encontro privado no dia 1, marcado com fase REVELADO e encerrado por SAIU
    String convite = abertura.abrirPrivado(carol.id(), "terraco").convite();
    String privadoId = abertura.entrarPrivado(convite, davi.id()).encontroId();
    entrar(carol);
    entrar(davi);
    relogio.avancar(Duration.ofMinutes(2));
    marcarReveladoESair(carol, privadoId);

    // 3. Encontro com conta de teste (deve ser ignorado por excluir)
    String encontroTeste = pares.parear(testeA, testeB);
    entrar(testeA);
    entrar(testeB);
    encerrarPorAcordo(testeA, testeB, encontroTeste);

    // 4. Encontro cancelado sem a entrada do segundo participante (não conta como iniciado)
    ContaDeTeste eva = contas.criarReal("Eva", NASCIMENTO);
    ContaDeTeste feo = contas.criarReal("Feo", NASCIMENTO);
    String canceladoId = pares.parear(eva, feo);
    entrar(eva);
    relogio.avancar(Duration.ofSeconds(65));
    mvc.perform(get("/api/encontro").cookie(cookie(eva))).andExpect(status().isNoContent());
    fila.desistir(eva.id());
    fila.desistir(feo.id());

    // 5. Retorno de Ana + Carol dentro de 14 dias exatos (dia 1 + 14d), e Davi após 14d + 1s
    relogio.ajustar(INICIO.plus(Duration.ofDays(14)));
    String retornoNoLimite = pares.parear(ana, carol);
    entrar(ana);
    entrar(carol);
    encerrarPorAcordo(ana, carol, retornoNoLimite);

    relogio.ajustar(INICIO.plus(Duration.ofDays(14)).plusSeconds(1));
    String retornoFora = pares.parear(bia, davi);
    entrar(bia);
    entrar(davi);
    encerrarPorAcordo(bia, davi, retornoFora);

    Set<ContaId> excluir = Set.of(testeA.id(), testeB.id());
    ContagemDeEncontros contagemDia1 = estatisticas.contar(intervaloDia1, excluir);
    assertThat(contagemDia1.publicos()).isEqualTo(1);
    assertThat(contagemDia1.privados()).isEqualTo(1);
    assertThat(contagemDia1.concluidos()).isEqualTo(2);
    assertThat(contagemDia1.estreantes()).isEqualTo(4);
    assertThat(contagemDia1.retornaram14d()).isEqualTo(2);

    // No dia 14, Ana e Carol já estrearam no dia 1 -> estreantes == 0
    ContagemDeEncontros contagemDia14 =
        estatisticas.contar(IntervaloDeDia.de(dia1.plusDays(14)), excluir);
    assertThat(contagemDia14.publicos()).isEqualTo(2);
    assertThat(contagemDia14.estreantes()).isZero();
    assertThat(contagemDia14.retornaram14d()).isZero();

    // Sem excluir ninguém, o encontro de teste entra na contagem
    ContagemDeEncontros semExclusao = estatisticas.contar(intervaloDia1, Set.of());
    assertThat(semExclusao.publicos()).isEqualTo(2);

    // ParticipacaoEmEncontrosJdbc
    assertThat(participacao.encerradoEmSeParticipou(publicoId, ana.id())).isPresent();
    assertThat(participacao.encerradoEmSeParticipou(publicoId, carol.id())).isEmpty();
    assertThat(participacao.encerradoEmSeParticipou(canceladoId, feo.id())).isEmpty();
    assertThat(participacao.encerradoEmSeParticipou("nao-uuid", ana.id())).isEmpty();
  }

  @Test
  void excluiContasNosLimitesDeDia() {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    LocalDate dia = LocalDate.of(2026, 11, 22);
    IntervaloDeDia intervalo = IntervaloDeDia.de(dia);

    UUID encontroNoInicio = UUID.randomUUID();
    inserirEncontroDireto(
        encontroNoInicio,
        ana.id(),
        bia.id(),
        "PUBLICO",
        intervalo.inicio(),
        intervalo.inicio(),
        "ACORDO");
    UUID encontroNoFim = UUID.randomUUID();
    inserirEncontroDireto(
        encontroNoFim,
        ana.id(),
        bia.id(),
        "PRIVADO",
        intervalo.fim(),
        intervalo.fim(),
        "TEMPO_ESGOTADO");

    ContagemDeEncontros contagem = estatisticas.contar(intervalo, Set.of());
    assertThat(contagem.publicos()).isEqualTo(1);
    assertThat(contagem.privados()).isZero();
    assertThat(contagem.concluidos()).isEqualTo(1);
    assertThat(contagem.estreantes()).isEqualTo(2);
  }

  private void entrar(ContaDeTeste conta) throws Exception {
    mvc.perform(get("/api/encontro").cookie(cookie(conta))).andExpect(status().isOk());
  }

  private void encerrarPorAcordo(ContaDeTeste a, ContaDeTeste b, String encontroId)
      throws Exception {
    mvc.perform(
            post("/api/encontro/encerrar")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "pedir-" + encontroId)
                .cookie(cookie(a)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(b))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());
  }

  private void marcarReveladoESair(ContaDeTeste quemSai, String encontroId) throws Exception {
    mvc.perform(
            post("/api/encontro/sair").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(quemSai)))
        .andExpect(status().isNoContent());
    jdbc.sql(
            """
            update encontro
            set estado = jsonb_set(estado, '{jogo,fase}', '"REVELADO"'::jsonb)
            where id = :id
            """)
        .param("id", UUID.fromString(encontroId))
        .update();
  }

  private void inserirEncontroDireto(
      UUID id,
      ContaId a,
      ContaId b,
      String origem,
      Instant iniciadoEm,
      Instant encerradoEm,
      String motivo) {
    OffsetDateTime ini = OffsetDateTime.ofInstant(iniciadoEm, ZoneOffset.UTC);
    OffsetDateTime enc = OffsetDateTime.ofInstant(encerradoEm, ZoneOffset.UTC);
    String estado =
        """
        {"formato":1,"faseDoEncontro":"ENCERRADO","jogo":{"fase":"MONTANDO","versao":0,"composicao":{},"prontos":[]},"participantes":[{"assento":"A","conta":"%s","apelido":"Ana","fotoEleita":null},{"assento":"B","conta":"%s","apelido":"Bia","fotoEleita":null}],"consentimentoDeImagens":[]}
        """
            .formatted(a.valor(), b.valor());
    jdbc.sql(
            """
            insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)
            values (:id, :origem, 'terraco', 1, cast(:estado as jsonb), :ini, :enc, :motivo)
            """)
        .param("id", id)
        .param("origem", origem)
        .param("estado", estado)
        .param("ini", ini)
        .param("enc", enc)
        .param("motivo", motivo)
        .update();
    jdbc.sql(
            """
            insert into participante_encontro (encontro_id, conta_id, assento, ativo, chegou_em)
            values (:id, :a, 'A', false, :ini), (:id, :b, 'B', false, :ini)
            """)
        .param("id", id)
        .param("a", a.valor())
        .param("b", b.valor())
        .param("ini", ini)
        .update();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
