import { useCallback, useEffect, useRef, useState } from "react";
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
const MAX_TENTATIVAS = 4;
const BATIMENTO_MS = 10_000;

export const TEXTO_MIC_DESLIGADO = "Seu microfone está desligado.";
export const TEXTO_MIC_NEGADO = "O navegador não liberou o microfone. Você continua ouvindo.";
export const TEXTO_FALHA_CONEXAO = "Não deu para conectar a voz.";
export const TEXTO_VOZ_INDISPONIVEL = "A voz não está disponível neste navegador.";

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
  conectando: boolean;
  conectada: boolean;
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
  const [conectando, definirConectando] = useState(false);
  const [conectada, definirConectada] = useState(false);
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
  const erro = erroEstado.chave === chaveContexto ? erroEstado.valor : null;
  const aviso = avisoEstado.chave === chaveContexto ? avisoEstado.valor : null;

  const definirVisao = useCallback(
    (valor: VisaoDaChamada | null) => {
      definirVisaoEstado({ chave: chaveContexto, valor });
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
  const negociacaoAtivaRef = useRef<number | null>(null);
  const chamadaAtivaRef = useRef<string | null>(null);
  const negociacaoIniciadaRef = useRef<{ chamadaId: string; negociacao: number } | null>(null);
  const sinaisPendentesRef = useRef<SinalDeVoz[]>([]);
  const timerNegociacaoRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const timerBackoffRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const timerBatimentoRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const outroSilenciadoRef = useRef(false);

  const opcoesRef = useRef(opcoes);
  const aleatorioRef = useRef(aleatorio);
  const tratarFalhaDeTentativaRef = useRef<
    (genAtivo: number, chamadaId: string, negociacaoAlvo: number, tentativa: number) => void
  >(() => undefined);

  const limparTimersNegociacao = useCallback(() => {
    if (timerNegociacaoRef.current !== null) {
      clearTimeout(timerNegociacaoRef.current);
      timerNegociacaoRef.current = null;
    }
    if (timerBackoffRef.current !== null) {
      clearTimeout(timerBackoffRef.current);
      timerBackoffRef.current = null;
    }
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
    negociacaoAtivaRef.current = null;
    chamadaAtivaRef.current = null;
    sinaisPendentesRef.current = [];
    anterior?.fechar();
    descartarClipe();
    definirConectando(false);
    definirConectada(false);
    definirMeuMicrofoneLigado(false);
    definirReproducaoBloqueada(false);
    definirFluxoRemoto(null);
    opcoesRef.current.aoMudarFluxoRemoto?.(null);
  }, [descartarClipe]);

  const encerrarLocalmente = useCallback(
    (notificar = true) => {
      geracaoRef.current += 1;
      controladorRef.current?.abort();
      controladorRef.current = new AbortController();
      limparTodosTimers();
      fecharTransporte();
      negociacaoIniciadaRef.current = null;
      const haviaChamada = visaoRef.current !== null;
      visaoRef.current = null;
      definirOcupado(false);
      definirVisao(null);
      definirAviso(null);
      if (notificar && haviaChamada) {
        opcoesRef.current.aoEncerrarOuRevogar?.();
      }
    },
    [definirAviso, definirVisao, fecharTransporte, limparTodosTimers],
  );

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

  const iniciarNegociacao = useCallback(
    (alvo: VisaoDaChamada, tentativa: number) => {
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
      definirConectando(true);
      definirConectada(false);
      chamadaAtivaRef.current = alvo.chamadaId;
      negociacaoAtivaRef.current = alvo.negociacao;
      negociacaoIniciadaRef.current = { chamadaId: alvo.chamadaId, negociacao: alvo.negociacao };

      let tentativaFinalizada = false;
      const falhar = () => {
        if (tentativaFinalizada) return;
        tentativaFinalizada = true;
        tratarFalhaDeTentativaRef.current(genAtivo, alvo.chamadaId, alvo.negociacao, tentativa);
      };

      timerNegociacaoRef.current = setTimeout(() => {
        timerNegociacaoRef.current = null;
        falhar();
      }, TEMPO_NEGOCIACAO_MS);

      void criarConexaoDeVoz(alvo, {
        obterCredenciais: () => obterCredenciaisTurn(alvo.chamadaId, alvo.negociacao, controlador.signal),
        enviarSinal: (sinal) => sinalizarChamada(alvo.chamadaId, alvo.negociacao, sinal, controlador.signal),
        aoMudarAudioRemoto: (fluxo) => {
          if (geracaoRef.current !== genAtivo) return;
          definirFluxoRemoto(fluxo);
          ligarClipeAoFluxo(fluxo, genAtivo);
          opcoesRef.current.aoMudarFluxoRemoto?.(fluxo);
        },
        aoBloquearReproducao: (bloqueado) => {
          if (geracaoRef.current !== genAtivo) return;
          definirReproducaoBloqueada(bloqueado);
        },
        aoOuvir: async () => {
          await Promise.allSettled([
            clipeRef.current?.resumir() ?? Promise.resolve(),
            opcoesRef.current.aoOuvir?.() ?? Promise.resolve(),
          ]);
        },
        aoMudarEstadoConexao: (estadoPc) => {
          if (geracaoRef.current !== genAtivo || tentativaFinalizada) return;
          if (estadoPc === "connected") {
            tentativaFinalizada = true;
            if (timerNegociacaoRef.current !== null) {
              clearTimeout(timerNegociacaoRef.current);
              timerNegociacaoRef.current = null;
            }
            definirConectando(false);
            definirConectada(true);
            definirErro(null);
          } else if (estadoPc === "failed") {
            falhar();
          }
        },
      })
        .then((criada) => {
          if (
            geracaoRef.current !== genAtivo ||
            tentativaFinalizada ||
            chamadaAtivaRef.current !== alvo.chamadaId ||
            negociacaoAtivaRef.current !== alvo.negociacao
          ) {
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
        .catch(() => {
          if (geracaoRef.current === genAtivo && !tentativaFinalizada) {
            falhar();
          }
        });
    },
    [definirAviso, definirErro, fecharTransporte, ligarClipeAoFluxo, limparTimersNegociacao],
  );

  useEffect(() => {
    opcoesRef.current = opcoes;
    aleatorioRef.current = aleatorio;
    tratarFalhaDeTentativaRef.current = (genAtivo, chamadaId, negociacaoAlvo, tentativa) => {
      if (geracaoRef.current !== genAtivo) return;
      limparTimersNegociacao();
      fecharTransporte();

      if (tentativa >= MAX_TENTATIVAS) {
        definirConectando(false);
        definirConectada(false);
        definirErro(TEXTO_FALHA_CONEXAO);
        return;
      }

      const n = tentativa - 1;
      const espera = Math.floor(aleatorioRef.current() * (BASE_BACKOFF_MS * 2 ** n));
      definirConectando(true);
      timerBackoffRef.current = setTimeout(() => {
        timerBackoffRef.current = null;
        const controlador = controladorRef.current;
        const atual = visaoRef.current;
        if (
          geracaoRef.current !== genAtivo ||
          controlador === null ||
          atual === null ||
          atual.chamadaId !== chamadaId ||
          atual.estado !== "ATIVA" ||
          atual.participacao !== "PROPRIA"
        ) {
          return;
        }
        void retomarChamada(chamadaId, false, controlador.signal)
          .then((retomada) => {
            if (geracaoRef.current !== genAtivo) return;
            if (estadoTerminal(retomada.estado)) {
              encerrarLocalmente();
              return;
            }
            visaoRef.current = retomada;
            definirVisao(retomada);
            if (retomada.estado === "ATIVA" && retomada.participacao === "PROPRIA") {
              iniciarNegociacao(retomada, tentativa + 1);
            } else {
              fecharTransporte();
            }
          })
          .catch((falha: unknown) => {
            if (geracaoRef.current !== genAtivo) return;
            if (falha instanceof ErroHttp && falha.status === 404) {
              encerrarLocalmente();
              return;
            }
            tratarFalhaDeTentativaRef.current(genAtivo, chamadaId, negociacaoAlvo, tentativa + 1);
          });
      }, espera);
    };
  });

  const aplicarVisao = useCallback(
    (novaVisao: VisaoDaChamada | null, genAtivo: number) => {
      if (geracaoRef.current !== genAtivo) return;
      if (novaVisao === null) {
        if (visaoRef.current !== null) {
          encerrarLocalmente();
        }
        return;
      }
      if (novaVisao.contexto.tipo !== contexto.tipo || novaVisao.contexto.id !== contexto.id) {
        return;
      }
      if (estadoTerminal(novaVisao.estado)) {
        if (visaoRef.current !== null) {
          encerrarLocalmente();
        } else {
          definirVisao(null);
        }
        return;
      }

      visaoRef.current = novaVisao;
      definirVisao(novaVisao);

      if (novaVisao.estado !== "ATIVA" || novaVisao.participacao !== "PROPRIA") {
        limparTimersNegociacao();
        fecharTransporte();
        negociacaoIniciadaRef.current = null;
        return;
      }

      const jaIniciadaParaEstaNegociacao =
        negociacaoIniciadaRef.current?.chamadaId === novaVisao.chamadaId &&
        negociacaoIniciadaRef.current.negociacao === novaVisao.negociacao;

      if (!jaIniciadaParaEstaNegociacao) {
        iniciarNegociacao(novaVisao, 1);
      }
    },
    [
      contexto.id,
      contexto.tipo,
      definirVisao,
      encerrarLocalmente,
      fecharTransporte,
      iniciarNegociacao,
      limparTimersNegociacao,
    ],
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
          if (geracaoRef.current !== genAtivo) return;
          if (falha instanceof ErroHttp && falha.status === 404) {
            encerrarLocalmente();
          }
        });
    }, BATIMENTO_MS);

    return () => {
      if (timerBatimentoRef.current !== null) {
        clearInterval(timerBatimentoRef.current);
        timerBatimentoRef.current = null;
      }
    };
  }, [aplicarVisao, encerrarLocalmente, visao]);

  // Ciclo de vida por contexto e leitura inicial autorizada (sem mídia).
  useEffect(() => {
    const genAtivo = ++geracaoRef.current;
    const controlador = new AbortController();
    controladorRef.current = controlador;
    visaoRef.current = null;

    if (contexto.id !== "") {
      void obterChamadaAtual(controlador.signal)
        .then((atual) => {
          aplicarVisao(atual, genAtivo);
        })
        .catch(() => undefined);
    }

    const aoSair = () => {
      encerrarLocalmente();
    };
    window.addEventListener("pagehide", aoSair);

    return () => {
      window.removeEventListener("pagehide", aoSair);
      geracaoRef.current += 1;
      controlador.abort();
      limparTodosTimers();
      fecharTransporte();
      negociacaoIniciadaRef.current = null;
      visaoRef.current = null;
    };
  }, [aplicarVisao, contexto.id, contexto.tipo, encerrarLocalmente, fecharTransporte, limparTodosTimers]);

  const consultarChamada = useCallback(
    (chamadaId: string | null) => {
      const genAtivo = geracaoRef.current;
      const controlador = controladorRef.current;
      if (controlador === null || contexto.id === "") return;
      const promessa =
        chamadaId !== null ? obterChamadaPorId(chamadaId, controlador.signal) : obterChamadaAtual(controlador.signal);
      void promessa
        .then((atual) => {
          aplicarVisao(atual, genAtivo);
        })
        .catch(() => undefined);
    },
    [aplicarVisao, contexto.id],
  );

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
      const atual = visaoRef.current;
      if (
        atual === null ||
        atual.chamadaId !== sinal.chamadaId ||
        atual.negociacao !== sinal.negociacao ||
        atual.participacao !== "PROPRIA" ||
        atual.estado !== "ATIVA"
      ) {
        return;
      }
      const conteudo: SinalDeVoz =
        "descricao" in sinal && sinal.descricao !== undefined
          ? { descricao: sinal.descricao }
          : { candidato: sinal.candidato };

      if (conexaoRef.current !== null) {
        void conexaoRef.current.receberSinal(conteudo).catch(() => undefined);
      } else if (chamadaAtivaRef.current === sinal.chamadaId && negociacaoAtivaRef.current === sinal.negociacao) {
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
    async (acao: () => Promise<VisaoDaChamada | null>) => {
      const genAtivo = geracaoRef.current;
      definirOcupado(true);
      definirErro(null);
      try {
        const resultado = await acao();
        if (geracaoRef.current !== genAtivo) return;
        aplicarVisao(resultado, genAtivo);
      } catch (falha: unknown) {
        if (geracaoRef.current !== genAtivo) return;
        if (falha instanceof ErroHttp && falha.status === 404) {
          encerrarLocalmente();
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
    [aplicarVisao, definirErro, encerrarLocalmente],
  );

  const iniciar = useCallback(async () => {
    if (!temWebRtc()) {
      definirErro(TEXTO_VOZ_INDISPONIVEL);
      return;
    }
    const controlador = controladorRef.current;
    if (controlador === null) return;
    await executarMutacao(() => abrirChamada(contexto, controlador.signal));
  }, [contexto, definirErro, executarMutacao]);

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
    encerrarLocalmente();
    if (atual !== null) {
      await executarAcaoDaChamada(atual.chamadaId, "encerrar", atual.negociacao).catch(() => undefined);
    }
  }, [encerrarLocalmente]);

  const cortarLocalmente = useCallback(() => {
    encerrarLocalmente();
  }, [encerrarLocalmente]);

  const retomarAqui = useCallback(async () => {
    const atual = visaoRef.current;
    const controlador = controladorRef.current;
    if (atual === null || controlador === null) return;
    await executarMutacao(() => retomarChamada(atual.chamadaId, true, controlador.signal));
  }, [executarMutacao]);

  const tentarDeNovo = useCallback(async () => {
    const atual = visaoRef.current;
    const controlador = controladorRef.current;
    if (atual === null || controlador === null) return;
    const genAtivo = geracaoRef.current;
    definirOcupado(true);
    definirErro(null);
    try {
      const retomada = await retomarChamada(atual.chamadaId, false, controlador.signal);
      if (geracaoRef.current !== genAtivo) return;
      if (estadoTerminal(retomada.estado)) {
        encerrarLocalmente();
        return;
      }
      visaoRef.current = retomada;
      definirVisao(retomada);
      if (retomada.estado === "ATIVA" && retomada.participacao === "PROPRIA") {
        iniciarNegociacao(retomada, 1);
      }
    } catch (falha: unknown) {
      if (geracaoRef.current !== genAtivo) return;
      if (falha instanceof ErroHttp && falha.status === 404) {
        encerrarLocalmente();
        return;
      }
      definirErro(TEXTO_FALHA_CONEXAO);
    } finally {
      if (geracaoRef.current === genAtivo) {
        definirOcupado(false);
      }
    }
  }, [definirErro, definirVisao, encerrarLocalmente, iniciarNegociacao]);

  const ligarMicrofone = useCallback(async () => {
    const conexao = conexaoRef.current;
    const atual = visaoRef.current;
    if (conexao === null || atual === null) return;
    const genAtivo = geracaoRef.current;
    const negociacaoAlvo = atual.negociacao;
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
    conectando,
    conectada,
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
