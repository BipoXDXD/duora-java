import { type Ref, useCallback, useEffect, useRef, useState } from "react";
import { apiDoEncontro, type ApiDoCenario, ErroApi } from "../api/cliente";
import { lerDetalhesContaIndisponivel } from "../api/http";
import { criarPolling as criarPollingPadrao, type GanchosDoPolling, type Polling } from "../api/polling";
import type { CenarioFront } from "../cenario/tipos";
import { guardarContaIndisponivel } from "../conta/estadoIndisponivel";
import type { Visao } from "../dominio/visao";
import { canal, type Canal } from "../eventos/canal";
import { useEvento } from "../eventos/useEvento";
import { criarAviso, type Aviso } from "../sessao/aviso";
import { criarSessao, type EstadoDaSessao, type Sessao } from "../sessao/sessao";
import { useSessao } from "../useSessao";
import type { CenaRef } from "../componentes/Cena";

const ATRASO_FALLBACK_POLLING_MS = 10_000;
const ATRASO_ESPERA_PAR_MS = 1_000;

interface AvisoAdiado extends Aviso {
  ligar: (el: HTMLElement) => void;
}

function criarAvisoAdiado(): AvisoAdiado {
  let real: Aviso | null = null;
  return {
    ligar(el) {
      real = criarAviso(el);
    },
    avisar(texto, tipo) {
      real?.avisar(texto, tipo);
    },
    avisarComDetalhe(fixo, variavel, tipo) {
      real?.avisarComDetalhe(fixo, variavel, tipo);
    },
  };
}

function ehVisaoValida(dados: unknown): dados is Visao {
  if (typeof dados !== "object" || dados === null) {
    return false;
  }
  const candidata = dados as { fase?: unknown; voce?: unknown };
  return (
    (candidata.fase === "AGUARDANDO_PAR" || candidata.fase === "MONTANDO" || candidata.fase === "REVELADO") &&
    typeof candidata.voce === "object" &&
    candidata.voce !== null
  );
}

interface EventoEncerrado {
  encontroId: string;
  motivo: string;
  decisao: boolean;
}

function lerEncerrado(dados: unknown): EventoEncerrado | null {
  if (typeof dados !== "object" || dados === null) {
    return null;
  }
  const cand = dados as { encontroId?: unknown; motivo?: unknown; decisao?: unknown };
  if (typeof cand.encontroId !== "string" || typeof cand.motivo !== "string" || typeof cand.decisao !== "boolean") {
    return null;
  }
  return { encontroId: cand.encontroId, motivo: cand.motivo, decisao: cand.decisao };
}

function destinoDoEncerramento(evento: EventoEncerrado, nomeParceiro: string | null): string {
  if (evento.decisao) {
    const query = nomeParceiro ? `?par=${encodeURIComponent(nomeParceiro)}` : "";
    return `/encontros/${encodeURIComponent(evento.encontroId)}/decisao${query}`;
  }
  if (evento.motivo === "DENUNCIA") {
    return "/encontrar?aviso=denuncia";
  }
  if (evento.motivo === "BLOQUEIO") {
    return "/encontrar?aviso=bloqueio";
  }
  return "/encontrar";
}

