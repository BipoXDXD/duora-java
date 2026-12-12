package bipotheking.net.duora.push.infra;

import bipotheking.net.duora.conta.IdiomaDaConta;
import bipotheking.net.duora.notificacao.ProcessadorDeOutbox;
import bipotheking.net.duora.push.CargaDePush;
import bipotheking.net.duora.push.ConteudoDePush;
import bipotheking.net.duora.push.EnvioDePush;
import bipotheking.net.duora.push.InscricaoDePush;
import bipotheking.net.duora.push.InscricoesDePush;
import bipotheking.net.duora.push.ResultadoDoEnvio;
import bipotheking.net.duora.push.TipoDePush;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Entrega os avisos de push da outbox. O aviso com mais de 1 hora, ou que sairia entre 22h e 8h
 * (horário de Brasília), é descartado sem envio: "alguém compatível está esperando" não vale mais.
 * A inscrição que sumiu não recebe nada; a que o serviço diz expirada é apagada; a falha lança, e a
 * outbox tenta de novo com backoff (até o aviso passar de 1 hora). Logs citam só ids.
 */
@Component
class ProcessadorDePush implements ProcessadorDeOutbox<CargaDePush> {

  private static final Logger LOG = LoggerFactory.getLogger(ProcessadorDePush.class);

  static final Duration VALIDADE = Duration.ofHours(1);
  static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  static final LocalTime INICIO_DO_SILENCIO = LocalTime.of(22, 0);
  static final LocalTime FIM_DO_SILENCIO = LocalTime.of(8, 0);

  private final InscricoesDePush inscricoes;
  private final EnvioDePush envio;
  private final Clock relogio;
  private final IdiomaDaConta idiomas;

  ProcessadorDePush(
      InscricoesDePush inscricoes, EnvioDePush envio, Clock relogio, IdiomaDaConta idiomas) {
    this.inscricoes = inscricoes;
    this.envio = envio;
    this.relogio = relogio;
    this.idiomas = idiomas;
  }

  @Override
  public String tipo() {
    return CargaDePush.TIPO_NA_OUTBOX;
  }

  @Override
  public Class<CargaDePush> tipoDaCarga() {
    return CargaDePush.class;
  }

  @Override
  public void processar(CargaDePush carga, UUID idDaMensagem) {
    Instant agora = relogio.instant();
    if (agora.isAfter(carga.criadoEm().plus(VALIDADE)) || silencio(agora)) {
      LOG.debug("Aviso de push {} descartado: vencido ou fora de hora", idDaMensagem);
      return;
    }
    Optional<TipoDePush> tipo =
        Arrays.stream(TipoDePush.values()).filter(t -> t.valor().equals(carga.tipo())).findFirst();
    if (tipo.isEmpty()) {
      LOG.warn("Aviso de push {} com tipo desconhecido descartado", idDaMensagem);
      return;
    }
    Optional<InscricaoDePush> inscricao = inscricoes.porId(carga.inscricaoId());
    if (inscricao.isEmpty()) {
      return;
    }
    ConteudoDePush conteudo =
        new ConteudoDePush(tipo.get(), Optional.empty(), idiomas.de(inscricao.get().conta()));
    ResultadoDoEnvio resultado = envio.enviar(inscricao.get(), conteudo);
    switch (resultado) {
      case ENTREGUE -> {}
      case EXPIRADA -> {
        inscricoes.apagar(carga.inscricaoId());
        LOG.info("Inscrição de push {} expirada e apagada", carga.inscricaoId());
      }
      case FALHOU -> throw new PushNaoEntregue(carga.inscricaoId());
    }
  }

  private static boolean silencio(Instant agora) {
    LocalTime hora = agora.atZone(FUSO).toLocalTime();
    return !hora.isBefore(INICIO_DO_SILENCIO) || hora.isBefore(FIM_DO_SILENCIO);
  }

  /** A mensagem vai para {@code outbox.ultimo_erro}: só o id da inscrição, nunca o endpoint. */
  static final class PushNaoEntregue extends RuntimeException {

    private static final long serialVersionUID = 1L;

    PushNaoEntregue(UUID inscricao) {
      super("Push para a inscrição " + inscricao + " não entregue");
    }
  }
}
