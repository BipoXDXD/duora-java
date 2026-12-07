package bipotheking.net.duora.retencao;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.web.BancoDeTeste;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Os prazos das políticas de retenção batem com a tabela "Por quanto tempo guardamos" da política
 * de privacidade, lida do próprio documento publicado.
 */
class PrazosDaPlataformaTest extends BancoDeTeste {

  private static final String POLITICA_DE_PRIVACIDADE = "/legal/privacidade.md";
  private static final String SECAO = "## Por quanto tempo guardamos";

  /**
   * Linha da tabela para as políticas que a cumprem, na ordem dos prazos que a linha cita (ou um
   * prazo único compartilhado pelas políticas da mesma linha). Ficam de fora as linhas sem prazo
   * (conta e aceites até a exclusão, código do e-mail recusado). A selfie e o documento da
   * verificação de idade nunca são gravados: não há o que expirar.
   */
  private static final Map<String, List<String>> POLITICAS_POR_LINHA =
      Map.ofEntries(
          entry("Link de entrada", List.of("links-de-entrada")),
          entry("Sessão", List.of("sessoes-expiradas")),
          entry(
              "Mensagens e imagens do chat do encontro",
              List.of("chat-do-encontro", "imagens-do-encontro")),
          entry("Mensagens da conversa entre conexões", List.of("conversa-desfeita")),
          entry("Evidência de denúncia", List.of("evidencias-de-denuncia")),
          entry("Metadados de avisos de conversa", List.of("avisos-de-conversa")),
          entry("E-mails e avisos na fila de envio", List.of("outbox-enviada", "outbox-falhada")),
          entry("Chaves de repetição de pedidos", List.of("chaves-de-idempotencia")),
          entry("Registros de acesso (IP, porta e horário)", List.of("registros-de-acesso")),
          entry("Denúncias feitas sem conta", List.of("denuncias-publicas")),
          entry("Contagens diárias de conta nova", List.of("uso-conta-nova")),
          entry("Tentativas de verificação de idade", List.of("tentativas-de-verificacao")),
          entry("Arquivos temporários de imagem", List.of("imagens-temporarias")),
          entry("Arquivo de foto trocada, recusada ou removida", List.of("fotos-orfas")),
          entry("Localização (área de cerca de 5 km)", List.of("localizacoes-paradas")),
          entry("Avisos de tempo real (fila e encontro)", List.of("eventos-de-conta")),
          entry("Inscrição de avisos do navegador", List.of("inscricoes-de-push-paradas")),
          entry("Tempo de espera na fila, sem identificar a conta", List.of("esperas-concluidas")),
          entry("Chamada de voz e cotas", List.of("chamadas-de-voz", "cotas-de-voz")),
          entry("Clipe de voz de denúncia", List.of("clipes-de-voz")),
          entry("Comentário do feedback pós-encontro", List.of("feedback-comentarios")));

  /**
   * Linhas sem política de retenção: os dados ficam até a pessoa apagar, desligar ou excluir a
   * conta, e saem pelos ganchos da exclusão. Ajustes de busca (tabela {@code preferencias}), namoro
   * e orientação dependem de {@code perfil}; os pares vetados (tabela {@code par_vetado}) e os
   * cenários já jogados (tabela {@code cenario_jogado}) nunca vencem; o lugar na fila (tabela
   * {@code fila_espera}) sai pela desistência, pelo encontro ou pela ausência, no ciclo do
   * pareamento.
   */
  private static final List<String> LINHAS_SEM_POLITICA =
      List.of(
          "Conta, perfil e foto",
          "Ajustes de busca (idade e distância)",
          "Gênero e quem você quer conhecer",
          "Orientação",
          "Preferências e controle de avisos",
          "Pares que não voltam a se encontrar",
          "Cenários que você já jogou",
          "Lugar na fila de espera");

  private static final Pattern PRAZO = Pattern.compile("(\\d+) (minutos?|horas?|dias?|mês|meses)");

  /** Seis meses são os 183 dias do Marco Civil: um mês conta 30,5 dias (732 horas). */
  private static final Duration UM_MES = Duration.ofHours(732);

  @Autowired private ExpiracaoDeDados expiracao;

