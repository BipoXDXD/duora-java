package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EstatisticasDeConexoesTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1994, 5, 10);

  @Autowired private ContasDeTeste contas;
  @Autowired private EstatisticasDeConexoes estatisticas;

  @Test
  void contaDecisoesCompletasSimMutuoEConversasIniciadasAte7Dias() {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criarReal("Carol", NASCIMENTO);
    ContaDeTeste davi = contas.criarReal("Davi", NASCIMENTO);
    ContaDeTeste eva = contas.criarReal("Eva", NASCIMENTO);
    ContaDeTeste feo = contas.criarReal("Feo", NASCIMENTO);
    ContaDeTeste testeA = contas.criar("TesteA", NASCIMENTO);
    ContaDeTeste testeB = contas.criar("TesteB", NASCIMENTO);

    LocalDate dia = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    IntervaloDeDia intervalo = IntervaloDeDia.de(dia);

    // 1. Decisão completa no dia + conexão com conversa iniciada no limite exato de 7 dias
    UUID enc1 = inserirEncontro(INICIO);
    inserirDecisao(enc1, ana.id(), "SIM", INICIO);
    inserirDecisao(enc1, bia.id(), "SIM", INICIO.plusSeconds(60));
    UUID con1 = inserirConexao(ana.id(), bia.id(), enc1, INICIO.plusSeconds(60));
    inserirMensagem(con1, ana.id(), INICIO.plusSeconds(120));
    inserirMensagem(con1, bia.id(), INICIO.plusSeconds(60).plus(Duration.ofDays(7)));

    // 2. Decisão completa no dia, mas 2ª mensagem só após 7d + 1s (não conta conversa iniciada)
    UUID enc2 = inserirEncontro(INICIO);
    inserirDecisao(enc2, carol.id(), "SIM", INICIO);
    inserirDecisao(enc2, davi.id(), "SIM", INICIO.plusSeconds(30));
    UUID con2 = inserirConexao(carol.id(), davi.id(), enc2, INICIO.plusSeconds(30));
    inserirMensagem(con2, carol.id(), INICIO.plusSeconds(40));
    inserirMensagem(
        con2, davi.id(), INICIO.plusSeconds(30).plus(Duration.ofDays(7)).plusSeconds(1));

    // 3. Decisão incompleta (1 resposta só) -> não conta
    UUID enc3 = inserirEncontro(INICIO);
    inserirDecisao(enc3, eva.id(), "SIM", INICIO);

    // 4. Decisão cuja 2ª resposta cai no dia seguinte -> não conta neste dia
    UUID enc4 = inserirEncontro(INICIO);
    inserirDecisao(enc4, feo.id(), "NAO", INICIO);
    inserirDecisao(enc4, eva.id(), "SIM", intervalo.fim());

    // 5. Conexão de teste -> excluída
    UUID encTeste = inserirEncontro(INICIO);
    inserirDecisao(encTeste, testeA.id(), "SIM", INICIO);
    inserirDecisao(encTeste, testeB.id(), "SIM", INICIO);
    UUID conTeste = inserirConexao(testeA.id(), testeB.id(), encTeste, INICIO);
    inserirMensagem(conTeste, testeA.id(), INICIO.plusSeconds(10));
    inserirMensagem(conTeste, testeB.id(), INICIO.plusSeconds(20));

    ContagemDeConexoes contagem = estatisticas.contar(intervalo, Set.of(testeA.id(), testeB.id()));
    assertThat(contagem.decisoesCompletas()).isEqualTo(2);
    assertThat(contagem.simMutuo()).isEqualTo(2);
    assertThat(contagem.conversasIniciadas()).isEqualTo(1);

    ContagemDeConexoes semExclusao = estatisticas.contar(intervalo, Set.of());
    assertThat(semExclusao.decisoesCompletas()).isEqualTo(3);
    assertThat(semExclusao.simMutuo()).isEqualTo(3);
    assertThat(semExclusao.conversasIniciadas()).isEqualTo(2);
  }

  private UUID inserirEncontro(Instant abertoEm) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)
            values (:id, 'PUBLICO', 'terraco', 0, '{}'::jsonb, :aberto, :aberto, 'ACORDO')
            """)
        .param("id", id)
        .param("aberto", utc(abertoEm))
        .update();
    return id;
  }

  private void inserirDecisao(UUID encontroId, ContaId conta, String resposta, Instant em) {
    jdbc.sql(
            """
            insert into decisao_encontro (encontro_id, conta_id, resposta, automatica, respondida_em)
            values (:enc, :conta, :resp, false, :em)
            """)
        .param("enc", encontroId)
        .param("conta", conta.valor())
        .param("resp", resposta)
        .param("em", utc(em))
        .update();
  }

  private UUID inserirConexao(ContaId a, ContaId b, UUID encontroId, Instant em) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a, b);
    jdbc.sql(
            """
            insert into conexao (id, conta_menor, conta_maior, encontro_id, criada_em)
            values (:id, :menor, :maior, :enc, :em)
            """)
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("enc", encontroId)
        .param("em", utc(em))
        .update();
    return id;
  }

  private void inserirMensagem(UUID conexaoId, ContaId autor, Instant em) {
    jdbc.sql(
            """
            insert into mensagem_conexao (id, conexao_id, autor, tipo, texto, criada_em)
            values (:id, :con, :autor, 'TEXTO', 'oi', :em)
            """)
        .param("id", UUID.randomUUID())
        .param("con", conexaoId)
        .param("autor", autor.valor())
        .param("em", utc(em))
        .update();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
