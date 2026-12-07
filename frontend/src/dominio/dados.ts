// Tipos e medidas 3D da cena; os textos e os nomes de arquivo vêm do cenário (cenario/).

export type Momento = "crepusculo" | "noite";

/** Ponto normalizado (0..1) no palco 2D de fallback. */
export interface Ponto {
  readonly x: number;
  readonly y: number;
}

export type Posicao3D = readonly [number, number, number];

export interface Camera3D {
  readonly pos: Posicao3D;
  readonly alvo: Posicao3D;
  readonly fov: number;
}

export interface Lugar3D {
  readonly pos: Posicao3D;
  readonly fallback: Ponto;
}

export interface Prop3D {
  readonly modelo: string;
  readonly escala: number;
  readonly rotacaoY: number;
  readonly alturaAncora: number;
  readonly rotacaoPorLugar?: Readonly<Record<string, number>>;
}

/** Geometria 3D do cena3d.json: câmeras, parallax, lugares, props e posters de fallback. */
export interface Geometria3D {
  readonly versao: number;
  readonly tema: string;
  readonly camera: {
    readonly desktop: Camera3D;
    readonly mobile: Camera3D;
    readonly parallaxMax: readonly [number, number];
  };
  readonly lugares: Readonly<Record<string, Lugar3D>>;
  readonly props: Readonly<Record<string, Prop3D>>;
  readonly posters: Readonly<Record<Momento, string>>;
}
