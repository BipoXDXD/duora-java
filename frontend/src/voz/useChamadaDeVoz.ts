import { type RefObject, useCallback, useEffect, useRef, useState } from "react";
import { ErroHttp } from "../api/http";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";
import {
  abrirChamada,
  analisarReferenciaDaChamada,
  analisarSinalRecebido,
  atualizarMicrofone,
  executarAcaoDaChamada,
  obterChamadaAtual,
  obterChamadaPorId,
  obterCredenciaisTurn,
  retomarChamada,
  sinalizarChamada,
} from "./api";
import { criarClipeDeVoz, type ClipeDeVoz, type ClipeDeVozControlavel } from "./clipe/ClipeDeVoz";
import { criarConexaoDeVoz } from "./ConexaoDeVoz";
import type { ConexaoDeVoz, ContextoDeVoz, SinalDeVoz, VisaoDaChamada } from "./tipos";

const TEMPO_NEGOCIACAO_MS = 15_000;
const BASE_BACKOFF_MS = 2_000;
const MAX_RETOMADAS = 3;
const ESPERA_DO_EDUCADO_MS = 3_000;
const TOLERANCIA_DE_QUEDA_MS = 5_000;
const CONEXAO_ESTAVEL_MS = 10_000;
const ESPERA_SEM_REDE_MS = { piso: 500, teto: 4_000 };
const LIMITE_SEM_REDE_MS = 60_000;
const MAX_SINAIS_GUARDADOS = 64;
const BATIMENTO_MS = 10_000;

export const TEXTO_MIC_DESLIGADO = "Seu microfone está desligado.";
export const TEXTO_MIC_NEGADO = "O navegador não liberou o microfone. Você continua ouvindo.";
export const TEXTO_FALHA_CONEXAO = "Não deu para conectar a voz.";
export const TEXTO_VOZ_FORA_DO_AR = "A voz está fora do ar agora. Vocês podem continuar pelo chat.";
export const TEXTO_VOZ_VOLTOU = "A voz voltou. Ligue o microfone de novo para falar.";
export const TEXTO_VOZ_INDISPONIVEL = "A voz não está disponível neste navegador.";

export type SituacaoDaVoz = "conectando" | "conectada" | "reconectando" | "indisponivel" | "falhou";
export type FimDaChamada = "encerrada" | "nao-atendida";

export interface OpcoesUseChamadaDeVoz {
  canalEventos?: Canal;
  aleatorio?: () => number;
  aoOuvir?: () => Promise<void>;
  aoMudarFluxoRemoto?: (fluxo: MediaStream | null) => void;
  aoEncerrarOuRevogar?: () => void;
}

export interface EstadoChamadaDeVoz {
  visao: VisaoDaChamada | null;
  suportada: boolean;
  situacao: SituacaoDaVoz | null;
  fim: FimDaChamada | null;
  ocupado: boolean;
  meuMicrofoneLigado: boolean;
  outroSilenciado: boolean;
  reproducaoBloqueada: boolean;
  audioSuspenso: boolean;
  clipe: ClipeDeVoz | null;
  erro: string | null;
  aviso: string | null;
  fluxoRemoto: MediaStream | null;
  iniciar: () => Promise<void>;
  aceitar: () => Promise<void>;
  recusar: () => Promise<void>;
  encerrar: () => Promise<void>;
  cortarLocalmente: () => void;
  retomarAqui: () => Promise<void>;
  tentarDeNovo: () => Promise<void>;
  ligarMicrofone: () => Promise<void>;
  desligarMicrofone: () => Promise<void>;
  ouvirAudio: () => Promise<void>;
  alternarSilenciarOutro: () => void;
}

function temWebRtc(): boolean {
  return typeof RTCPeerConnection !== "undefined";
}

function estadoTerminal(estado: VisaoDaChamada["estado"]): boolean {
  return estado === "ENCERRADA" || estado === "RECUSADA" || estado === "EXPIRADA";
}

function temStatus(falha: unknown, status: number): falha is ErroHttp {
  return falha instanceof ErroHttp && falha.status === status;
}

type Timer = RefObject<ReturnType<typeof setTimeout> | null>;

function pararTimer(timer: Timer): void {
  if (timer.current !== null) {
    clearTimeout(timer.current);
    timer.current = null;
  }
}