function criarTransporteDoEncontro(
  canalEventos: Canal,
  registrarConsulta: (fn: () => void) => void,
): (api: ApiDoCenario, ganchos: GanchosDoPolling) => Polling {
  return (api, ganchos) => {
    let etagAtual: string | null = null;
    let ativo = false;
    let pollingLigado = false;
    let aguardandoPar = false;
    let emConsultaUnica = false;
    let temporizadorQueda: ReturnType<typeof setTimeout> | undefined;
    let cancelarEstado: (() => void) | undefined;
    let cancelarReconexao: (() => void) | undefined;
    let cancelarMudanca: (() => void) | undefined;

    function limparQueda() {
      if (temporizadorQueda !== undefined) {
        clearTimeout(temporizadorQueda);
        temporizadorQueda = undefined;
      }
    }

    function atualizarEsperaPorVisao(visao: Visao) {
      const esperando = visao.fase === "AGUARDANDO_PAR";
      if (esperando === aguardandoPar) {
        return;
      }
      aguardandoPar = esperando;
      limparQueda();
      acompanharConexao();
    }

    const ganchosMonitorados: GanchosDoPolling = {
      ...ganchos,
      aoReceber(visao) {
        atualizarEsperaPorVisao(visao);
        ganchos.aoReceber(visao);
      },
    };

    const pollingReserva = criarPollingPadrao(
      {
        ...api,
        async obterSala(etag) {
          const resp = await api.obterSala(etag ?? etagAtual);
          if (!resp.naoMudou && resp.visao !== null) {
            etagAtual = resp.etag;
          }
          return resp;
        },
      },
      ganchosMonitorados,
    );

    const segueAtivo = (): boolean => ativo;

    async function consultarUmaVez() {
      if (!ativo || pollingLigado || emConsultaUnica) {
        return;
      }
      emConsultaUnica = true;
      try {
        const resposta = await api.obterSala(etagAtual);
        if (!segueAtivo()) {
          return;
        }
        if (!resposta.naoMudou && resposta.visao !== null) {
          etagAtual = resposta.etag;
          pollingReserva.aceitar(etagAtual);
          ganchosMonitorados.aoRecuperar();
          ganchosMonitorados.aoReceber(resposta.visao);
        } else if (!resposta.naoMudou) {
          ganchosMonitorados.aoSemEncontro?.();
        } else {
          ganchosMonitorados.aoRecuperar();
        }
      } catch (erro) {
        if (!segueAtivo()) {
          return;
        }
        if (erro instanceof ErroApi && erro.transitorio) {
          ganchosMonitorados.aoFalhar(erro, ATRASO_FALLBACK_POLLING_MS);
        } else {
          ganchosMonitorados.aoFalhar(erro, null);
        }
      } finally {
        emConsultaUnica = false;
      }
    }

    function solicitarConsulta() {
      if (pollingLigado) {
        pollingReserva.consultarAgora();
      } else {
        void consultarUmaVez();
      }
    }

    function ligarFallbackPolling() {
      limparQueda();
      if (ativo && !pollingLigado) {
        pollingLigado = true;
        pollingReserva.iniciar();
        if (etagAtual !== null) {
          pollingReserva.aceitar(etagAtual);
        }
      }
    }

    function desligarFallbackPolling() {
      limparQueda();
      if (pollingLigado) {
        pollingLigado = false;
        pollingReserva.parar();
      }
    }

    function acompanharConexao() {
      if (!ativo) {
        return;
      }
      if (canalEventos.estado() === "conectado" && !aguardandoPar) {
        desligarFallbackPolling();
        return;
      }
      const atraso = aguardandoPar ? ATRASO_ESPERA_PAR_MS : ATRASO_FALLBACK_POLLING_MS;
      if (!pollingLigado && temporizadorQueda === undefined) {
        temporizadorQueda = setTimeout(() => {
          temporizadorQueda = undefined;
          if (ativo && (aguardandoPar || canalEventos.estado() !== "conectado")) {
            ligarFallbackPolling();
          }
        }, atraso);
      }
    }

    registrarConsulta(() => {
      solicitarConsulta();
    });

    return {
      iniciar() {
        if (ativo) {
          return;
        }
        ativo = true;
        // Carga inicial única com ETag antes de depender só do stream SSE.
        solicitarConsulta();
        cancelarEstado = canalEventos.assinar("encontro.estado", (dados) => {
          if (ativo && ehVisaoValida(dados)) {
            ganchosMonitorados.aoRecuperar();
            ganchosMonitorados.aoReceber(dados);
          }
        });
        cancelarReconexao = canalEventos.aoReconectar(() => {
          if (ativo) {
            solicitarConsulta();
          }
        });
        cancelarMudanca = canalEventos.aoMudarEstado(() => {
          acompanharConexao();
        });
        acompanharConexao();
      },
      parar() {
        ativo = false;
        aguardandoPar = false;
        etagAtual = null;
        desligarFallbackPolling();
        cancelarEstado?.();
        cancelarReconexao?.();
        cancelarMudanca?.();
        cancelarEstado = undefined;
        cancelarReconexao = undefined;
        cancelarMudanca = undefined;
      },
      consultarAgora() {
        solicitarConsulta();
      },
      aceitar(etag) {
        etagAtual = etag;
        pollingReserva.aceitar(etag);
      },
    };
  };
}

