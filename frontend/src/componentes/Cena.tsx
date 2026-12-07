// A cena integra o overlay DOM semântico (overlay.ts) com o motor WebGL2 carregado sob demanda
// (motor3d/criarMotor3D.ts). O chunk inicial nunca importa Three.js estaticamente.

import {
  useEffect,
  useEffectEvent,
  useImperativeHandle,
  useLayoutEffect,
  useRef,
  useState,
  type Ref,
  type RefObject,
} from "react";
import { criarMeteoros, type Meteoros } from "../cena/meteoros";
import { criarOverlay, type MarcasDaCena, type OverlayImperativo } from "../cena/overlay";
import type { CenarioFront } from "../cenario/tipos";
import type { Momento } from "../dominio/dados";
import type { Visao } from "../dominio/visao";
import type { EstadoWebGL, MotorCena3D } from "../motor3d/tipos";

export type { MarcasDaCena } from "../cena/overlay";

export interface CenaRef {
  /** Foca o primeiro lugar livre; diz se havia algum. */
  focarPrimeiroLugar(): boolean;
  /** Foca o botão da peça na cena; diz se ela está lá. */
  focarPeca(peca: string): boolean;
}

export interface PropsCena {
  visao: Visao | null;
  marcas: MarcasDaCena;
  enviando: boolean;
  momento: Momento;
  /** Lado dos meteoros/ondas na revelação; null quando nenhuma peça colocada os traz. */
  ladoMeteoros: string | null;
  cenario: CenarioFront;
  aoEscolherPeca: (peca: string, minha: boolean) => void;
  aoEscolherLugar: (lugar: string, bloqueio: string | null) => void;
  aoTocarAbertura: () => void;
  aoMeteoro: () => void;
  aoFicarPronta?: () => void;
  ref?: Ref<CenaRef>;
}

function elemento<T>(ref: RefObject<T | null>): T {
  if (ref.current === null) {
    throw new Error("Elemento da cena ausente no efeito");
  }
  return ref.current;
}

function seletorEquivalente({ peca, lugar, abertura }: DOMStringMap, tag: string): string {
  if (abertura !== undefined) {
    return `${tag}[data-abertura]`;
  }
  if (lugar) {
    return `${tag}[data-lugar="${lugar}"]`;
  }
  return `${tag}[data-peca="${peca ?? ""}"]`;
}

function lembrarFoco(camadas: readonly HTMLElement[]): () => void {
  const ativo = document.activeElement;
  const camada = camadas.find((c) => ativo instanceof HTMLElement && ativo.isConnected && c.contains(ativo));
  if (!(ativo instanceof HTMLElement) || camada === undefined) {
    return () => {};
  }
  const seletor = seletorEquivalente(ativo.dataset, ativo.localName);
  return () => {
    if (document.activeElement && document.activeElement !== document.body) {
      return;
    }
    camada.querySelector<HTMLElement>(seletor)?.focus();
  };
}

