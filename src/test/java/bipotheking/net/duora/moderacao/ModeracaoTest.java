package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.DenunciasPublicas;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.AprovarFoto;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ConfirmarDenuncia;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.DescartarDenuncia;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.RecusarFoto;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.RecusarFotoEBanir;
import bipotheking.net.duora.moderacao.dominio.AcaoDeModeracao.ResolverDenunciaPublica;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.ImagemProcessada;
import bipotheking.net.duora.web.ProcessadorDeImagem;
import bipotheking.net.duora.web.Variante;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class ModeracaoTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 12);

  @Autowired private Moderacao moderacao;
  @Autowired private ContasDeTeste contas;
  @Autowired private FotosDeTeste fotosDeTeste;
  @Autowired private Denuncias denuncias;
  @Autowired private DenunciasPublicas denunciasPublicas;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private ProcessadorDeImagem processador;
  @Autowired private Auditoria auditoria;

  private final java.util.List<UUID> imagensEncontro = new java.util.ArrayList<>();

  @AfterEach
  void limparArquivos() {
    for (UUID id : imagensEncontro) {
      armazem.apagar("encontro", id);
      armazem.apagar("moderacao", id);
    }
    imagensEncontro.clear();
  }

  @Test
  void confirmarDenunciaBaneAuditaERecusaSegundaDecisaoCom409() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID denunciaId = inserirDenuncia(ana.id(), bia.id(), MotivoDenuncia.ASSEDIO, "ENCONTRO");

    ResultadoDaAcao resultado =
        moderacao.executar(admin.id(), new ConfirmarDenuncia(denunciaId, Nota.de("Ofensa grave")));

    assertThat(resultado).isEqualTo(new ResultadoDaAcao("CONFIRMADA", true, false));
    assertThat(estadoConta(bia.id())).isEqualTo(EstadoConta.BANIDA);
    assertThat(situacaoDenuncia(denunciaId)).isEqualTo("CONFIRMADA");
    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(TipoDeAcao.CONTA_BANIDA, TipoDeAcao.DENUNCIA_CONFIRMADA);

    assertThatThrownBy(() ->
            moderacao.executar(admin.id(), new ConfirmarDenuncia(denunciaId, Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.DENUNCIA_JA_RESOLVIDA));
  }

  @Test
  void adminNaoDecideDenunciaContraSiMesmo() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    UUID denunciaId = inserirDenuncia(ana.id(), admin.id(), MotivoDenuncia.OUTRO, "ENCONTRO");

    assertThatThrownBy(() ->
            moderacao.executar(admin.id(), new ConfirmarDenuncia(denunciaId, Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.ACESSO_NEGADO));
    assertThatThrownBy(() ->
            moderacao.executar(admin.id(), new DescartarDenuncia(denunciaId, Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.ACESSO_NEGADO));
    assertThat(situacaoDenuncia(denunciaId)).isEqualTo("PENDENTE");
  }

  @Test
  void confirmarImagemSensivelApagaOriginalECopiaAposCommit() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID encontroId = UUID.randomUUID();
    UUID imagemId = UUID.randomUUID();
    imagensEncontro.add(imagemId);

    jdbc.sql(
            "insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)"
                + " values (:id, 'PUBLICO', 'terraco', 0, '{}'::jsonb, :em, :em, 'SAIU')")
        .param("id", encontroId)
        .param("em", INICIO.atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into imagem_encontro (id, encontro_id, autor, largura, altura, criada_em)
            values (:id, :encontro, :autor, 800, 1200, :em)
            """)
        .param("id", imagemId)
        .param("encontro", encontroId)
        .param("autor", bia.id().valor())
        .param("em", INICIO.atOffset(ZoneOffset.UTC))
        .update();
    try (ImagemProcessada proc =
        processador.processar(
            new ByteArrayInputStream(FotosDeTeste.fixture(FotosDeTeste.RETRATO)))) {
      armazem.guardar("encontro", imagemId, proc);
    }
    armazem.copiar("encontro", "moderacao", imagemId);

    UUID denunciaId =
        inserirDenuncia(
            ana.id(),
            bia.id(),
            MotivoDenuncia.IMAGEM_SENSIVEL,
            "IMAGEM_ENCONTRO",
            imagemId.toString());
    jdbc.sql(
            """
            insert into evidencia_denuncia (denuncia_id, disponivel, contexto, itens, capturada_em)
            values (:id, true, 'Imagem no encontro', cast(:itens as jsonb), :em)
            """)
        .param("id", denunciaId)
        .param(
            "itens",
            "[{\"id\":\""
                + imagemId
                + "\",\"tipo\":\"IMAGEM\",\"segmentos\":[],\"imagemId\":\""
                + imagemId
                + "\",\"criadoEm\":\"2026-11-22T12:00:00Z\"}]")
        .param("em", INICIO.atOffset(ZoneOffset.UTC))
        .update();

    moderacao.executar(admin.id(), new ConfirmarDenuncia(denunciaId, Optional.empty()));

    assertThat(armazem.ler("encontro", imagemId, Variante.NITIDA)).isEmpty();
    assertThat(armazem.ler("moderacao", imagemId, Variante.NITIDA)).isEmpty();
    assertThat(
            jdbc.sql("select count(*) from imagem_encontro where id = :id")
                .param("id", imagemId)
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void descartarPareceMenorReativaSomenteQuandoNaoRestaOutraPendente() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste carol = contas.criar("Carol", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID d1 =
        denuncias.registrar(
            new NovaDenuncia(
                ana.id(),
                bia.id(),
                MotivoDenuncia.PARECE_MENOR,
                Optional.empty(),
                new ContextoDenuncia(
                    TipoDeContextoDenuncia.ENCONTRO, UUID.randomUUID().toString())));
    UUID d2 =
        denuncias.registrar(
            new NovaDenuncia(
                carol.id(),
                bia.id(),
                MotivoDenuncia.PARECE_MENOR,
                Optional.empty(),
                new ContextoDenuncia(
                    TipoDeContextoDenuncia.ENCONTRO, UUID.randomUUID().toString())));
    assertThat(estadoConta(bia.id())).isEqualTo(EstadoConta.SUSPENSA);

    ResultadoDaAcao primeiro =
        moderacao.executar(admin.id(), new DescartarDenuncia(d1, Optional.empty()));
    assertThat(primeiro).isEqualTo(new ResultadoDaAcao("DESCARTADA", false, false));
    assertThat(estadoConta(bia.id())).isEqualTo(EstadoConta.SUSPENSA);

    ResultadoDaAcao segundo =
        moderacao.executar(admin.id(), new DescartarDenuncia(d2, Nota.de("Maior de idade")));
    assertThat(segundo).isEqualTo(new ResultadoDaAcao("DESCARTADA", false, true));
    assertThat(estadoConta(bia.id())).isEqualTo(EstadoConta.ATIVA);
    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(
            TipoDeAcao.CONTA_REATIVADA,
            TipoDeAcao.DENUNCIA_DESCARTADA,
            TipoDeAcao.DENUNCIA_DESCARTADA);
  }

  @Test
  void aprovarRecusarERecusarEBanirFoto() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criar("Carol", NASCIMENTO);
    FotoId fotoA = fotosDeTeste.enviar(ana.id());
    FotoId fotoB = fotosDeTeste.enviar(bia.id());
    FotoId fotoC = fotosDeTeste.enviar(carol.id());

    assertThat(moderacao.executar(admin.id(), new AprovarFoto(fotoA)))
        .isEqualTo(new ResultadoDaAcao("APROVADA", false, false));
    assertThat(moderacao.executar(admin.id(), new RecusarFoto(fotoB, Nota.de("Escura"))))
        .isEqualTo(new ResultadoDaAcao("RECUSADA", false, false));
    assertThat(moderacao.executar(admin.id(), new RecusarFotoEBanir(fotoC, Nota.de("Proibida"))))
        .isEqualTo(new ResultadoDaAcao("RECUSADA", true, false));
    assertThat(estadoConta(carol.id())).isEqualTo(EstadoConta.BANIDA);
    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(
            TipoDeAcao.CONTA_BANIDA,
            TipoDeAcao.FOTO_RECUSADA_E_BANIDA,
            TipoDeAcao.FOTO_RECUSADA,
            TipoDeAcao.FOTO_APROVADA);
  }

  @Test
  void resolverDenunciaPublicaAuditaERecusaDuplicada() {
    ContaDeTeste admin = contas.criar("Mod", NASCIMENTO);
    denunciasPublicas.registrar(
        "ASSEDIO", "Relato publico", null, null, "tok", "127.0.0.1", Idioma.PT);
    UUID id = denunciasPublicas.pendentes(0, 10).getFirst().id();

    assertThat(
            moderacao.executar(admin.id(), new ResolverDenunciaPublica(id, Nota.de("Resolvida"))))
        .isEqualTo(new ResultadoDaAcao("RESOLVIDA", false, false));
    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(TipoDeAcao.DENUNCIA_PUBLICA_RESOLVIDA);

    assertThatThrownBy(
            () -> moderacao.executar(admin.id(), new ResolverDenunciaPublica(id, Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro ->
                assertThat(erro.codigo()).isEqualTo(CodigoModeracao.DENUNCIA_PUBLICA_JA_RESOLVIDA));
    assertThatThrownBy(() ->
            moderacao.executar(
                admin.id(), new ResolverDenunciaPublica(UUID.randomUUID(), Optional.empty())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro ->
                assertThat(erro.codigo()).isEqualTo(CodigoModeracao.DENUNCIA_PUBLICA_INEXISTENTE));
  }

  @Test
  void constraintDenunciaResolvidaCoerenteRecusaConfirmadaSemResolvidaEm() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);

    assertThatThrownBy(() ->
            jdbc.sql(
                    """
                    insert into denuncia (
                        id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                        situacao, criada_em, resolvida_em
                    )
                    values (:id, 'PESSOA', :denunciante, :denunciado, 'ASSEDIO', 'ENCONTRO', :ref,
                        'CONFIRMADA', :agora, null)
                    """)
                .param("id", UUID.randomUUID())
                .param("denunciante", ana.id().valor())
                .param("denunciado", bia.id().valor())
                .param("ref", UUID.randomUUID().toString())
                .param("agora", INICIO.atOffset(ZoneOffset.UTC))
                .update())
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("denuncia_resolvida_coerente");
  }

  private UUID inserirDenuncia(
      ContaId denunciante, ContaId denunciado, MotivoDenuncia motivo, String contextoTipo) {
    return inserirDenuncia(
        denunciante, denunciado, motivo, contextoTipo, UUID.randomUUID().toString());
  }

  private UUID inserirDenuncia(
      ContaId denunciante,
      ContaId denunciado,
      MotivoDenuncia motivo,
      String contextoTipo,
      String contextoRef) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, :motivo, :tipo, :ref,
                'PENDENTE', :agora)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("motivo", motivo.name())
        .param("tipo", contextoTipo)
        .param("ref", contextoRef)
        .param("agora", INICIO.atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private EstadoConta estadoConta(ContaId conta) {
    return EstadoConta.valueOf(
        jdbc.sql("select estado from conta where id = :id")
            .param("id", conta.valor())
            .query(String.class)
            .single());
  }

  private String situacaoDenuncia(UUID id) {
    return jdbc.sql("select situacao from denuncia where id = :id")
        .param("id", id)
        .query(String.class)
        .single();
  }
}