export interface OpcoesUseEncontro {
  cenario: CenarioFront;
  api?: ApiDoCenario;
  canalEventos?: Canal;
  aoNavegar?: (caminho: string) => void;
}

export interface RetornoUseEncontro {
  sessao: Sessao;
  estado: EstadoDaSessao;
  refCena: React.RefObject<CenaRef | null>;
  refAviso: Ref<HTMLParagraphElement>;
  avisar: (texto: string) => void;
  recarregar: () => void;
  navegar: (caminho: string) => void;
}

function redirecionarPadrao(caminho: string) {
  window.location.assign(caminho);
}

/** Conecta a tela do encontro ao SSE encontro.estado, fallback ETag em 10 s e encerramento. */
export function useEncontro({
  cenario,
  api = apiDoEncontro,
  canalEventos = canal,
  aoNavegar = redirecionarPadrao,
}: OpcoesUseEncontro): RetornoUseEncontro {
  const refCena = useRef<CenaRef>(null);
  const navegarRef = useRef(aoNavegar);
  const parceiroRef = useRef<string | null>(null);

  const [aviso] = useState(criarAvisoAdiado);
  const [{ sessao, recarregar }] = useState(() => {
    let consultar: () => void = () => undefined;
    const criada = criarSessao({
      api,
      aviso,
      convite: null,
      cenario,
      acesso: "conta",
      criarPolling: criarTransporteDoEncontro(canalEventos, (fn) => {
        consultar = fn;
      }),
    });
    return {
      sessao: criada,
      recarregar: () => {
        consultar();
      },
    };
  });

  const refAviso = useCallback(
    (el: HTMLParagraphElement | null) => {
      if (el !== null) {
        aviso.ligar(el);
      }
    },
    [aviso],
  );

  useEffect(() => {
    navegarRef.current = aoNavegar;
  }, [aoNavegar]);

  useEffect(() => {
    sessao.iniciar();
    return () => {
      sessao.parar();
    };
  }, [sessao]);

  const estado = useSessao(sessao, refCena);
  const nomeParceiro =
    estado.tela === "convite" || estado.tela === "montagem" ? (estado.visao.parceiro?.nome ?? null) : null;

  useEffect(() => {
    if (nomeParceiro !== null) {
      parceiroRef.current = nomeParceiro;
    }
  }, [nomeParceiro]);

  useEvento<unknown>(
    "encontro.encerrado",
    (dados) => {
      const encerrado = lerEncerrado(dados);
      if (encerrado !== null) {
        navegarRef.current(destinoDoEncerramento(encerrado, parceiroRef.current));
      }
    },
    canalEventos,
  );

  useEvento<unknown>(
    "moderacao.conta",
    (dados) => {
      const detalhes = lerDetalhesContaIndisponivel(dados);
      canalEventos.encerrar?.();
      sessao.parar();
      guardarContaIndisponivel(detalhes);
      navegarRef.current("/conta/indisponivel");
    },
    canalEventos,
  );

  const avisar = useCallback(
    (texto: string) => {
      aviso.avisar(texto);
    },
    [aviso],
  );

  const navegar = useCallback((caminho: string) => {
    navegarRef.current(caminho);
  }, []);

  return { sessao, estado, refCena, refAviso, avisar, recarregar, navegar };
}
