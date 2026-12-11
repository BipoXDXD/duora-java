package bipotheking.net.duora.e2e;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** Página e sonda Playwright do painel de voz 1:1 sem nenhum gancho no código de produção. */
final class VozPagina {

  private final Page page;

  VozPagina(TerracoPagina pagina) {
    this.page = pagina.page();
  }

  record AmostraDeEstatisticas(long packetsReceived, long bytesReceived, double totalAudioEnergy) {}

  record EstatisticasDeVoz(
      @Nullable String selectedPairId,
      @Nullable String localType,
      @Nullable String remoteType,
      AmostraDeEstatisticas primeira,
      AmostraDeEstatisticas segunda) {}

  static Consumer<Page> sondas(boolean forcarRelay, boolean bloquearAutoplayUmaVez) {
    return sondas(forcarRelay, bloquearAutoplayUmaVez, false);
  }

  static Consumer<Page> sondas(
      boolean forcarRelay, boolean bloquearAutoplayUmaVez, boolean negarPrimeiroMicrofone) {
    String script =
        """
        (() => {
          const forcarRelay = %s;
          const bloquearAutoplayUmaVez = %s;
          const negarPrimeiroMicrofone = %s;
          const estado = {
            pcs: [],
            audios: [],
            autoplayBloqueado: false,
            micNegadoUmaVez: false,
            ultimoErroGum: null,
            sinais: [],
          };
          window.__duoraVozSonda = estado;

          const PcOriginal = window.RTCPeerConnection;
          if (typeof PcOriginal === "function") {
            window.RTCPeerConnection = class extends PcOriginal {
              constructor(config, ...resto) {
                const efetiva = forcarRelay
                  ? Object.assign({}, config || {}, { iceTransportPolicy: "relay" })
                  : config;
                super(efetiva, ...resto);
                estado.pcs.push(this);
              }
            };
          }

          const FonteOriginal = window.EventSource;
          if (typeof FonteOriginal === "function") {
            window.EventSource = class extends FonteOriginal {
              constructor(...args) {
                super(...args);
                this.addEventListener("voz.sinal", (evento) => estado.sinais.push(evento.data));
              }
            };
          }

          const AudioOriginal = window.Audio;
          if (typeof AudioOriginal === "function") {
            window.Audio = class extends AudioOriginal {
              constructor(...args) {
                const el = new AudioOriginal(...args);
                estado.audios.push(el);
                if (bloquearAutoplayUmaVez) {
                  const playOriginal = el.play.bind(el);
                  el.play = (...p) => {
                    if (!estado.autoplayBloqueado && el.srcObject !== null) {
                      estado.autoplayBloqueado = true;
                      return Promise.reject(new DOMException("Autoplay bloqueado na jornada", "NotAllowedError"));
                    }
                    return playOriginal(...p);
                  };
                }
                return el;
              }
            };
          }

          if (navigator.mediaDevices && typeof navigator.mediaDevices.getUserMedia === "function") {
            const gumOriginal = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
            navigator.mediaDevices.getUserMedia = (constraints) => {
              if (negarPrimeiroMicrofone && !estado.micNegadoUmaVez) {
                estado.micNegadoUmaVez = true;
                return Promise.reject(new DOMException("Permissão negada na jornada", "NotAllowedError"));
              }
              return gumOriginal(constraints).catch((err) => {
                estado.ultimoErroGum = (err?.name || "err") + ":" + (err?.message || String(err));
                throw err;
              });
            };
          }

          window.__duoraVozAmostra = async () => {
            const abertos = estado.pcs.filter((pc) => pc.connectionState !== "closed");
            const pc = abertos.length > 0 ? abertos[abertos.length - 1] : estado.pcs[estado.pcs.length - 1];
            if (!pc) {
              return { selectedPairId: null, localType: null, remoteType: null, packetsReceived: 0, bytesReceived: 0, totalAudioEnergy: 0 };
            }
            const stats = await pc.getStats();
            let selectedPairId = null;
            for (const item of stats.values()) {
              if (item.type === "transport" && item.selectedCandidatePairId) {
                selectedPairId = item.selectedCandidatePairId;
                break;
              }
            }
            let par = selectedPairId ? stats.get(selectedPairId) : null;
            if (!par) {
              for (const item of stats.values()) {
                if (item.type === "candidate-pair" && (item.selected || (item.nominated && item.state === "succeeded"))) {
                  par = item;
                  selectedPairId = item.id;
                  break;
                }
              }
            }
            const localCand = par && par.localCandidateId ? stats.get(par.localCandidateId) : null;
            const remoteCand = par && par.remoteCandidateId ? stats.get(par.remoteCandidateId) : null;
            let packetsReceived = 0;
            let bytesReceived = 0;
            let totalAudioEnergy = 0;
            for (const item of stats.values()) {
              if (item.type === "inbound-rtp" && (item.kind === "audio" || item.mediaType === "audio")) {
                packetsReceived += Number(item.packetsReceived || 0);
                bytesReceived += Number(item.bytesReceived || 0);
                totalAudioEnergy += Number(item.totalAudioEnergy || 0);
              }
            }
            return {
              selectedPairId,
              localType: localCand ? localCand.candidateType : null,
              remoteType: remoteCand ? remoteCand.candidateType : null,
              relayProtocol: (localCand && localCand.relayProtocol) || (remoteCand && remoteCand.relayProtocol) || null,
              packetsReceived,
              bytesReceived,
              totalAudioEnergy,
            };
          };
        })();
        """
            .formatted(forcarRelay, bloquearAutoplayUmaVez, negarPrimeiroMicrofone);
    return page -> page.addInitScript(script);
  }

