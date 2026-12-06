package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.CorteDeVoz;
import bipotheking.net.duora.voz.dominio.Chamada;
import bipotheking.net.duora.voz.dominio.RepositorioDeChamadas;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementação transacional separada de {@link CorteDeVoz}: usa exclusivamente o escritor de V2
 * para chamada/ocupação, cancela intenções somente depois do lote e reúne eventos em {@code V}.
 */
@Service
class CorteDeVozJpa implements CorteDeVoz {

  private final RepositorioDeChamadas repositorio;
  private final ColetaDeCortesDaTransacao coleta;
  private final CoordenacaoDeAvisos avisos;
  private final CanalDeEventos canal;

  CorteDeVozJpa(
      RepositorioDeChamadas repositorio,
      ColetaDeCortesDaTransacao coleta,
      CoordenacaoDeAvisos avisos,
      CanalDeEventos canal) {
    this.repositorio = Objects.requireNonNull(repositorio);
    this.coleta = Objects.requireNonNull(coleta);
    this.avisos = Objects.requireNonNull(avisos);
    this.canal = Objects.requireNonNull(canal);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int encerrarContextoJaAutorizado(ContextoDeVoz contexto) {
    Objects.requireNonNull(contexto, "contexto");
    if (coleta.enfileirarContexto(contexto)) {
      return 0;
    }
    return executarDrenagem(Set.of(contexto), Set.of());
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int encerrarDaContaJaAutorizada(ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    if (coleta.enfileirarConta(conta)) {
      return 0;
    }
    return executarDrenagem(Set.of(), Set.of(conta));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void reunirNaTransacao() {
    coleta.reunir();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void drenarNaTransacao() {
    coleta.drenar(this::executarDrenagem);
  }

  private int executarDrenagem(Set<ContextoDeVoz> contextos, Set<ContaId> contas) {
    List<Chamada> fechadas = repositorio.encerrarLoteJaAutorizado(contextos, contas);
    if (fechadas.isEmpty()) {
      return 0;
    }
    canal.reunirNaTransacao();
    for (Chamada fechada : fechadas) {
      avisos.descartarChamadas(fechada.id());
    }
    for (Chamada fechada : fechadas) {
      Evento evento =
          new Evento("voz.chamada", new ReferenciaDaChamada(fechada.id(), fechada.versao()));
      canal.publicar(
          List.of(
              new Envio(fechada.participantes().par().menor(), evento),
              new Envio(fechada.participantes().par().maior(), evento)));
    }
    return fechadas.size();
  }

  private record ReferenciaDaChamada(UUID chamadaId, long versao) {}
}