export function Cena({
  visao,
  marcas,
  enviando,
  momento,
  ladoMeteoros,
  cenario,
  aoEscolherPeca,
  aoEscolherLugar,
  aoTocarAbertura,
  aoMeteoro,
  aoFicarPronta,
  ref,
}: PropsCena) {
  const refMeteoros = useRef<HTMLDivElement>(null);
  const refPalco = useRef<HTMLDivElement>(null);
  const refCanvas = useRef<HTMLCanvasElement>(null);
  const refPecas = useRef<HTMLDivElement>(null);
  const refLugares = useRef<HTMLDivElement>(null);
  const overlay = useRef<OverlayImperativo | null>(null);
  const motor = useRef<MotorCena3D | null>(null);
  const meteoros = useRef<Meteoros | null>(null);

  const [modoCena, setModoCena] = useState<EstadoWebGL>("carregando");
  const [cenaPronta, setCenaPronta] = useState(false);

  const { selecionada, sugerindo, destaques } = marcas;

  const estadoAtualRef = useRef({
    visao,
    marcas: { selecionada, sugerindo, destaques },
    momento,
    ladoMeteoros,
  });
  useLayoutEffect(() => {
    estadoAtualRef.current = {
      visao,
      marcas: { selecionada, sugerindo, destaques },
      momento,
      ladoMeteoros,
    };
  });

  const escolherPeca = useEffectEvent(aoEscolherPeca);
  const escolherLugar = useEffectEvent(aoEscolherLugar);
  const tocarAbertura = useEffectEvent(aoTocarAbertura);
  const avisarMeteoro = useEffectEvent(aoMeteoro);
  const avisarPronta = useEffectEvent(() => {
    setCenaPronta(true);
    aoFicarPronta?.();
  });

  useImperativeHandle(
    ref,
    () => ({
      focarPrimeiroLugar: () => overlay.current?.focarPrimeiroLugar() ?? false,
      focarPeca: (peca) => overlay.current?.focarPeca(peca) ?? false,
    }),
    [],
  );

  useLayoutEffect(() => {
    const movimentoReduzido = window.matchMedia("(prefers-reduced-motion: reduce)");
    const instancia = criarMeteoros(elemento(refMeteoros), {
      aoMeteoro: () => {
        avisarMeteoro();
      },
      movimentoReduzido: () => movimentoReduzido.matches,
    });
    const aoMudarPreferencia = () => {
      instancia.reiniciar();
      motor.current?.atualizarMovimentoReduzido();
    };
    movimentoReduzido.addEventListener("change", aoMudarPreferencia);
    meteoros.current = instancia;
    return () => {
      movimentoReduzido.removeEventListener("change", aoMudarPreferencia);
      instancia.limpar();
      meteoros.current = null;
    };
  }, []);

  useLayoutEffect(() => {
    overlay.current = criarOverlay({
      palco: elemento(refPalco),
      camadaPecas: elemento(refPecas),
      camadaLugares: elemento(refLugares),
      cenario,
      aoEscolherPeca: (peca, minha) => {
        escolherPeca(peca, minha);
      },
      aoEscolherLugar: (lugar, bloqueio) => {
        escolherLugar(lugar, bloqueio);
      },
      aoTocarAbertura: () => {
        tocarAbertura();
      },
    });
    return () => {
      overlay.current = null;
    };
  }, [cenario]);

  useEffect(() => {
    let cancelado = false;
    let instancia: MotorCena3D | null = null;
    const canvas = elemento(refCanvas);
    const conteiner = elemento(refPalco);
    const movimentoReduzido = window.matchMedia("(prefers-reduced-motion: reduce)");

    void import("../motor3d/criarMotor3D").then(({ criarMotor3D }) => {
      if (cancelado) {
        return;
      }
      const atual = estadoAtualRef.current;
      instancia = criarMotor3D({
        canvas,
        conteiner,
        cenario,
        momentoInicial: atual.momento,
        ladoEventoInicial: atual.ladoMeteoros,
        movimentoReduzido: () => movimentoReduzido.matches,
        aoProjetar: (posicoes) => {
          overlay.current?.reposicionar(posicoes);
        },
        aoEventoPeriodico: () => {
          avisarMeteoro();
        },
        aoFicarPronto: () => {
          avisarPronta();
        },
        aoMudarEstadoWebGL: (estado) => {
          if (!cancelado) {
            setModoCena(estado);
          }
        },
      });
      motor.current = instancia;
      const visaoCena = atual.visao !== null && atual.visao.fase !== "AGUARDANDO_PAR" ? atual.visao : null;
      instancia.atualizarVisao(visaoCena, atual.marcas);
    });

    return () => {
      cancelado = true;
      instancia?.destruir();
      motor.current = null;
    };
  }, [cenario]);

  useLayoutEffect(() => {
    const atual = overlay.current;
    if (atual === null) {
      return;
    }
    const devolverFoco = lembrarFoco([elemento(refPecas), elemento(refLugares)]);
    if (visao === null || visao.fase === "AGUARDANDO_PAR") {
      atual.limpar();
      motor.current?.atualizarVisao(null, { selecionada, sugerindo, destaques });
    } else {
      atual.desenhar(visao, { selecionada, sugerindo, destaques });
      motor.current?.atualizarVisao(visao, { selecionada, sugerindo, destaques });
    }
    devolverFoco();
  }, [cenario, visao, selecionada, sugerindo, destaques]);

  useLayoutEffect(() => {
    elemento(refPalco).dataset.enviando = String(enviando);
  }, [enviando]);

  useLayoutEffect(() => {
    motor.current?.atualizarMomento(momento);
    if (momento === "noite") {
      meteoros.current?.mostrar(ladoMeteoros);
    } else {
      meteoros.current?.limpar();
    }
    motor.current?.atualizarLadoEvento(ladoMeteoros);
  }, [momento, ladoMeteoros]);

  return (
    <section className="cena" aria-labelledby="cena-titulo">
      <h2 id="cena-titulo" className="so-leitor">
        {cenario.textos.tituloCena}
      </h2>
      <div className="ceu" aria-hidden="true"></div>
      <div className="meteoros" id="meteoros" ref={refMeteoros} aria-hidden="true"></div>
      <div className="palco" id="palco" ref={refPalco} data-modo-cena={modoCena} data-cena-pronta={String(cenaPronta)}>
        <canvas className="canvas-3d" ref={refCanvas} aria-hidden="true" />
        <img className="poster-fallback" src={cenario.urlPoster(momento)} alt="" aria-hidden="true" />
        <div className="camada-pecas" id="pecas" ref={refPecas}></div>
        <div className="camada-lugares" id="lugares" ref={refLugares}></div>
      </div>
    </section>
  );
}
