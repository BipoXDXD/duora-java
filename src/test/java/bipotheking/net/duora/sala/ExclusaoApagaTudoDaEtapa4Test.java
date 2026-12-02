package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.push.AvisosDePush;
import bipotheking.net.duora.push.InscricoesDePush;
import bipotheking.net.duora.push.TipoDePush;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guarda da exclusão da Etapa 4: a conta vira lápide e a linha dela não sai, então nenhum {@code on
 * delete cascade} a partir de {@code conta} dispara. Cada tabela que a etapa criou com a conta
 * precisa sair por um gancho, e o que fica em memória (a sala do encontro e o convite aberto) não
 * pode continuar ligado a ela.
 *
 * <p>Fica de fora {@code espera_concluida} (V55): ela não tem {@code conta_id} nem nada que leve à
 * conta, só os dois instantes da espera, e sai pela própria retenção de 15 dias.
 */
@Import(EncontrosDeTeste.class)
class ExclusaoApagaTudoDaEtapa4Test extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 4);
  private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/exclusao";
  private static final String P256DH = base64(65);
  private static final String AUTH = base64(16);

  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private EntregaEspia espia;
  @Autowired private AberturaDeEncontro abertura;
  @Autowired private Fila fila;
  @Autowired private VetosDePar vetos;
  @Autowired private InscricoesDePush inscricoes;
  @Autowired private AvisosDePush avisos;
  @Autowired private TransactionTemplate transacao;

  private final List<ContaDeTeste> todas = new ArrayList<>();

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @AfterEach
  void encerrar() {
    // As salas vivem em memória e o contexto é dividido: nenhuma ocupa vaga no teste seguinte.
    for (ContaDeTeste conta : todas) {
      abertura.encontroAtivoDe(conta.id()).ifPresent(abertura::cancelar);
    }
  }

  @Test
  void nenhumaLinhaSobra() {
    // Os ids crescem com a criação (UUIDv7): a conta criada antes fica do lado menor do par.
    ContaId antes = contas.criarAtiva().id();
    ContaDeTeste lia = conta("Lia");
    ContaDeTeste rui = conta("Rui");
    encontros.parear(lia, rui);
    vetos.vetar(ParDeContas.de(lia.id(), antes), MotivoVeto.NAO);
    vetos.vetar(ParDeContas.de(lia.id(), rui.id()), MotivoVeto.SAIDA);
    inscricoes.inscrever(lia.id(), ENDPOINT, P256DH, AUTH);
    transacao.executeWithoutResult(status -> avisos.registrar(lia.id(), TipoDePush.COMPATIVEL));
    assertThat(linhasPorTabela(lia.id()))
        .as("antes da exclusão")
        .allSatisfy((tabela, linhas) -> assertThat(linhas).as(tabela).isPositive());

    exclusao.excluir(lia.id(), true);

    assertThat(linhasPorTabela(lia.id()))
        .allSatisfy((tabela, linhas) -> assertThat(linhas).as(tabela).isZero());
    assertThat(fila.estado(lia.id())).as("fila").isEmpty();
    assertThat(linhasDaConta(lia.id())).as("lápide").isEqualTo(1);
  }

  @Test
  void nadaSobraNaMemoria() {
    ContaDeTeste lia = conta("Lia");
    ContaDeTeste rui = conta("Rui");
    ContaDeTeste ana = conta("Ana");
    String encontro = encontros.parear(lia, rui);
    String convite = abertura.abrirPrivado(ana.id(), "terraco").convite();

    exclusao.excluir(lia.id(), true);
    exclusao.excluir(ana.id(), true);

    assertThat(abertura.encontroAtivoDe(lia.id())).as("sala da pareada").isEmpty();
    assertThat(abertura.encontroAtivoDe(rui.id())).as("par da excluída").isEmpty();
    assertThat(abertura.presente(encontro, lia.id())).as("assento").isFalse();
    assertThat(abertura.criadorDoConvite(convite)).as("convite aberto").isEmpty();
    assertThat(abertura.encontroAtivoDe(ana.id())).as("sala privada").isEmpty();
  }

  private ContaDeTeste conta(String apelido) {
    ContaDeTeste conta = contas.criar(apelido, NASCIMENTO);
    todas.add(conta);
    return conta;
  }

  /** As tabelas da Etapa 4 com a conta, cada uma pela coluna ou chave que a liga à conta. */
  private Map<String, Long> linhasPorTabela(ContaId conta) {
    Map<String, Long> linhas = new LinkedHashMap<>();
    linhas.put(
        "evento_conta", contar("select count(*) from evento_conta where conta_id = :c", conta));
    linhas.put(
        "par_vetado (menor)",
        contar("select count(*) from par_vetado where conta_menor = :c", conta));
    linhas.put(
        "par_vetado (maior)",
        contar("select count(*) from par_vetado where conta_maior = :c", conta));
    linhas.put(
        "cenario_jogado", contar("select count(*) from cenario_jogado where conta_id = :c", conta));
    linhas.put(
        "participante_encontro",
        contar("select count(*) from participante_encontro where conta_id = :c", conta));
    linhas.put(
        "fila_espera", contar("select count(*) from fila_espera where conta_id = :c", conta));
    linhas.put(
        "push_inscricao", contar("select count(*) from push_inscricao where conta_id = :c", conta));
    linhas.put(
        "outbox (push pendente)",
        jdbc.sql("select count(*) from outbox where titular = :titular and carga is not null")
            .param("titular", "push:" + conta)
            .query(Long.class)
            .single());
    return linhas;
  }

  private long contar(String consulta, ContaId conta) {
    return jdbc.sql(consulta).param("c", conta.valor()).query(Long.class).single();
  }

  private long linhasDaConta(ContaId conta) {
    return contar("select count(*) from conta where id = :c", conta);
  }

  private static String base64(int bytes) {
    byte[] valor = new byte[bytes];
    Arrays.fill(valor, (byte) 7);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(valor);
  }
}
