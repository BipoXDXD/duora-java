package bipotheking.net.duora.e2e.piloto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consolida e grava o relatório da rodada em {@code target/piloto/rodada-<data>/relatorio.json},
 * mantendo apenas contagens, tempos e evidências agregadas sem dados pessoais (PII).
 */
final class RelatorioDaRodada {

  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private static final DateTimeFormatter DATA_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final Instant inicio;
  private final String alvo;
  private final List<CenarioRegistrado> cenarios = new ArrayList<>();
  private long contasCriadas;
  private long contasExcluidas;

  RelatorioDaRodada(String alvo) {
    this.inicio = Instant.now();
    this.alvo = alvo;
  }

  record CenarioRegistrado(
      String nome,
      boolean sucesso,
      long duracaoMs,
      Map<String, Long> contagens,
      Map<String, Object> evidencias) {}

  void registrar(
      String nome,
      boolean sucesso,
      long duracaoMs,
      Map<String, Long> contagens,
      Map<String, Object> evidencias) {
    cenarios.add(
        new CenarioRegistrado(
            nome, sucesso, duracaoMs, Map.copyOf(contagens), Map.copyOf(evidencias)));
  }

  void registrarContas(long criadas, long excluidas) {
    this.contasCriadas += criadas;
    this.contasExcluidas += excluidas;
  }

  Path gravar() throws IOException {
    String data = DATA_FMT.format(LocalDate.now(FUSO));
    Path diretorio = Path.of("target", "piloto", "rodada-" + data);
    Files.createDirectories(diretorio);
    Path destino = diretorio.resolve("relatorio.json");

    long aprovados = cenarios.stream().filter(CenarioRegistrado::sucesso).count();
    long duracaoTotalMs = Math.max(0L, Instant.now().toEpochMilli() - inicio.toEpochMilli());

    Map<String, Object> totais = new LinkedHashMap<>();
    totais.put("cenariosExecutados", cenarios.size());
    totais.put("cenariosAprovados", aprovados);
    totais.put("contasCriadas", contasCriadas);
    totais.put("contasExcluidas", contasExcluidas);
    totais.put("duracaoTotalMs", duracaoTotalMs);

    Map<String, Object> documento = new LinkedHashMap<>();
    documento.put("rodadaEm", inicio.toString());
    documento.put("alvo", alvo);
    documento.put("totais", totais);
    documento.put("cenarios", cenarios);

    String conteudo = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(documento);
    Files.writeString(destino, conteudo + System.lineSeparator(), StandardCharsets.UTF_8);
    return destino;
  }
}