interface Tentativa {
  chamadaId: string;
  negociacao: number;
}

interface EstadoPorContexto<T> {
  chave: string;
  valor: T;
}

export function useChamadaDeVoz(contexto: ContextoDeVoz, opcoes: OpcoesUseChamadaDeVoz = {}): EstadoChamadaDeVoz {
  const canalEventos = opcoes.canalEventos ?? canal;
  const aleatorio = opcoes.aleatorio ?? Math.random;
  const suportada = temWebRtc();
  const chaveContexto = `${contexto.tipo}:${contexto.id}`;

  const [visaoEstado, definirVisaoEstado] = useState<EstadoPorContexto<VisaoDaChamada | null>>({
    chave: chaveContexto,
    valor: null,
  });
  const [situacao, definirSituacao] = useState<SituacaoDaVoz | null>(null);
  const [fimEstado, definirFimEstado] = useState<EstadoPorContexto<FimDaChamada | null>>({
    chave: chaveContexto,
    valor: null,
  });
  const [ocupado, definirOcupado] = useState(false);
  const [meuMicrofoneLigado, definirMeuMicrofoneLigado] = useState(false);
  const [outroSilenciado, definirOutroSilenciado] = useState(false);
  const [reproducaoBloqueada, definirReproducaoBloqueada] = useState(false);
  const [audioSuspenso, definirAudioSuspenso] = useState(false);
  const [clipeAtivo, definirClipeAtivo] = useState<ClipeDeVoz | null>(null);
  const [erroEstado, definirErroEstado] = useState<EstadoPorContexto<string | null>>({
    chave: chaveContexto,
    valor: null,
  });
  const [avisoEstado, definirAvisoEstado] = useState<EstadoPorContexto<string | null>>({
    chave: chaveContexto,
    valor: null,
  });
  const [fluxoRemoto, definirFluxoRemoto] = useState<MediaStream | null>(null);

  const visao = visaoEstado.chave === chaveContexto ? visaoEstado.valor : null;
  const fim = fimEstado.chave === chaveContexto ? fimEstado.valor : null;
  const erro = erroEstado.chave === chaveContexto ? erroEstado.valor : null;
  const aviso = avisoEstado.chave === chaveContexto ? avisoEstado.valor : null;

  const definirVisao = useCallback(
    (valor: VisaoDaChamada | null) => {
      definirVisaoEstado({ chave: chaveContexto, valor });
    },
    [chaveContexto],
  );
  const definirFim = useCallback(
    (valor: FimDaChamada | null) => {
      definirFimEstado({ chave: chaveContexto, valor });
    },
    [chaveContexto],
  );
  const definirErro = useCallback(
    (valor: string | null) => {
      definirErroEstado({ chave: chaveContexto, valor });
    },
    [chaveContexto],
  );
  const definirAviso = useCallback(
    (valor: string | null) => {
      definirAvisoEstado({ chave: chaveContexto, valor });
    },
    [chaveContexto],
  );

  const geracaoRef = useRef(0);
  const controladorRef = useRef<AbortController | null>(null);
  const visaoRef = useRef<VisaoDaChamada | null>(null);
  const conexaoRef = useRef<ConexaoDeVoz | null>(null);
  const clipeRef = useRef<ClipeDeVozControlavel | null>(null);
  /** A negociação em curso; trocar ou anular este objeto invalida os callbacks da anterior. */
  const tentativaRef = useRef<Tentativa | null>(null);
  /** A última negociação iniciada: continua aqui depois de falhar, para a mesma visão não a reabrir. */
  const negociacaoIniciadaRef = useRef<Tentativa | null>(null);
  /** A chamada que a pessoa desligou aqui: uma resposta atrasada não a traz de volta. */
  const chamadaDesligadaRef = useRef<string | null>(null);
  const retomadaPendenteRef = useRef<object | null>(null);
  const retomadasIniciadasRef = useRef(0);
  const jaConectouRef = useRef(false);
  const microfoneLigadoRef = useRef(false);
  const microfoneCortadoRef = useRef(false);
  const sinaisPendentesRef = useRef<SinalDeVoz[]>([]);
  /** Sinais de uma negociação que o outro lado já abriu e cuja visão ainda não chegou aqui. */
  const sinaisAdiantadosRef = useRef<{ negociacao: number; sinais: SinalDeVoz[] } | null>(null);
  const proximaTentativaRef = useRef<(() => void) | null>(null);
  const semRedeRef = useRef<{ desde: number; falhas: number } | null>(null);
  const timerNegociacaoRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const timerBackoffRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const timerQuedaRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const timerEstavelRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const timerBatimentoRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const outroSilenciadoRef = useRef(false);

  const opcoesRef = useRef(opcoes);
  const aleatorioRef = useRef(aleatorio);
  const tratarFalhaRef = useRef<(falha: unknown) => void>(() => undefined);

  const limparTimersNegociacao = useCallback(() => {
    retomadaPendenteRef.current = null;
    proximaTentativaRef.current = null;
    pararTimer(timerNegociacaoRef);
    pararTimer(timerBackoffRef);
    pararTimer(timerQuedaRef);
    pararTimer(timerEstavelRef);
  }, []);

  const limparTodosTimers = useCallback(() => {
    limparTimersNegociacao();
    if (timerBatimentoRef.current !== null) {
      clearInterval(timerBatimentoRef.current);
      timerBatimentoRef.current = null;
    }
  }, [limparTimersNegociacao]);

  const descartarClipe = useCallback(() => {
    const atual = clipeRef.current;
    clipeRef.current = null;
    atual?.descartar();
    definirClipeAtivo(null);
    definirAudioSuspenso(false);
  }, []);

  const fecharTransporte = useCallback(() => {
    const anterior = conexaoRef.current;
    conexaoRef.current = null;
    tentativaRef.current = null;
    sinaisPendentesRef.current = [];
    anterior?.fechar();
    descartarClipe();
    microfoneCortadoRef.current ||= microfoneLigadoRef.current;
    microfoneLigadoRef.current = false;
    definirSituacao(null);
    definirMeuMicrofoneLigado(false);
    definirReproducaoBloqueada(false);
    definirFluxoRemoto(null);
    opcoesRef.current.aoMudarFluxoRemoto?.(null);
  }, [descartarClipe]);

  const esquecerQueda = useCallback(() => {
    retomadasIniciadasRef.current = 0;
    jaConectouRef.current = false;
    microfoneCortadoRef.current = false;
    sinaisAdiantadosRef.current = null;
    semRedeRef.current = null;
  }, []);

  const encerrarLocalmente = useCallback(
    (motivo: FimDaChamada | null) => {
      geracaoRef.current += 1;
      controladorRef.current?.abort();
      controladorRef.current = new AbortController();
      limparTodosTimers();
      fecharTransporte();
      esquecerQueda();
      negociacaoIniciadaRef.current = null;
      const haviaChamada = visaoRef.current !== null;
      visaoRef.current = null;
      definirOcupado(false);
      definirVisao(null);
      definirAviso(null);
      definirFim(haviaChamada ? motivo : null);
      if (haviaChamada) {
        opcoesRef.current.aoEncerrarOuRevogar?.();
      }
    },
    [definirAviso, definirFim, definirVisao, esquecerQueda, fecharTransporte, limparTodosTimers],
  );

  /** O servidor não diz por que a chamada sumiu: um toque que some não foi atendido. */
  const encerrarInexistente = useCallback(() => {
    encerrarLocalmente(visaoRef.current?.estado === "TOCANDO" ? "nao-atendida" : "encerrada");
  }, [encerrarLocalmente]);

  const ligarClipeAoFluxo = useCallback((fluxo: MediaStream, genAtivo: number) => {
    if (clipeRef.current === null) {
      const novoClipe = criarClipeDeVoz({
        aoSuspender: (suspenso) => {
          if (geracaoRef.current === genAtivo && clipeRef.current === novoClipe) {
            definirAudioSuspenso(suspenso);
          }
        },
      });
      clipeRef.current = novoClipe;
      definirClipeAtivo(novoClipe);
    }
    const alvoClipe = clipeRef.current;
    void alvoClipe.ligar(fluxo);
  }, []);

  const mostrarAndamento = useCallback(() => {
    definirSituacao(jaConectouRef.current ? "reconectando" : "conectando");
  }, []);

  const iniciarNegociacao = useCallback(
    (alvo: VisaoDaChamada) => {
      if (!temWebRtc()) {
        definirErro(TEXTO_VOZ_INDISPONIVEL);
        return;
      }
      const genAtivo = geracaoRef.current;
      const controlador = controladorRef.current;
      if (controlador === null) return;

      limparTimersNegociacao();
      fecharTransporte();

      definirErro(null);
      definirAviso(null);
      mostrarAndamento();

      const tentativa: Tentativa = { chamadaId: alvo.chamadaId, negociacao: alvo.negociacao };
      tentativaRef.current = tentativa;
      negociacaoIniciadaRef.current = tentativa;
      const adiantados = sinaisAdiantadosRef.current;
      if (adiantados !== null && adiantados.negociacao <= alvo.negociacao) {
        sinaisPendentesRef.current = adiantados.negociacao === alvo.negociacao ? adiantados.sinais : [];
        sinaisAdiantadosRef.current = null;
      }
      const vigente = () => tentativaRef.current === tentativa;
      const falhar = (falha: unknown) => {
        if (vigente()) tratarFalhaRef.current(falha);
      };

      let conectou = false;
      const aoConectar = () => {
        pararTimer(timerNegociacaoRef);
        pararTimer(timerQuedaRef);
        conectou = true;
        jaConectouRef.current = true;
        definirSituacao("conectada");
        definirErro(null);
        if (microfoneCortadoRef.current) {
          definirAviso(TEXTO_VOZ_VOLTOU);
        }
        timerEstavelRef.current ??= setTimeout(() => {
          timerEstavelRef.current = null;
          retomadasIniciadasRef.current = 0;
        }, CONEXAO_ESTAVEL_MS);
      };
      const aoOscilar = () => {
        pararTimer(timerEstavelRef);
        definirSituacao("reconectando");
        timerQuedaRef.current ??= setTimeout(() => {
          timerQuedaRef.current = null;
          falhar(null);
        }, TOLERANCIA_DE_QUEDA_MS);
      };

      timerNegociacaoRef.current = setTimeout(() => {
        timerNegociacaoRef.current = null;
        falhar(null);
      }, TEMPO_NEGOCIACAO_MS);

      void criarConexaoDeVoz(alvo, {
        obterCredenciais: () => obterCredenciaisTurn(alvo.chamadaId, alvo.negociacao, controlador.signal),
        enviarSinal: (sinal) => sinalizarChamada(alvo.chamadaId, alvo.negociacao, sinal, controlador.signal),
        aoMudarAudioRemoto: (fluxo) => {
          if (!vigente()) return;
          definirFluxoRemoto(fluxo);
          ligarClipeAoFluxo(fluxo, genAtivo);
          opcoesRef.current.aoMudarFluxoRemoto?.(fluxo);
        },
        aoBloquearReproducao: (bloqueado) => {
          if (!vigente()) return;
          definirReproducaoBloqueada(bloqueado);
        },
        aoOuvir: async () => {
          await Promise.allSettled([
            clipeRef.current?.resumir() ?? Promise.resolve(),
            opcoesRef.current.aoOuvir?.() ?? Promise.resolve(),
          ]);
        },
        aoMudarEstadoConexao: (estadoPc) => {
          if (!vigente()) return;
          if (estadoPc === "connected") {
            aoConectar();
          } else if (estadoPc === "disconnected" && conectou) {
            aoOscilar();
          } else if (estadoPc === "failed") {
            falhar(null);
          }
        },
      })
        .then((criada) => {
          if (!vigente()) {
            criada.fechar();
            return;
          }
          conexaoRef.current = criada;
          if (outroSilenciadoRef.current) {
            criada.silenciarOutro(true);
          }
          const pendentes = sinaisPendentesRef.current;
          sinaisPendentesRef.current = [];
          for (const sinal of pendentes) {
            void criada.receberSinal(sinal).catch(() => undefined);
          }
        })
        .catch(falhar);
    },
    [definirAviso, definirErro, fecharTransporte, ligarClipeAoFluxo, limparTimersNegociacao, mostrarAndamento],
  );

  const aplicarVisao = useCallback(
    (novaVisao: VisaoDaChamada, genAtivo: number) => {
      if (geracaoRef.current !== genAtivo) return;
      if (novaVisao.contexto.tipo !== contexto.tipo || novaVisao.contexto.id !== contexto.id) {
        return;
      }
      if (novaVisao.chamadaId === chamadaDesligadaRef.current) return;
      const anterior = visaoRef.current;
      const daMesmaChamada = anterior?.chamadaId === novaVisao.chamadaId;
      if (estadoTerminal(novaVisao.estado)) {
        if (daMesmaChamada) {
          encerrarLocalmente(novaVisao.estado === "ENCERRADA" ? "encerrada" : "nao-atendida");
        }
        return;
      }
      // Respostas chegam fora de ordem quando os dois lados retomam juntos.
      if (daMesmaChamada && novaVisao.versao < anterior.versao) return;

      visaoRef.current = novaVisao;
      definirVisao(novaVisao);
      definirFim(null);

      const participo = novaVisao.estado === "ATIVA" && novaVisao.participacao === "PROPRIA";
      if (!daMesmaChamada || !participo) {
        limparTimersNegociacao();
        fecharTransporte();
        esquecerQueda();
        negociacaoIniciadaRef.current = null;
      }
      if (participo && negociacaoIniciadaRef.current?.negociacao !== novaVisao.negociacao) {
        semRedeRef.current = null;
        iniciarNegociacao(novaVisao);
      }
    },
    [
      contexto.id,
      contexto.tipo,
      definirFim,
      definirVisao,
      encerrarLocalmente,
      esquecerQueda,
      fecharTransporte,
      iniciarNegociacao,
      limparTimersNegociacao,
    ],
  );

  const pedirRetomada = useCallback(
    async (chamadaId: string, automatica: boolean) => {
      const genAtivo = geracaoRef.current;
      const controlador = controladorRef.current;
      if (controlador === null) return;
      const pedido = {};
      retomadaPendenteRef.current = pedido;
      const falhar = (falha: unknown) => {
        // A retomada do outro lado pode ter chegado antes: a falha desta já não importa.
        if (retomadaPendenteRef.current !== pedido) return;
        limparTimersNegociacao();
        if (temStatus(falha, 404)) {
          encerrarInexistente();
        } else if (automatica || temStatus(falha, 0) || temStatus(falha, 503) || temStatus(falha, 429)) {
          // Sem resposta do servidor, nada foi renegociado: a retomada não conta.
          if (automatica && temStatus(falha, 0)) retomadasIniciadasRef.current -= 1;
          tratarFalhaRef.current(falha);
        } else {
          definirSituacao("falhou");
          definirErro(TEXTO_FALHA_CONEXAO);
        }
      };
      timerNegociacaoRef.current = setTimeout(() => {
        timerNegociacaoRef.current = null;
        falhar(null);
      }, TEMPO_NEGOCIACAO_MS);
      try {
        aplicarVisao(await retomarChamada(chamadaId, false, controlador.signal), genAtivo);
      } catch (falha: unknown) {
        falhar(falha);
      }
    },
    [aplicarVisao, definirErro, encerrarInexistente, limparTimersNegociacao],
  );

  const tratarFalha = useCallback(
    (falha: unknown) => {
      limparTimersNegociacao();
      fecharTransporte();
      const atual = visaoRef.current;
      if (atual === null) return;

      if (temStatus(falha, 503)) {
        definirSituacao("indisponivel");
        definirErro(TEXTO_VOZ_FORA_DO_AR);
        return;
      }
      if (temStatus(falha, 429)) {
        definirSituacao("falhou");
        definirErro(falha.mensagem ?? TEXTO_FALHA_CONEXAO);
        return;
      }

      const desistir = () => {
        definirSituacao("falhou");
        definirErro(TEXTO_FALHA_CONEXAO);
      };
      const agendar = (espera: number) => {
        const tentar = () => {
          pararTimer(timerBackoffRef);
          proximaTentativaRef.current = null;
          if (retomadasIniciadasRef.current < MAX_RETOMADAS) {
            retomadasIniciadasRef.current += 1;
            void pedirRetomada(atual.chamadaId, true);
          } else {
            // Só a credencial ficou sem rede: a negociação segue valendo e não pede outra retomada.
            iniciarNegociacao(atual);
          }
        };
        mostrarAndamento();
        proximaTentativaRef.current = tentar;
        timerBackoffRef.current = setTimeout(tentar, espera);
      };
      const sortear = (teto: number) => Math.floor(aleatorioRef.current() * teto);

      if (temStatus(falha, 0)) {
        const semRede = (semRedeRef.current ??= { desde: performance.now(), falhas: 0 });
        const resta = LIMITE_SEM_REDE_MS - (performance.now() - semRede.desde);
        if (resta <= 0) {
          desistir();
          return;
        }
        const { piso, teto } = ESPERA_SEM_REDE_MS;
        const espera = sortear(Math.min(BASE_BACKOFF_MS * 2 ** semRede.falhas, teto));
        semRede.falhas += 1;
        agendar(Math.min(Math.max(espera, piso), resta));
        return;
      }
      semRedeRef.current = null;

      if (retomadasIniciadasRef.current >= MAX_RETOMADAS) {
        desistir();
        return;
      }
      agendar(
        sortear(BASE_BACKOFF_MS * 2 ** retomadasIniciadasRef.current) + (atual.educado ? ESPERA_DO_EDUCADO_MS : 0),
      );
    },
    [definirErro, fecharTransporte, iniciarNegociacao, limparTimersNegociacao, mostrarAndamento, pedirRetomada],
  );

  useEffect(() => {
    opcoesRef.current = opcoes;
    aleatorioRef.current = aleatorio;
    tratarFalhaRef.current = tratarFalha;
  });

  useEffect(() => {
    const aoVoltarARede = () => {
      proximaTentativaRef.current?.();
    };
    window.addEventListener("online", aoVoltarARede);
    return () => {
      window.removeEventListener("online", aoVoltarARede);
    };
  }, []);

  const consultarChamada = useCallback(
    (chamadaId: string | null) => {
      const genAtivo = geracaoRef.current;
      const controlador = controladorRef.current;
      if (controlador === null || contexto.id === "") return;
      const promessa =
        chamadaId !== null ? obterChamadaPorId(chamadaId, controlador.signal) : obterChamadaAtual(controlador.signal);
      void promessa
        .then((atual) => {
          if (atual !== null) {
            aplicarVisao(atual, genAtivo);
          } else if (geracaoRef.current === genAtivo && visaoRef.current?.chamadaId === chamadaId) {
            encerrarInexistente();
          }
        })
        .catch(() => undefined);
    },
    [aplicarVisao, contexto.id, encerrarInexistente],
  );

  // Heartbeat a cada 10s enquanto este documento detém a posse em TOCANDO ou ATIVA.
  useEffect(() => {
    if (timerBatimentoRef.current !== null) {
      clearInterval(timerBatimentoRef.current);
      timerBatimentoRef.current = null;
    }
    if (
      visao === null ||
      visao.participacao !== "PROPRIA" ||
      (visao.estado !== "TOCANDO" && visao.estado !== "ATIVA")
    ) {
      return;
    }
    const genAtivo = geracaoRef.current;
    const chamadaId = visao.chamadaId;
    const negociacaoAtual = visao.negociacao;

    timerBatimentoRef.current = setInterval(() => {
      const controlador = controladorRef.current;
      if (geracaoRef.current !== genAtivo || controlador === null) return;
      void executarAcaoDaChamada(chamadaId, "batimento", negociacaoAtual, controlador.signal)
        .then((atualizada) => {
          aplicarVisao(atualizada, genAtivo);
        })
        .catch((falha: unknown) => {
          // 404 também é a resposta a uma negociação que o outro lado já trocou.
          if (geracaoRef.current === genAtivo && temStatus(falha, 404)) {
            consultarChamada(chamadaId);
          }
        });
    }, BATIMENTO_MS);

    return () => {
      if (timerBatimentoRef.current !== null) {
        clearInterval(timerBatimentoRef.current);
        timerBatimentoRef.current = null;
      }
    };
  }, [aplicarVisao, consultarChamada, visao]);

  // Ciclo de vida por contexto e leitura inicial autorizada (sem mídia).
  useEffect(() => {
    geracaoRef.current += 1;
    const controlador = new AbortController();
    controladorRef.current = controlador;
    visaoRef.current = null;
    consultarChamada(null);

    const aoSair = () => {
      encerrarLocalmente(null);
    };
    window.addEventListener("pagehide", aoSair);

    return () => {
      window.removeEventListener("pagehide", aoSair);
      geracaoRef.current += 1;
      controladorRef.current?.abort();
      limparTodosTimers();
      fecharTransporte();
      esquecerQueda();
      negociacaoIniciadaRef.current = null;
      visaoRef.current = null;
      definirVisao(null);
      definirFim(null);
    };
  }, [
    consultarChamada,
    definirFim,
    definirVisao,
    encerrarLocalmente,
    esquecerQueda,
    fecharTransporte,
    limparTodosTimers,
  ]);

  const guardarAdiantado = (chamadaId: string, negociacao: number, sinal: SinalDeVoz) => {
    const guardados = sinaisAdiantadosRef.current;
    if (guardados === null || negociacao > guardados.negociacao) {
      sinaisAdiantadosRef.current = { negociacao, sinais: [sinal] };
      consultarChamada(chamadaId);
    } else if (negociacao === guardados.negociacao && guardados.sinais.length < MAX_SINAIS_GUARDADOS) {
      guardados.sinais.push(sinal);
    }
  };

  const podeAssinar = canalEventos !== canal || typeof EventSource !== "undefined";

  useEvento<unknown>(
    "voz.chamada",
    (dados) => {
      if (!podeAssinar) return;
      const referencia = analisarReferenciaDaChamada(dados);
      if (referencia === null) return;
      consultarChamada(referencia.chamadaId);
    },
    canalEventos,
  );

  useEvento<unknown>(
    "voz.sinal",
    (dados) => {
      if (!podeAssinar) return;
      const sinal = analisarSinalRecebido(dados);
      if (sinal === null) return;
      const conteudo: SinalDeVoz =
        "descricao" in sinal && sinal.descricao !== undefined
          ? { descricao: sinal.descricao }
          : { candidato: sinal.candidato };

      const atual = visaoRef.current;
      if (atual === null || atual.chamadaId !== sinal.chamadaId) return;
      if (sinal.negociacao > atual.negociacao) {
        guardarAdiantado(sinal.chamadaId, sinal.negociacao, conteudo);
        return;
      }
      if (tentativaRef.current?.negociacao !== sinal.negociacao) return;

      if (conexaoRef.current !== null) {
        void conexaoRef.current.receberSinal(conteudo).catch(() => undefined);
      } else {
        sinaisPendentesRef.current.push(conteudo);
      }
    },
    canalEventos,
  );

  useAoReconectar(() => {
    if (!podeAssinar) return;
    consultarChamada(visaoRef.current?.chamadaId ?? null);
  }, canalEventos);

  const executarMutacao = useCallback(
    async (acao: () => Promise<VisaoDaChamada>) => {
      const genAtivo = geracaoRef.current;
      definirOcupado(true);
      definirErro(null);
      try {
        const resultado = await acao();
        if (geracaoRef.current !== genAtivo) return;
        aplicarVisao(resultado, genAtivo);
      } catch (falha: unknown) {
        if (geracaoRef.current !== genAtivo) return;
        if (temStatus(falha, 404)) {
          encerrarInexistente();
          return;
        }
        if (temStatus(falha, 503)) {
          definirSituacao("indisponivel");
          definirErro(TEXTO_VOZ_FORA_DO_AR);
          return;
        }
        definirErro(
          falha instanceof ErroHttp && falha.mensagem !== null ? falha.mensagem : "Não foi possível continuar a voz.",
        );
      } finally {
        if (geracaoRef.current === genAtivo) {
          definirOcupado(false);
        }
      }
    },
    [aplicarVisao, definirErro, encerrarInexistente],
  );

  const iniciar = useCallback(async () => {
    if (!temWebRtc()) {
      definirErro(TEXTO_VOZ_INDISPONIVEL);
      return;
    }
    const controlador = controladorRef.current;
    if (controlador === null) return;
    chamadaDesligadaRef.current = null;
    definirFim(null);
    if (tentativaRef.current === null) definirSituacao(null);
    await executarMutacao(() => abrirChamada(contexto, controlador.signal));
  }, [contexto, definirErro, definirFim, executarMutacao]);

  const aceitar = useCallback(async () => {
    const atual = visaoRef.current;
    const controlador = controladorRef.current;
    if (atual === null || controlador === null) return;
    await executarMutacao(() =>
      executarAcaoDaChamada(atual.chamadaId, "aceitar", atual.negociacao, controlador.signal),
    );
  }, [executarMutacao]);

  const recusar = useCallback(async () => {
    const atual = visaoRef.current;
    const controlador = controladorRef.current;
    if (atual === null || controlador === null) return;
    await executarMutacao(() =>
      executarAcaoDaChamada(atual.chamadaId, "recusar", atual.negociacao, controlador.signal),
    );
  }, [executarMutacao]);

  const encerrar = useCallback(async () => {
    const atual = visaoRef.current;
    encerrarLocalmente("encerrada");
    if (atual !== null) {
      chamadaDesligadaRef.current = atual.chamadaId;
      await executarAcaoDaChamada(atual.chamadaId, "encerrar", atual.negociacao).catch(() => undefined);
    }
  }, [encerrarLocalmente]);

  const cortarLocalmente = useCallback(() => {
    encerrarLocalmente(null);
  }, [encerrarLocalmente]);

  const retomarAqui = useCallback(async () => {
    const atual = visaoRef.current;
    const controlador = controladorRef.current;
    if (atual === null || controlador === null) return;
    await executarMutacao(() => retomarChamada(atual.chamadaId, true, controlador.signal));
  }, [executarMutacao]);

  const tentarDeNovo = useCallback(async () => {
    const atual = visaoRef.current;
    if (atual === null || tentativaRef.current !== null || retomadaPendenteRef.current !== null) return;
    limparTimersNegociacao();
    retomadasIniciadasRef.current = 0;
    semRedeRef.current = null;
    definirErro(null);
    mostrarAndamento();
    await pedirRetomada(atual.chamadaId, false);
  }, [definirErro, limparTimersNegociacao, mostrarAndamento, pedirRetomada]);

  const ligarMicrofone = useCallback(async () => {
    const conexao = conexaoRef.current;
    const atual = visaoRef.current;
    if (conexao === null || atual === null) return;
    const genAtivo = geracaoRef.current;
    const negociacaoAlvo = atual.negociacao;
    microfoneCortadoRef.current = false;
    definirAviso(null);
    try {
      await conexao.ligarMicrofone();
      if (
        geracaoRef.current !== genAtivo ||
        conexaoRef.current !== conexao ||
        visaoRef.current?.negociacao !== negociacaoAlvo
      ) {
        await conexao.desligarMicrofone();
        return;
      }
      microfoneLigadoRef.current = true;
      definirMeuMicrofoneLigado(true);
      void atualizarMicrofone(atual.chamadaId, negociacaoAlvo, true).catch(() => undefined);
    } catch {
      if (geracaoRef.current !== genAtivo) return;
      definirMeuMicrofoneLigado(false);
      definirAviso(TEXTO_MIC_NEGADO);
    }
  }, [definirAviso]);

  const desligarMicrofone = useCallback(async () => {
    const conexao = conexaoRef.current;
    const atual = visaoRef.current;
    microfoneLigadoRef.current = false;
    definirMeuMicrofoneLigado(false);
    if (conexao !== null) {
      await conexao.desligarMicrofone();
    }
    if (atual !== null) {
      void atualizarMicrofone(atual.chamadaId, atual.negociacao, false).catch(() => undefined);
    }
  }, []);

  const ouvirAudio = useCallback(async () => {
    const conexao = conexaoRef.current;
    if (conexao !== null) {
      await conexao.ouvir();
    } else {
      await Promise.allSettled([
        clipeRef.current?.resumir() ?? Promise.resolve(),
        opcoesRef.current.aoOuvir?.() ?? Promise.resolve(),
      ]);
    }
  }, []);

  const alternarSilenciarOutro = useCallback(() => {
    const proximo = !outroSilenciadoRef.current;
    outroSilenciadoRef.current = proximo;
    definirOutroSilenciado(proximo);
    conexaoRef.current?.silenciarOutro(proximo);
  }, []);

  return {
    visao,
    suportada,
    situacao,
    fim,
    ocupado,
    meuMicrofoneLigado,
    outroSilenciado,
    reproducaoBloqueada,
    audioSuspenso,
    clipe: clipeAtivo,
    erro,
    aviso,
    fluxoRemoto,
    iniciar,
    aceitar,
    recusar,
    encerrar,
    cortarLocalmente,
    retomarAqui,
    tentarDeNovo,
    ligarMicrofone,
    desligarMicrofone,
    ouvirAudio,
    alternarSilenciarOutro,
  };
}
