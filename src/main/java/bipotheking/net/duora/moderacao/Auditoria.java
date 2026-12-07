package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.RepositorioDeAuditoria.LinhaDeAuditoria;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.perfil.PerfilPublico;
import bipotheking.net.duora.perfil.Perfis;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Trilha de auditoria administrativa imutável (somente inclusão na transação da ação). */
@Service
public class Auditoria {

  public static final int LIMITE_MAXIMO = 50;
  private static final String CONTA_EXCLUIDA = "Conta excluída";

  private final RepositorioDeAuditoria repositorio;
  private final Perfis perfis;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;

  Auditoria(
      RepositorioDeAuditoria repositorio, Perfis perfis, GeradorDeIds geradorDeIds, Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.perfis = Objects.requireNonNull(perfis, "perfis");
    this.geradorDeIds = Objects.requireNonNull(geradorDeIds, "geradorDeIds");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void registrar(
      ContaId admin,
      TipoDeAcao tipo,
      Optional<ContaId> alvo,
      Optional<String> referencia,
      Optional<Nota> nota) {
    Objects.requireNonNull(admin, "admin");
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(alvo, "alvo");
    Objects.requireNonNull(referencia, "referencia");
    Objects.requireNonNull(nota, "nota");
    repositorio.inserir(
        geradorDeIds.novo(), admin, tipo, alvo, referencia, nota, relogio.instant());
  }

  /** Registra abertura ou fechamento do cadastro administrativo do piloto. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void registrarCadastroAlterado(ContaId admin, boolean aberto) {
    registrar(
        admin,
        TipoDeAcao.CADASTRO_ALTERADO,
        Optional.empty(),
        Optional.of(aberto ? "aberto" : "fechado"),
        Optional.empty());
  }

  /** Registra alteração da capacidade máxima simultânea de encontros pelo painel. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void registrarCapacidadeAlterada(ContaId admin, int maximo) {
    registrar(
        admin,
        TipoDeAcao.CAPACIDADE_ALTERADA,
        Optional.empty(),
        Optional.of(Integer.toString(maximo)),
        Optional.empty());
  }

  @Transactional(readOnly = true)
  public PaginaDeAuditoria pagina(Optional<Long> antesDeSeq, int limite) {
    Objects.requireNonNull(antesDeSeq, "antesDeSeq");
    if (limite < 1 || limite > LIMITE_MAXIMO) {
      throw new IllegalArgumentException("limite deve estar entre 1 e " + LIMITE_MAXIMO);
    }
    if (antesDeSeq.isPresent() && antesDeSeq.get() <= 0) {
      throw new IllegalArgumentException("antesDeSeq deve ser positivo");
    }
    List<LinhaDeAuditoria> linhas = repositorio.listarAntesDe(antesDeSeq, limite + 1);
    boolean temProxima = linhas.size() > limite;
    List<LinhaDeAuditoria> pagina = temProxima ? linhas.subList(0, limite) : linhas;
    Map<ContaId, String> apelidos = new HashMap<>();
    List<RegistroDeAuditoria> itens =
        pagina.stream()
            .map(linha ->
                new RegistroDeAuditoria(
                    linha.seq(),
                    apelido(linha.admin(), apelidos),
                    linha.tipo(),
                    linha.alvo().map(id -> apelido(id, apelidos)),
                    linha.referencia(),
                    linha.nota(),
                    linha.criadaEm()))
            .toList();
    Optional<Long> proximaAntesDe =
        temProxima ? Optional.of(itens.getLast().seq()) : Optional.empty();
    return new PaginaDeAuditoria(itens, proximaAntesDe);
  }

  private String apelido(ContaId conta, Map<ContaId, String> cache) {
    return cache.computeIfAbsent(
        conta, id -> perfis.publico(id).map(PerfilPublico::apelido).orElse(CONTA_EXCLUIDA));
  }
}
