package bipotheking.net.duora.push.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.IdiomaDaConta;
import bipotheking.net.duora.notificacao.AdiarMensagemDaOutbox;
import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.ResultadoDaTentativa;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.SituacaoDoClaim;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.SituacaoDoDespacho;
import bipotheking.net.duora.notificacao.ProcessadorDeOutbox;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.push.ConteudoDePush;
import bipotheking.net.duora.push.EnvioDePush;
import bipotheking.net.duora.push.InscricoesDePush;
import bipotheking.net.duora.push.ResultadoDoEnvio;
import bipotheking.net.duora.push.TipoDePush;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Claim e autorização confirmam antes da rede; a rede não herda transação ou trava do banco. */
@Component
public class ManipuladorDeAvisoDeConversa implements ProcessadorDeOutbox<AvisoDeConversa.Carga> {
  private final CoordenacaoDeAvisos coordenacao;
  private final InscricoesDePush inscricoes;
  private final EnvioDePush envio;
  private final IdiomaDaConta idiomas;

  public ManipuladorDeAvisoDeConversa(
      CoordenacaoDeAvisos coordenacao,
      InscricoesDePush inscricoes,
      EnvioDePush envio,
      IdiomaDaConta idiomas) {
    this.coordenacao = coordenacao;
    this.inscricoes = inscricoes;
    this.envio = envio;
    this.idiomas = idiomas;
  }

  @Override
  public String tipo() {
    return AvisoDeConversa.TIPO;
  }

  @Override
  public Class<AvisoDeConversa.Carga> tipoDaCarga() {
    return AvisoDeConversa.Carga.class;
  }

  @Override
  public void processar(AvisoDeConversa.Carga carga, UUID mensagemDaOutbox) {
    if (TransactionSynchronizationManager.isActualTransactionActive())
      throw new IllegalStateException("Aviso de conversa não envia dentro de transação");
    UUID id = carga.intencaoId();
    var claim = coordenacao.reivindicar(id);
    if (claim.situacao() == SituacaoDoClaim.TERMINAL) return;
    if (claim.situacao() == SituacaoDoClaim.OCUPADO)
      throw new AdiarMensagemDaOutbox(coordenacao.agora().plusSeconds(30));
    var reserva = claim.reserva().orElseThrow();
    var contexto = coordenacao.contexto(id);
    if (contexto.isEmpty()) return;
    ContaId destinatario = new ContaId(contexto.get().destino());
    var destinos = inscricoes.daConta(destinatario);
    Idioma idioma = idiomas.de(destinatario);
    var despacho = coordenacao.autorizarDespacho(id, reserva.token());
    if (despacho.situacao() == SituacaoDoDespacho.TERMINAL) {
      adiarSeAindaPendente(id);
      return;
    }
    if (despacho.situacao() == SituacaoDoDespacho.AGUARDAR)
      throw new AdiarMensagemDaOutbox(despacho.tentarApos().orElseThrow());
    UUID tentativa = despacho.tentativaId().orElseThrow();
    TipoDePush tipo =
        switch (contexto.get().tipo()) {
          case MENSAGEM -> TipoDePush.MENSAGEM;
          case LEMBRETE -> TipoDePush.LEMBRETE;
          case CHAMADA -> TipoDePush.CHAMADA;
        };
    ConteudoDePush conteudo = new ConteudoDePush(tipo, contexto.get().conexaoId(), idioma);
    boolean falhou = false;
    try {
      for (var destino : destinos) {
        // Inscrição pode ter mudado de dono depois do claim. A consulta não guarda credencial
        // antiga.
        var atual =
            inscricoes
                .porId(destino.id())
                .filter(i -> i.conta().valor().equals(contexto.get().destino()));
        if (atual.isEmpty()) continue;
        if (!coordenacao.permissaoVigente(id, reserva.token(), tentativa)) {
          falhou = true;
          break;
        }
        ResultadoDoEnvio resultado = envio.enviar(atual.get(), conteudo);
        if (resultado == ResultadoDoEnvio.EXPIRADA) inscricoes.apagar(atual.get().id());
        else if (resultado == ResultadoDoEnvio.FALHOU) falhou = true;
      }
    } catch (RuntimeException erro) {
      if (!coordenacao.concluirTentativa(
          id, reserva.token(), tentativa, ResultadoDaTentativa.INCERTO)) {
        adiarSeAindaPendente(id);
        return;
      }
      throw new IllegalStateException("Tentativa de aviso sem resultado confirmado");
    }
    // O transporte legado mistura recusa e timeout/IO em FALHOU; não confirma o desfecho.
    boolean concluida =
        coordenacao.concluirTentativa(
            id,
            reserva.token(),
            tentativa,
            falhou ? ResultadoDaTentativa.INCERTO : ResultadoDaTentativa.ENTREGUE);
    if (!concluida) {
      adiarSeAindaPendente(id);
      return;
    }
    if (falhou) throw new IllegalStateException("Tentativa de aviso não entregue");
  }

  private void adiarSeAindaPendente(UUID id) {
    // Perder o lease não autoriza o worker antigo a concluir a fila do novo proprietário.
    // Ausência/cancelamento permanecem terminais: jamais recriar intenção ou carga.
    if (coordenacao.contexto(id).isPresent())
      throw new AdiarMensagemDaOutbox(coordenacao.agora().plusSeconds(30));
  }
}
