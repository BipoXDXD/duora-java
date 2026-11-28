import { useQueryClient } from "@tanstack/react-query";
import { useEffect, useEffectEvent, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useLoaderData, useNavigate } from "react-router";
import { pedirAssento } from "../../api/encontros";
import { lerEstadoNaFila, lerPareado, obterFila, sairDaFila, type EstadoNaFila } from "../../api/fila";
import { ErroHttp } from "../../api/http";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO, DICA, TITULO_DA_CASCA } from "../../componentes/estilos";
import { canal as canalDaAba, type Canal } from "../../eventos/canal";
import { useAoReconectar, useEstadoDaConexao, useEvento } from "../../eventos/useEvento";
import { consultaDaFila } from "../../rotas/consultas";
import type { DadosDaFila } from "../../rotas/rotas";
import { textoDeEspera } from "../conta/textos";
import { entrarNaFilaComPosicao } from "./entrarNaFila";
import { avancar, etapaInicial, type EtapaDaFila, type EventoDaFila } from "./etapasDaFila";
import { textoDaEsperaTipica, textoDaVaga, textoDoTempoNaFila } from "./liquidez";
import { ENCONTRAR, FILA } from "./textos";

/** De quanto em quanto tempo o "Na fila há" anda. */
const PASSO_DO_CRONOMETRO_MS = 15_000;
/** Quedas curtas não assustam: o aviso de conexão instável só depois disso. */
const AVISO_DE_INSTABILIDADE_MS = 3_000;
/** Depois de um assento que falhou com o par ainda de pé, a nova tentativa espera isso. */
const NOVA_TENTATIVA_DO_ASSENTO_MS = 2_000;
/** Espera padrão quando o 429 chega sem Retry-After. */
const ESPERA_PADRAO_S = 60;

const NOTA = "m-0 text-[1.0625rem] leading-[1.5] text-marfim max-w-[46ch]";
const ALERTA = [
  "grid gap-(--e-1) justify-items-start text-[0.9375rem] leading-[1.45] text-coral empty:hidden",
  "focus:not-focus-visible:[outline:none]",
].join(" ");
const FOCAVEL_POR_SCRIPT = "focus:not-focus-visible:[outline:none]";

export interface PropsDaFila {
  /** O canal SSE (o da aba, por padrão; os testes passam um em memória). */
  canal?: Canal;
  /** Se os avisos já estão ativos neste navegador. */
  lerAvisosAtivos?: () => Promise<boolean>;
  /**
   * O que oferece ativar os avisos no estado vazio (o AtivarAvisos); `aoMudar(true)` troca o texto
   * do vazio pelo dos avisos ativos.
   */
  ativarAvisos?: (aoMudar: (ativos: boolean) => void) => ReactNode;
}

// Até os avisos chegarem, a tela trata como desativados e não oferece botão.
const semAvisos = (): Promise<boolean> => Promise.resolve(false);
const semBotaoDeAvisos = (): ReactNode => null;

/** As etapas que trocam o bloco principal da tela: a troca move o foco. */
type Grupo = "espera" | "abrindo" | "fora";

function grupoDa(etapa: EtapaDaFila): Grupo {
  switch (etapa.tipo) {
    case "naFila":
    case "saindo":
      return "espera";
    case "pareado":
    case "abrindo":
      return "abrindo";
    case "foraDaFila":
    case "entrando":
      return "fora";
  }
}

function falhaAoEntrar(erro: unknown): string {
  if (erro instanceof ErroHttp) {
    if (erro.codigo === "LIMITE_DE_TAXA") {
      return textoDeEspera(erro.tentarDeNovoEmSegundos ?? ESPERA_PADRAO_S);
    }
    // Outra recusa do servidor (pausa, perfil, já num encontro): a mensagem dele explica.
    if (erro.status >= 400 && erro.status < 500 && erro.mensagem !== null) {
      return erro.mensagem;
    }
  }
  return ENCONTRAR.falhaAoEntrar;
}

/** O texto da espera; a vaga sem posição não acontece (o esquema exige) e cai no vazio. */
function textosDaEspera(estado: EstadoNaFila, avisosAtivos: boolean): string[] {
  if (estado.situacao === "AGUARDANDO_VAGA" && estado.posicao !== null) {
    return [textoDaVaga(estado.posicao, estado.estimativaMinutos)];
  }
  return avisosAtivos ? [FILA.vazioComAvisos, FILA.limiteDosAvisos] : [FILA.vazioSemAvisos];
}

/**
 * A espera na fila contínua, com o estado dito sem enfeite. Os eventos fila.estado e fila.pareado
 * movem a tela; a cada reconexão do canal o GET corrige o que se perdeu na queda. Com o par, pede
 * o assento uma vez e abre o encontro (fora da casca). O estado fica numa região viva; o tempo na
 * fila, que anda sozinho, fica fora dela para não falar a cada 15 s.
 */