  Page page() {
    return page;
  }

  Locator secaoVoz() {
    return page.getByRole(
        AriaRole.REGION, new Page.GetByRoleOptions().setName("Voz").setExact(true));
  }

  Locator chamadaRecebida() {
    return page.getByRole(
        AriaRole.COMPLEMENTARY,
        new Page.GetByRoleOptions().setName("Chamada recebida").setExact(true));
  }

  Locator botao(String nome) {
    return secaoVoz()
        .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(nome).setExact(true));
  }

  Locator status(String texto) {
    return secaoVoz().getByText(texto, new Locator.GetByTextOptions().setExact(true));
  }

  /**
   * Espera o áudio ter por onde passar, e não só a troca de descrições: se a primeira tentativa
   * cai, a retomada desliga o microfone, e quem o ligou antes da conexão ficaria mudo.
   */
  void aguardarTransporte() {
    page.waitForFunction(
        "() => (window.__duoraVozSonda?.pcs ?? []).some((p) => p.connectionState === 'connected')",
        null,
        new Page.WaitForFunctionOptions().setTimeout(30_000));
  }

  EstatisticasDeVoz estatisticas() {
    return estatisticas(Duration.ofMillis(1200));
  }

  EstatisticasDeVoz estatisticas(Duration intervalo) {
    Snapshot primeira = lerSnapshot();
    try {
      Thread.sleep(intervalo);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Espera entre amostras interrompida", e);
    }
    Snapshot segunda = lerSnapshot();
    return new EstatisticasDeVoz(
        segunda.selectedPairId() != null ? segunda.selectedPairId() : primeira.selectedPairId(),
        segunda.localType() != null ? segunda.localType() : primeira.localType(),
        segunda.remoteType() != null ? segunda.remoteType() : primeira.remoteType(),
        new AmostraDeEstatisticas(
            primeira.packetsReceived(), primeira.bytesReceived(), primeira.totalAudioEnergy()),
        new AmostraDeEstatisticas(
            segunda.packetsReceived(), segunda.bytesReceived(), segunda.totalAudioEnergy()));
  }

  @Nullable String protocoloRelay() {
    @SuppressWarnings("unchecked")
    Map<String, Object> mapa =
        (Map<String, Object>)
            Objects.requireNonNull(page.evaluate("() => window.__duoraVozAmostra()"));
    return (String) mapa.get("relayProtocol");
  }

  /** O JSON de cada {@code voz.sinal} que chegou a esta página, na ordem. */
  @SuppressWarnings("unchecked")
  List<String> sinaisRecebidos() {
    return (List<String>)
        Objects.requireNonNull(page.evaluate("() => window.__duoraVozSonda.sinais"));
  }

  boolean audioLocalSilenciado() {
    Object resultado =
        page.evaluate(
            """
            () => {
              // A retomada cria outro elemento; o da conexão que caiu fica sem fluxo.
              const audios = (window.__duoraVozSonda?.audios ?? []).filter((a) => a.srcObject !== null);
              return audios.length > 0 && audios.every((a) => a.muted === true);
            }
            """);
    return Boolean.TRUE.equals(resultado);
  }

  boolean todasConexoesFechadas() {
    Object resultado =
        page.evaluate(
            """
            () => {
              const pcs = window.__duoraVozSonda ? window.__duoraVozSonda.pcs : [];
              return pcs.every((pc) => pc.connectionState === "closed");
            }
            """);
    return Boolean.TRUE.equals(resultado);
  }

  @SuppressWarnings("unchecked")
  private Snapshot lerSnapshot() {
    Map<String, Object> mapa =
        (Map<String, Object>)
            Objects.requireNonNull(page.evaluate("() => window.__duoraVozAmostra()"));
    return new Snapshot(
        (String) mapa.get("selectedPairId"),
        (String) mapa.get("localType"),
        (String) mapa.get("remoteType"),
        ((Number) mapa.get("packetsReceived")).longValue(),
        ((Number) mapa.get("bytesReceived")).longValue(),
        ((Number) mapa.get("totalAudioEnergy")).doubleValue());
  }

  private record Snapshot(
      @Nullable String selectedPairId,
      @Nullable String localType,
      @Nullable String remoteType,
      long packetsReceived,
      long bytesReceived,
      double totalAudioEnergy) {}
}
