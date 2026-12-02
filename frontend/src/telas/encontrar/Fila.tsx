import { useQueryClient } from "@tanstack/react-query";
import { useEffect, useEffectEvent, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useLoaderData, useNavigate } from "react-router";
import { conferirEncontro } from "../../api/encontros";
import { lerEstadoNaFila, lerPareado, obterFila, sairDaFila, type EstadoNaFila } from "../../api/fila";
import { ErroHttp } from "../../api/http";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO, DICA, FOCAVEL_POR_SCRIPT, TITULO_DA_CASCA } from "../../componentes/estilos";
import { canal as canalDaAba, type Canal } from "../../eventos/canal";
import { useAoReconectar, useEstadoDaConexao, useEvento } from "../../eventos/useEvento";
import { situacaoDosAvisos, type SituacaoDosAvisos } from "../../notificacao/avisos";
import { consultaDaFila, esquecerASessao } from "../../rotas/consultas";
import type { DadosDaFila } from "../../rotas/rotas";
import { useFocoNaChegada } from "../../rotas/useFocoNaChegada";
import { textoDeEspera } from "../conta/textos";
import { AtivarAvisos } from "./AtivarAvisos";
import { entrarNaFilaComPosicao } from "./entrarNaFila";
import { avancar, etapaInicial, type EtapaDaFila, type EventoDaFila } from "./etapasDaFila";
import { textoDaEsperaTipica, textoDaVaga, textoDoTempoNaFila } from "./liquidez";
import { ENCONTRAR, FILA } from "./textos";

/** De quanto em quanto tempo o "Na fila há" anda. */
const PASSO_DO_CRONOMETRO_MS = 15_000;
/** Quedas curtas não assustam: o aviso de conexão instável só depois disso. */
const AVISO_DE_INSTABILIDADE_MS = 3_000;
/** Primeira espera depois de um assento que falhou com o par de pé; dobra a cada tentativa. */
const BASE_DO_ASSENTO_MS = 2_000;
/** duora.pareamento.prazo-para-entrar: depois disso o servidor desfaz o par e avisa por fila.estado. */
const PRAZO_PARA_ENTRAR_MS = 60_000;
/** A recuperação também precisa sair de abrindo se a leitura ficar presa na rede. */
const PRAZO_DA_RECUPERACAO_MS = 10_000;
/** Uma nova leitura quando o GET da reconexão falha. */
const NOVA_LEITURA_MS = 3_000;
/** Espera padrão quando o 429 chega sem Retry-After. */
const ESPERA_PADRAO_S = 60;

const NOTA = "m-0 text-[1.0625rem] leading-[1.5] text-marfim max-w-[46ch]";
const ALERTA = [
  "grid gap-(--e-1) justify-items-start text-[0.9375rem] leading-[1.45] text-coral empty:hidden",
  "focus:not-focus-visible:[outline:none]",
].join(" ");

export interface PropsDaFila {
  /** O canal SSE (o da aba, por padrão; os testes passam um em memória). */
  canal?: Canal;
  /** Se o servidor oferece avisos e se este navegador já os ativou. */
  lerSituacaoDosAvisos?: () => Promise<SituacaoDosAvisos>;
  /**
   * O que oferece ativar os avisos no estado vazio (o AtivarAvisos); `aoMudar(true)` troca o texto
   * do vazio pelo dos avisos ativos.
   */
  ativarAvisos?: (aoMudar: (ativos: boolean) => void) => ReactNode;
}

const botaoDeAvisos = (aoMudar: (ativos: boolean) => void): ReactNode => <AtivarAvisos aoMudar={aoMudar} />;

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
function textosDaEspera(estado: EstadoNaFila, avisos: SituacaoDosAvisos | null): string[] {
  if (estado.situacao === "AGUARDANDO_VAGA" && estado.posicao !== null) {
    return [textoDaVaga(estado.posicao, estado.estimativaMinutos)];
  }
  return avisos === "ativos"
    ? [FILA.vazioComAvisos, FILA.limiteDosAvisos]
    : [avisos === "inativos" ? FILA.vazioSemAvisos : FILA.vazioSemPush];
}