export function Fila({
  canal = canalDaAba,
  lerAvisosAtivos = semAvisos,
  ativarAvisos = semBotaoDeAvisos,
}: PropsDaFila): ReactElement {
  const { fila, movimento, localizacao } = useLoaderData<DadosDaFila>();
  const clienteDeConsulta = useQueryClient();
  const navegar = useNavigate();
  const [etapa, setEtapa] = useState(() => etapaInicial(fila));
  // A etapa de agora, sem esperar o render: é a trava síncrona contra o duplo toque e o par repetido.
  const etapaAtual = useRef(etapa);
  const [falha, setFalha] = useState<string | null>(null);
  const [avisosAtivos, setAvisosAtivos] = useState(false);
  const [agora, setAgora] = useState(() => Date.now());
  const [instavelHaTempo, setInstavelHaTempo] = useState(false);
  const novaTentativa = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const titulo = useRef<HTMLHeadingElement>(null);
  const avisoDeFora = useRef<HTMLParagraphElement>(null);
  const alerta = useRef<HTMLDivElement>(null);
  const conexao = useEstadoDaConexao(canal);

  function despachar(evento: EventoDaFila): EtapaDaFila {
    const proxima = avancar(etapaAtual.current, evento);
    if (proxima !== etapaAtual.current) {
      etapaAtual.current = proxima;
      setEtapa(proxima);
    }
    return proxima;
  }

  /** Entra na etapa pelo evento e, se ela acabou de virar pareado, pede o assento. */
  function receber(evento: EventoDaFila) {
    const antes = etapaAtual.current;
    const proxima = despachar(evento);
    if (proxima !== antes && proxima.tipo === "pareado") {
      void abrirOEncontro(proxima.encontroId);
    }
  }

  async function abrirOEncontro(encontroId: string) {
    despachar({ tipo: "pediuAssento" });
    try {
      await pedirAssento(encontroId);
      // Página inteira: o encontro vive no terraço, fora da casca.
      location.assign("/");
      return;
    } catch {
      // O GET abaixo diz o que aconteceu com o par.
    }
    let lida: EstadoNaFila | null | "semResposta";
    try {
      lida = await obterFila();
    } catch {
      lida = "semResposta";
    }
    const proxima = despachar({ tipo: "assentoFalhou", fila: lida });
    if (proxima.tipo === "pareado") {
      novaTentativa.current = setTimeout(() => {
        void abrirOEncontro(proxima.encontroId);
      }, NOVA_TENTATIVA_DO_ASSENTO_MS);
    }
  }

  function receberEstado(estado: EstadoNaFila) {
    clienteDeConsulta.setQueryData(consultaDaFila.queryKey, estado);
    receber({ tipo: "recebeuEstado", estado });
  }

  useEvento<unknown>(
    "fila.estado",
    (dados) => {
      let estado: EstadoNaFila;
      try {
        estado = lerEstadoNaFila(dados);
      } catch {
        return; // Fora do formato: o GET da próxima reconexão corrige.
      }
      receberEstado(estado);
    },
    canal,
  );

  useEvento<unknown>(
    "fila.pareado",
    (dados) => {
      let encontroId: string;
      try {
        encontroId = lerPareado(dados).encontroId;
      } catch {
        return;
      }
      receber({ tipo: "recebeuPareado", encontroId });
    },
    canal,
  );

  // O que chegou enquanto o canal estava caído (inclusive um fila.pareado) vem neste GET.
  useAoReconectar(() => {
    obterFila().then(
      (lida) => {
        if (lida === null) {
          clienteDeConsulta.setQueryData(consultaDaFila.queryKey, null);
          receber({ tipo: "leuForaDaFila" });
        } else {
          receberEstado(lida);
        }
      },
      () => undefined, // Sem resposta: a próxima reconexão tenta de novo.
    );
  }, canal);

  // O loader já pode trazer o par (PAREADO): o assento sai na montagem.
  const aoMontar = useEffectEvent(() => {
    const inicial = etapaAtual.current;
    if (inicial.tipo === "pareado") {
      void abrirOEncontro(inicial.encontroId);
    }
    lerAvisosAtivos().then(setAvisosAtivos, () => undefined);
  });
  useEffect(() => {
    aoMontar();
    return () => {
      clearTimeout(novaTentativa.current);
    };
  }, []);

  const grupo = grupoDa(etapa);
  const esperando = grupo === "espera";

  useEffect(() => {
    if (!esperando) {
      return;
    }
    const id = setInterval(() => {
      setAgora(Date.now());
    }, PASSO_DO_CRONOMETRO_MS);
    return () => {
      clearInterval(id);
    };
  }, [esperando]);

  useEffect(() => {
    if (conexao !== "reconectando") {
      return;
    }
    const id = setTimeout(() => {
      setInstavelHaTempo(true);
    }, AVISO_DE_INSTABILIDADE_MS);
    return () => {
      clearTimeout(id);
      setInstavelHaTempo(false);
    };
  }, [conexao]);

  // A troca de bloco tira de cena o botão que tinha o foco: ele vai para o aviso de fora ou o título.
  const grupoAnterior = useRef(grupo);
  useEffect(() => {
    if (grupoAnterior.current === grupo) {
      return;
    }
    grupoAnterior.current = grupo;
    (grupo === "fora" ? avisoDeFora : titulo).current?.focus();
  }, [grupo]);

  useEffect(() => {
    if (falha !== null) {
      alerta.current?.focus();
    }
  }, [falha]);

  function sair() {
    if (etapaAtual.current.tipo !== "naFila") {
      return;
    }
    despachar({ tipo: "pediuSair" });
    setFalha(null);
    sairDaFila().then(
      () => {
        despachar({ tipo: "saiu" });
        clienteDeConsulta.setQueryData(consultaDaFila.queryKey, null);
        void navegar("/encontrar");
      },
      () => {
        despachar({ tipo: "sairFalhou" });
        setFalha(FILA.falhaAoSair);
      },
    );
  }

  function entrarDeNovo() {
    if (etapaAtual.current.tipo !== "foraDaFila") {
      return;
    }
    despachar({ tipo: "pediuEntrar" });
    setFalha(null);
    entrarNaFilaComPosicao(localizacao.consentida).then(receberEstado, (erro: unknown) => {
      despachar({ tipo: "leuForaDaFila" });
      setFalha(falhaAoEntrar(erro));
    });
  }

  const estadoDaEspera = etapa.tipo === "naFila" || etapa.tipo === "saindo" ? etapa.estado : null;
  const vazio = estadoDaEspera?.situacao === "AGUARDANDO_COMPATIVEL";
  const esperaTipica = vazio && movimento !== null ? movimento.esperaTipicaMinutos : null;
  const textosDoStatus =
    estadoDaEspera !== null
      ? textosDaEspera(estadoDaEspera, avisosAtivos)
      : grupo === "abrindo"
        ? [FILA.pareado]
        : etapa.tipo === "foraDaFila" && etapa.motivo === "assentoPerdido"
          ? [FILA.assentoPerdido]
          : [];
  const avisoDaConexao =
    conexao === "substituido"
      ? FILA.substituido
      : conexao === "reconectando" && instavelHaTempo
        ? FILA.conexaoInstavel
        : null;

  return (
    <>
      <title>{grupo === "abrindo" ? FILA.tituloDaAbaPareado : FILA.tituloDaAba}</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        {FILA.titulo}
      </h1>

      <div className="mt-(--e-6) grid gap-(--e-4) justify-items-start">
        <div role="status" data-testid="estado-da-fila" className="w-full max-w-[52ch]">
          {/* A região viva fica sempre no layout (sem display:none), senão o leitor pode não anunciar. */}
          {textosDoStatus.length > 0 && (
            <div className="grid gap-(--e-2) px-(--e-4) py-(--e-4) border-l-4 border-ambar rounded-(--raio) bg-noite-950">
              {textosDoStatus.map((texto, i) => (
                <p key={texto} className={i === 0 ? "m-0 text-marfim text-[1.125rem] leading-[1.5]" : DICA}>
                  {texto}
                </p>
              ))}
            </div>
          )}
        </div>

        {estadoDaEspera !== null && (
          <>
            {vazio && !avisosAtivos && ativarAvisos(setAvisosAtivos)}
            <div className="grid gap-(--e-1)">
              <p className={DICA}>{textoDoTempoNaFila((agora - Date.parse(estadoDaEspera.desde)) / 1000)}</p>
              {esperaTipica !== null && <p className={DICA}>{textoDaEsperaTipica(esperaTipica)}</p>}
            </div>
            <button
              type="button"
              className={BOTAO_SECUNDARIO}
              aria-disabled={etapa.tipo === "saindo" ? true : undefined}
              onClick={sair}
            >
              {etapa.tipo === "saindo" ? FILA.saindo : FILA.sairDaFila}
            </button>
          </>
        )}

        {grupo === "fora" && (
          <>
            <p ref={avisoDeFora} tabIndex={-1} className={`${NOTA} ${FOCAVEL_POR_SCRIPT}`}>
              {FILA.foraDaFila}
            </p>
            <button
              type="button"
              className={BOTAO_PRIMARIO}
              aria-disabled={etapa.tipo === "entrando" ? true : undefined}
              onClick={entrarDeNovo}
            >
              {etapa.tipo === "entrando" ? ENCONTRAR.entrando : FILA.entrarDeNovo}
            </button>
          </>
        )}

        <div ref={alerta} role="alert" tabIndex={-1} className={ALERTA}>
          {falha !== null && <p className="m-0">{falha}</p>}
        </div>

        <div role="status">{avisoDaConexao !== null && <p className={NOTA}>{avisoDaConexao}</p>}</div>
        {conexao === "substituido" && (
          <button
            type="button"
            className={BOTAO_SECUNDARIO}
            onClick={() => {
              canal.retomar();
            }}
          >
            {FILA.usarEstaAba}
          </button>
        )}
      </div>
    </>
  );
}
