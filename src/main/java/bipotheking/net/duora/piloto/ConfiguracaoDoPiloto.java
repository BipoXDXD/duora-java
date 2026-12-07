package bipotheking.net.duora.piloto;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.PortaoDeCadastro;
import bipotheking.net.duora.moderacao.Auditoria;
import bipotheking.net.duora.piloto.dominio.RepositorioDeConfiguracao;
import bipotheking.net.duora.piloto.dominio.RepositorioDeConfiguracao.ValoresDaConfiguracao;
import bipotheking.net.duora.sala.EsperaAtualDaFila;
import bipotheking.net.duora.sala.EstatisticasDaFila;
import bipotheking.net.duora.sala.LimiteDeSimultaneidade;
import bipotheking.net.duora.sala.OcupacaoDeEncontros;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Configuração viva do piloto: controla abertura de cadastro e capacidade simultânea máxima, com
 * fallback para as propriedades quando a tabela {@code configuracao_piloto} ainda não tem linha.
 */
@Service
@Primary
public class ConfiguracaoDoPiloto implements PortaoDeCadastro, LimiteDeSimultaneidade {

  static final int CAPACIDADE_MINIMA = 1;
  static final int CAPACIDADE_MAXIMA = 50;

  private final RepositorioDeConfiguracao repositorio;
  private final OcupacaoDeEncontros ocupacao;
  private final EstatisticasDaFila estatisticasDaFila;
  private final Auditoria auditoria;
  private final Clock relogio;
  private final boolean cadastroAbertoPadrao;
  private final int maximoPadrao;

  ConfiguracaoDoPiloto(
      RepositorioDeConfiguracao repositorio,
      OcupacaoDeEncontros ocupacao,
      EstatisticasDaFila estatisticasDaFila,
      Auditoria auditoria,
      Clock relogio,
      @Value("${duora.cadastro.aberto:true}") boolean cadastroAbertoPadrao,
      @Value("${duora.encontros.maximo-simultaneos:10}") int maximoPadrao) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.ocupacao = Objects.requireNonNull(ocupacao, "ocupacao");
    this.estatisticasDaFila = Objects.requireNonNull(estatisticasDaFila, "estatisticasDaFila");
    this.auditoria = Objects.requireNonNull(auditoria, "auditoria");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
    this.cadastroAbertoPadrao = cadastroAbertoPadrao;
    this.maximoPadrao = maximoPadrao;
  }

  @Override
  @Transactional(readOnly = true)
  public boolean cadastroAberto() {
    return repositorio
        .ler()
        .map(ValoresDaConfiguracao::cadastroAberto)
        .orElse(cadastroAbertoPadrao);
  }

  @Override
  @Transactional(readOnly = true)
  public int maximo() {
    return repositorio.ler().map(ValoresDaConfiguracao::maximoSimultaneos).orElse(maximoPadrao);
  }

  @Transactional(readOnly = true)
  public EstadoDoPiloto estado() {
    Optional<ValoresDaConfiguracao> gravada = repositorio.ler();
    boolean aberto =
        gravada.map(ValoresDaConfiguracao::cadastroAberto).orElse(cadastroAbertoPadrao);
    int maximo = gravada.map(ValoresDaConfiguracao::maximoSimultaneos).orElse(maximoPadrao);
    EsperaAtualDaFila espera = estatisticasDaFila.agora();
    return new EstadoDoPiloto(
        aberto, maximo, ocupacao.ativos(), espera.aguardandoVaga(), espera.esperaMaisLongaDesde());
  }

  @Transactional
  public void abrirCadastro(ContaId admin, boolean aberto) {
    Objects.requireNonNull(admin, "admin");
    repositorio.salvarCadastro(aberto, maximoPadrao, relogio.instant(), admin);
    auditoria.registrarCadastroAlterado(admin, aberto);
  }

  @Transactional
  public void definirCapacidade(ContaId admin, int maximo) {
    Objects.requireNonNull(admin, "admin");
    if (maximo < CAPACIDADE_MINIMA || maximo > CAPACIDADE_MAXIMA) {
      throw CodigoPiloto.CAPACIDADE_INVALIDA.erro();
    }
    repositorio.salvarCapacidade(maximo, cadastroAbertoPadrao, relogio.instant(), admin);
    auditoria.registrarCapacidadeAlterada(admin, maximo);
  }
}