  @Test
  void prazosDaPlataformaBatemComAPoliticaDePrivacidade() throws IOException {
    Map<String, String> tabela = tabelaDeRetencao();
    assertThat(tabela).containsKeys(POLITICAS_POR_LINHA.keySet().toArray(String[]::new));

    Map<String, Duration> esperados = new HashMap<>();
    POLITICAS_POR_LINHA.forEach((dado, politicas) -> {
      List<Duration> prazos = prazosDaRetencao(Objects.requireNonNull(tabela.get(dado)));
      if (prazos.size() == 1) {
        politicas.forEach(politica -> esperados.put(politica, prazos.getFirst()));
      } else {
        assertThat(prazos).as("prazos da linha %s", dado).hasSameSizeAs(politicas);
        for (int i = 0; i < politicas.size(); i++) {
          esperados.put(politicas.get(i), prazos.get(i));
        }
      }
    });

    assertThat(expiracao.prazos()).containsExactlyInAnyOrderEntriesOf(esperados);
  }

  @Test
  void linhasSemPoliticaEstaoNaTabela() throws IOException {
    Map<String, String> tabela = tabelaDeRetencao();

    assertThat(LINHAS_SEM_POLITICA)
        .allSatisfy(dado -> {
          assertThat(tabela).as(dado).containsKey(dado);
          assertThat(tabela.get(dado)).as(dado).contains("até");
        })
        .doesNotContainAnyElementsOf(POLITICAS_POR_LINHA.keySet());
  }

  /**
   * Cada tabela da Etapa 4 tem a sua linha na tabela de retenção (E1, P4, P5, P6, E5 e P9), com
   * política ou em {@link #LINHAS_SEM_POLITICA}.
   */
  @Test
  void linhasDaEtapa4EstaoNaTabela() throws IOException {
    List<String> daEtapa4 =
        List.of(
            "Avisos de tempo real (fila e encontro)",
            "Pares que não voltam a se encontrar",
            "Cenários que você já jogou",
            "Lugar na fila de espera",
            "Inscrição de avisos do navegador",
            "Tempo de espera na fila, sem identificar a conta");

    assertThat(tabelaDeRetencao()).containsKeys(daEtapa4.toArray(String[]::new));
    assertThat(daEtapa4)
        .allSatisfy(dado ->
            assertThat(POLITICAS_POR_LINHA.containsKey(dado) || LINHAS_SEM_POLITICA.contains(dado))
                .as(dado)
                .isTrue());
  }

  /** As linhas da tabela da seção de retenção: dado para o texto do prazo. */
  private static Map<String, String> tabelaDeRetencao() throws IOException {
    String documento;
    try (InputStream entrada =
        PrazosDaPlataformaTest.class.getResourceAsStream(POLITICA_DE_PRIVACIDADE)) {
      documento =
          new String(Objects.requireNonNull(entrada).readAllBytes(), StandardCharsets.UTF_8);
    }
    String secao = documento.substring(documento.indexOf(SECAO) + SECAO.length());
    Map<String, String> linhas = new LinkedHashMap<>();
    for (String linha : secao.lines().dropWhile(l -> !l.startsWith("|")).toList()) {
      if (!linha.startsWith("|")) {
        break;
      }
      String[] colunas = linha.split("\\|");
      String dado = colunas[1].strip();
      if (!dado.equals("Dado") && !dado.startsWith("---")) {
        linhas.put(dado, colunas[2].strip());
      }
    }
    return linhas;
  }

  /**
   * Os prazos de retenção citados no texto. Antes do ponto e vírgula vem a validade (do link, da
   * sessão), não a retenção; "ao vencer" é prazo zero depois do vencimento.
   */
  private static List<Duration> prazosDaRetencao(String texto) {
    String retencao = texto.substring(texto.lastIndexOf(';') + 1);
    if (retencao.contains("ao vencer")) {
      return List.of(Duration.ZERO);
    }
    List<Duration> prazos = new ArrayList<>();
    Matcher prazo = PRAZO.matcher(retencao);
    while (prazo.find()) {
      long quantidade = Long.parseLong(prazo.group(1));
      String unidade = prazo.group(2);
      prazos.add(
          switch (unidade.charAt(0)) {
            case 'm' ->
                unidade.startsWith("min")
                    ? Duration.ofMinutes(quantidade)
                    : UM_MES.multipliedBy(quantidade);
            case 'h' -> Duration.ofHours(quantidade);
            default -> Duration.ofDays(quantidade);
          });
    }
    return prazos;
  }
}