/**
 * A espera na fila contínua, com o estado dito sem enfeite. Os eventos fila.estado e fila.pareado
 * movem a tela; a cada reconexão do canal o GET corrige o que se perdeu na queda. Com o par, pede
 * a confirmação da conta uma vez e abre o encontro (fora da casca). O estado fica numa região viva; o tempo na
 * fila, que anda sozinho, fica fora dela para não falar a cada 15 s.
 */
export function Fila({
  canal = canalDaAba,
  lerSituacaoDosAvisos = situacaoDosAvisos,
  ativarAvisos = botaoDeAvisos,
}: PropsDaFila): ReactElement {
  const { fila, movimento, localizacao } = useLoaderData<DadosDaFila>();
  const clienteDeConsulta = useQueryClient();
  const navegar = useNavigate();
  const [etapa, setEtapa] = useState(() => etapaInicial(fila));
  // A etapa de agora, sem esperar o render: é a trava síncrona contra o duplo toque e o par repetido.
  const etapaAtual = useRef(etapa);
  const [falha, setFalha] = useState<string | null>(null);
  const [avisos, setAvisos] = useState<SituacaoDosAvisos | null>(null);
  const [agora, setAgora] = useState(() => Date.now());
  const [instavelHaTempo, setInstavelHaTempo] = useState(false);
  const novaTentativa = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const novaLeitura = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  /** As tentativas do assento do par atual: o backoff e o prazo contam a partir da primeira. */
  const tentativas = useRef<{ encontroId: string; inicio: number; feitas: number } | null>(null);
  /** O par cujo assento espera a rede voltar (o GET depois da falha nem respondeu). */
  const esperandoARede = useRef<string | null>(null);
  const montada = useRef(false);
  const sessaoExpirada = useRef(false);
  const titulo = useRef<HTMLHeadingElement>(null);
  const avisoDeFora = useRef<HTMLParagraphElement>(null);
  const alerta = useRef<HTMLDivElement>(null);
  const caixaDosAvisos = useRef<HTMLDivElement>(null);
  const conexao = useEstadoDaConexao(canal);
  useFocoNaChegada(titulo);

  function podeContinuar(): boolean {
    return montada.current && !sessaoExpirada.current;
  }

  function tratarSessaoExpirada(erro: unknown): boolean {
    if (!(erro instanceof ErroHttp) || erro.status !== 401) {
      return false;
    }
    if (podeContinuar()) {
      sessaoExpirada.current = true;
      clearTimeout(novaTentativa.current);
      clearTimeout(novaLeitura.current);
      esperandoARede.current = null;
      esquecerASessao(clienteDeConsulta);
      void navegar("/entrar", { replace: true });
    }
    return true;
  }

  function despachar(evento: EventoDaFila): EtapaDaFila {
    const proxima = avancar(etapaAtual.current, evento);
    if (proxima !== etapaAtual.current) {
      etapaAtual.current = proxima;
      setEtapa(proxima);
    }
    return proxima;
  }

  /** Entra na etapa pelo evento e, se ela acabou de virar pareado, confere o encontro da conta. */
  function receber(evento: EventoDaFila) {
    if (!podeContinuar()) {
      return;
    }
    const antes = etapaAtual.current;
    const proxima = despachar(evento);
    if (proxima !== antes && proxima.tipo === "pareado") {
      void abrirOEncontro(proxima.encontroId);
    }
  }

  /** Só pede se a etapa ainda for este par, parado: um evento pode ter desfeito o par no meio. */
  async function abrirOEncontro(encontroId: string) {
    const atual = etapaAtual.current;
    if (!podeContinuar() || atual.tipo !== "pareado" || atual.encontroId !== encontroId) {
      return;
    }
    if (tentativas.current?.encontroId !== encontroId) {
      tentativas.current = { encontroId, inicio: Date.now(), feitas: 0 };
    }
    despachar({ tipo: "pediuAssento" });
    try {
      await conferirEncontro(encontroId);
      if (!podeContinuar()) {
        return;
      }
      // Página inteira: o encontro usa seu transporte autenticado, fora da casca.
      location.assign("/encontro");
      return;
    } catch (erro: unknown) {
      if (!podeContinuar() || tratarSessaoExpirada(erro)) {
        return;
      }
      // O GET abaixo diz o que aconteceu com o par.
    }
    let lida: EstadoNaFila | null | "semResposta";
    try {
      lida = await obterFila(AbortSignal.timeout(PRAZO_DA_RECUPERACAO_MS));
    } catch (erro: unknown) {
      if (!podeContinuar() || tratarSessaoExpirada(erro)) {
        return;
      }
      lida = "semResposta";
    }
    if (!podeContinuar()) {
      return;
    }
    const proxima = despachar({ tipo: "assentoFalhou", fila: lida });
    if (proxima.tipo !== "pareado" || !podeContinuar()) {
      return;
    }
    if (lida === "semResposta") {
      // A volta da rede (aoReconectar, online) tenta já; o timer cobre o canal estável, que não
      // reconecta.
      esperandoARede.current = proxima.encontroId;
    }
    tentarDeNovoDepois(proxima.encontroId);
  }

  /**
   * Backoff exponencial com jitter (2 s, 4 s, 8 s…, cada um entre a metade e o inteiro). Para quando
   * passaria do prazo de entrada: aí o servidor desfaz o par e o fila.estado move a tela.
   */
  function tentarDeNovoDepois(encontroId: string) {
    const doPar = tentativas.current;
    if (!podeContinuar() || doPar?.encontroId !== encontroId) {
      return;
    }
    const espera = BASE_DO_ASSENTO_MS * 2 ** doPar.feitas * (0.5 + Math.random() / 2);
    if (Date.now() - doPar.inicio + espera > PRAZO_PARA_ENTRAR_MS) {
      return;
    }
    doPar.feitas += 1;
    // Uma espera por vez: a da tentativa anterior (se a rede voltou antes dela) sai de cena.
    clearTimeout(novaTentativa.current);
    novaTentativa.current = setTimeout(() => {
      void abrirOEncontro(encontroId);
    }, espera);
  }

  /** A rede voltou: o assento que esperava por ela sai de novo. */
  function retomarOAssento() {
    if (!podeContinuar()) {
      return;
    }
    const encontroId = esperandoARede.current;
    if (encontroId !== null) {
      esperandoARede.current = null;
      void abrirOEncontro(encontroId);
    }
  }

  function receberEstado(estado: EstadoNaFila) {
    if (!podeContinuar()) {
      return;
    }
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
  function relerAFila(tentarDeNovo: boolean) {
    if (!podeContinuar()) {
      return;
    }
    obterFila().then(
      (lida) => {
        if (!podeContinuar()) {
          return;
        }
        if (lida === null) {
          clienteDeConsulta.setQueryData(consultaDaFila.queryKey, null);
          receber({ tipo: "leuForaDaFila" });
        } else {
          receberEstado(lida);
        }
      },
      (erro: unknown) => {
        if (!podeContinuar() || tratarSessaoExpirada(erro)) {
          return;
        }
        // Sem resposta: mais uma leitura; depois, a próxima reconexão.
        if (tentarDeNovo && podeContinuar()) {
          novaLeitura.current = setTimeout(() => {
            relerAFila(false);
          }, NOVA_LEITURA_MS);
        }
      },
    );
  }

  useAoReconectar(() => {
    retomarOAssento();
    relerAFila(true);
  }, canal);

  const aoVoltarARede = useEffectEvent(retomarOAssento);
  useEffect(() => {
    const ouvinte = () => {
      aoVoltarARede();
    };
    window.addEventListener("online", ouvinte);
    return () => {
      window.removeEventListener("online", ouvinte);
    };
  }, []);

  // O loader já pode trazer o par (PAREADO): o assento sai na montagem.
  const aoMontar = useEffectEvent(() => {
    const inicial = etapaAtual.current;
    if (inicial.tipo === "pareado") {
      void abrirOEncontro(inicial.encontroId);
    }
    lerSituacaoDosAvisos().then(
      (situacao) => {
        if (podeContinuar()) setAvisos(situacao);
      },
      () => {
        if (podeContinuar()) setAvisos("inativos");
      },
    );
  });
  useEffect(() => {
    montada.current = true;
    aoMontar();
    return () => {
      // Desmontada, nada mais é agendado (um pedido no ar checa isto antes de agendar).
      montada.current = false;
      clearTimeout(novaTentativa.current);
      clearTimeout(novaLeitura.current);
    };
  }, []);

  const grupo = grupoDa(etapa);
  const esperando = grupo === "espera";

  useEffect(() => {
    if (!esperando) {
      return;
    }
    const id = setInterval(() => {
      if (podeContinuar()) setAgora(Date.now());
    }, PASSO_DO_CRONOMETRO_MS);
    return () => {
      clearInterval(id);
    };
  }, [esperando]);

  const conferirSessao = useEffectEvent(() => {
    relerAFila(true);
  });
  useEffect(() => {
    if (conexao !== "reconectando") {
      return;
    }
    const id = setTimeout(() => {
      if (!podeContinuar()) {
        return;
      }
      setInstavelHaTempo(true);
      conferirSessao();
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

  /**
   * Ativos, o botão sai de cena; se o foco estava nele, vai para o título, e a região viva diz o novo
   * texto. Uma concessão que chega depois (o foco já em outro lugar) não mexe no foco.
   */
  function aoMudarOsAvisos(ativos: boolean) {
    if (!podeContinuar()) {
      return;
    }
    if (ativos && caixaDosAvisos.current?.contains(document.activeElement)) {
      titulo.current?.focus();
    }
    setAvisos(ativos ? "ativos" : "inativos");
  }

  function sair() {
    if (!podeContinuar() || etapaAtual.current.tipo !== "naFila") {
      return;
    }
    despachar({ tipo: "pediuSair" });
    setFalha(null);
    sairDaFila().then(
      () => {
        if (!podeContinuar()) {
          return;
        }
        despachar({ tipo: "saiu" });
        clienteDeConsulta.setQueryData(consultaDaFila.queryKey, null);
        void navegar("/encontrar");
      },
      (erro: unknown) => {
        if (!podeContinuar() || tratarSessaoExpirada(erro)) {
          return;
        }
        despachar({ tipo: "sairFalhou" });
        setFalha(FILA.falhaAoSair);
      },
    );
  }

  function entrarDeNovo() {
    if (!podeContinuar() || etapaAtual.current.tipo !== "foraDaFila") {
      return;
    }
    despachar({ tipo: "pediuEntrar" });
    setFalha(null);
    entrarNaFilaComPosicao(localizacao.consentida).then(receberEstado, (erro: unknown) => {
      if (!podeContinuar() || tratarSessaoExpirada(erro)) {
        return;
      }
      despachar({ tipo: "leuForaDaFila" });
      setFalha(falhaAoEntrar(erro));
    });
  }

  const estadoDaEspera = etapa.tipo === "naFila" || etapa.tipo === "saindo" ? etapa.estado : null;
  const vazio = estadoDaEspera?.situacao === "AGUARDANDO_COMPATIVEL";
  const esperaTipica = vazio && movimento !== null ? movimento.esperaTipicaMinutos : null;
  const textosDoStatus =
    estadoDaEspera !== null
      ? textosDaEspera(estadoDaEspera, avisos)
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
        <div role="status" aria-label={FILA.estado} className="w-full max-w-[52ch]">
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
            {vazio && avisos === "inativos" && <div ref={caixaDosAvisos}>{ativarAvisos(aoMudarOsAvisos)}</div>}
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
              if (podeContinuar()) canal.retomar();
            }}
          >
            {FILA.usarEstaAba}
          </button>
        )}
      </div>
    </>
  );
}
