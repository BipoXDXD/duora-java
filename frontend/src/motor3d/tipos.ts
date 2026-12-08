import type { Momento, Ponto } from "../dominio/dados";
import type { Visao } from "../dominio/visao";
import type { CenarioFront } from "../cenario/tipos";
import type { MarcasDaCena } from "../cena/overlay";

export type EstadoWebGL = "carregando" | "pronto" | "fallback" | "contexto_perdido";

export interface OpcoesMotor3D {
  canvas: HTMLCanvasElement;
  conteiner: HTMLElement;
  cenario: CenarioFront;
  momentoInicial: Momento;
  ladoEventoInicial: string | null;
  inicioCargaMs?: number;
  movimentoReduzido: () => boolean;
  aoProjetar: (posicoes: Readonly<Record<string, Ponto>>) => void;
  aoEventoPeriodico: () => void;
  aoFicarPronto: () => void;
  aoMudarEstadoWebGL?: (estado: EstadoWebGL) => void;
}

export interface MotorCena3D {
  atualizarVisao(visao: Visao | null, marcas: MarcasDaCena): void;
  atualizarMomento(momento: Momento): void;
  atualizarLadoEvento(lado: string | null): void;
  atualizarMovimentoReduzido(): void;
  destruir(): void;
}
