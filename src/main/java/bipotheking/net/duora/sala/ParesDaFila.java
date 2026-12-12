package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.sala.dominio.EntradaNaFila;
import bipotheking.net.duora.sala.dominio.Espera;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * O destino dos pares que ainda têm linha na fila. O ciclo acompanha todos; a entrada na fila
 * resolve o da própria conta, quando o encontro já acabou e o ciclo ainda não passou. Roda na
 * transação de quem chama, com a guarda de {@link AberturaDeEncontro#travarEstado}.
 */
final class ParesDaFila {

  private final RepositorioDaFila repositorio;
  private final RepositorioDeEsperas esperas;
  private final AberturaDeEncontro abertura;
  private final ConfigDoPareamento config;

  ParesDaFila(
      RepositorioDaFila repositorio,
      RepositorioDeEsperas esperas,
      AberturaDeEncontro abertura,
      ConfigDoPareamento config) {
    this.repositorio = repositorio;
    this.esperas = esperas;
    this.abertura = abertura;
    this.config = config;
  }

  /**
   * Fecha o par da conta se o encontro dele já acabou. Depois disto a conta está fora da fila ou
   * voltou a esperar (o outro não chegou no prazo); com o encontro em andamento, nada muda.
   */
  void resolverEncerrado(ContaId conta, Instant agora) {
    Optional<String> encerrado = encontroDe(conta).filter(encontro -> !abertura.ativo(encontro));
    if (encerrado.isEmpty()) {
      return;
    }
    acompanhar(encerrado.get(), List.of(), agora);
    // O parceiro está travado por outra transação: só a linha desta conta sai agora.
    if (encontroDe(conta).isPresent()) {
      sair(conta, agora, false);
    }
  }

  /**
   * O encontro da entrada acabou e ela não volta a esperar. No cancelado por ausência, quem chegou
   * volta, e a entrada segue valendo até o ciclo decidir.
   */
  boolean sairaNoProximoCiclo(EntradaNaFila entrada) {
    return Optional.ofNullable(entrada.encontroId())
        .flatMap(encontro -> abertura.acompanhar(encontro, List.of(entrada.conta())))
        .filter(par -> !par.ativo() && !par.canceladoPorAusencia())
        .isPresent();
  }

  private Optional<String> encontroDe(ContaId conta) {
    return repositorio.daConta(conta).map(EntradaNaFila::encontroId);
  }

  /**
   * Os dois chegaram: saem da fila, com a espera gravada como pareada. O encontro sumiu (ex.:
   * reinício): os dois voltam a esperar. Passou o prazo sem os dois: o encontro é cancelado, quem
   * chegou volta a esperar e quem não chegou sai da fila, com a espera não pareada. Nenhum desses
   * casos veta o par; quem volta a esperar não grava espera.
   *
   * @return as entradas que voltaram a esperar
   */
  List<EntradaNaFila> acompanhar(String encontro, List<EntradaNaFila> linhas, Instant agora) {
    if (linhas.size() < 2) {
      return repositorio
          .travarEncontro(encontro)
          .map(completas -> acompanharTravadas(encontro, completas, agora))
          .orElseGet(List::of);
    }
    return acompanharTravadas(encontro, linhas, agora);
  }

  private List<EntradaNaFila> acompanharTravadas(
      String encontro, List<EntradaNaFila> linhas, Instant agora) {
    if (linhas.isEmpty()) {
      return List.of(); // Os dois desistiram entre a leitura e a trava.
    }
    List<ContaId> contas = linhas.stream().map(EntradaNaFila::conta).toList();
    Optional<AberturaDeEncontro.AcompanhamentoDoEncontro> encontrado =
        abertura.acompanhar(encontro, contas);
    if (encontrado.isEmpty()) {
      abertura.cancelar(encontro);
      linhas.forEach(linha -> repositorio.devolver(linha.conta()));
      return linhas.stream().map(ParesDaFila::devolvida).toList();
    }
    AberturaDeEncontro.AcompanhamentoDoEncontro acompanhamento = encontrado.get();
    Instant pareadoEm = Objects.requireNonNull(linhas.getFirst().pareadoEm());
    boolean parCompleto = linhas.size() == 2;
    boolean todosChegaram = parCompleto && acompanhamento.presentes().containsAll(contas);
    if (todosChegaram) {
      linhas.forEach(linha -> sair(linha.conta(), pareadoEm, true));
      return List.of();
    }
    if (!acompanhamento.ativo() && !acompanhamento.canceladoPorAusencia()) {
      linhas.forEach(linha -> sair(linha.conta(), agora, false));
      return List.of();
    }
    if (acompanhamento.ativo()
        && parCompleto
        && Duration.between(pareadoEm, agora).compareTo(config.prazoParaEntrar()) <= 0) {
      return List.of();
    }
    abertura.cancelar(encontro);
    List<EntradaNaFila> devolvidas = new ArrayList<>();
    for (EntradaNaFila linha : linhas) {
      if (acompanhamento.presentes().contains(linha.conta())) {
        repositorio.devolver(linha.conta());
        devolvidas.add(devolvida(linha));
      } else {
        sair(linha.conta(), agora, false);
      }
    }
    return devolvidas;
  }

  /**
   * Tira a conta da fila e grava a espera, sem a conta, na transação corrente. Pareada só quando os
   * dois chegaram ao encontro, com a saída na hora do par; conta de teste não grava.
   */
  void sair(ContaId conta, Instant saiuEm, boolean pareada) {
    repositorio
        .remover(conta)
        .filter(saida -> !saida.deTeste())
        .ifPresent(saida -> esperas.registrar(Espera.concluida(saida.entrouEm(), saiuEm, pareada)));
  }

  private static EntradaNaFila devolvida(EntradaNaFila linha) {
    return new EntradaNaFila(
        linha.conta(), linha.entrouEm(), linha.deTeste(), null, null, null, null);
  }
}
