// Overlay DOM semântico e acessível da cena (peças, lugares e abertura), sincronizado por
// coordenadas normalizadas [0..1] (projeção 3D→2D no modo WebGL2 ou fallback do cena3d.json).
// Não importa Three.js para manter o bundle inicial abaixo de 100 KB gzip.

import type { AberturaDoCenario, CenarioFront, Efeito } from "../cenario/tipos";
import type { Ponto } from "../dominio/dados";
import { type Assento, sinalDaMontagem, type Visao, type VisaoAbertura, type VisaoPeca } from "../dominio/visao";
import { type CamadaDoEfeito, criarElementosDoEfeito } from "./efeitos";
import { CENA } from "./textos";

export interface OpcoesOverlay {
  palco: HTMLElement;
  camadaPecas: HTMLElement;
  camadaLugares: HTMLElement;
  cenario: CenarioFront;
  aoEscolherPeca: (peca: string, minha: boolean) => void;
  aoEscolherLugar: (lugar: string, bloqueio: string | null) => void;
  aoTocarAbertura: () => void;
}

/** O que a sessão marca na cena além da visão: a peça selecionada, a que você está sugerindo mover e as peças em destaque. */
export interface MarcasDaCena {
  readonly selecionada: string | null;
  readonly sugerindo: string | null;
  readonly destaques: readonly string[];
}

export interface OverlayImperativo {
  desenhar(visao: Visao, marcas: MarcasDaCena): void;
  reposicionar(posicoes: Readonly<Record<string, Ponto>>): void;
  limpar(): void;
  focarPrimeiroLugar(): boolean;
  focarPeca(peca: string): boolean;
}

type PecaColocada = VisaoPeca & { lugar: string };

const LUZ_DA_ABERTURA: readonly Efeito[] = [
  { tipo: "brilho", cor: "#ffc982", largura: 1.2 },
  { tipo: "halo", alturaProjetada: 0.35, largura: 0.45 },
];
const TREMOR_DA_CHAMA: Efeito = { tipo: "tremular" };
const SVG = "http://www.w3.org/2000/svg";
const pct = (fracao: number) => `${(fracao * 100).toFixed(3)}%`;

/** Mão aberta sob uma chama: o gesto de acender, sem palavras. Decorativo (o botão tem nome). */
function criarIconeDeAcender(): SVGSVGElement {
  const svg = document.createElementNS(SVG, "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("aria-hidden", "true");
  svg.setAttribute("class", "icone-acender");
  const chama = document.createElementNS(SVG, "path");
  chama.setAttribute(
    "d",
    "M12 2.5c.7 2.3 3.4 3.8 3.4 6.9a3.4 3.4 0 0 1-6.8 0c0-1.5.8-2.5 1.6-3.4.3 1 .8 1.6 1.4 1.8-.3-1.8-.2-3.5.4-5.3z",
  );
  chama.setAttribute("fill", "currentColor");
  const mao = document.createElementNS(SVG, "path");
  mao.setAttribute(
    "d",
    "M3 15c1.6-.5 3 .1 4 1.1l1.2 1.2h5c.8 0 1.4.6 1.4 1.4H9.4M14.6 17.5l3.4-2.4c.8-.5 1.8-.3 2.2.4.4.6.3 1.4-.2 1.9l-3.6 3.2c-.7.6-1.6 1-2.5 1H8.5L6 20.2H3",
  );
  mao.setAttribute("fill", "none");
  mao.setAttribute("stroke", "currentColor");
  mao.setAttribute("stroke-width", "1.6");
  mao.setAttribute("stroke-linecap", "round");
  mao.setAttribute("stroke-linejoin", "round");
  svg.append(chama, mao);
  return svg;
}

const colocada = (p: VisaoPeca): p is PecaColocada => p.lugar !== null;

export function criarOverlay({
  palco,
  camadaPecas,
  camadaLugares,
  cenario,
  aoEscolherPeca,
  aoEscolherLugar,
  aoTocarAbertura,
}: OpcoesOverlay): OverlayImperativo {
  const { geometria } = cenario;
  let destaquesDesenhados = new Set<string>();
  let lanternasAcesasDesenhadas = false;
  let posicoesAtuais: Readonly<Record<string, Ponto>> = {};

  function pontoDe(lugar: string): Ponto {
    const projetado = Object.hasOwn(posicoesAtuais, lugar) ? posicoesAtuais[lugar] : undefined;
    if (projetado !== undefined) {
      return projetado;
    }
    const entrada = Object.hasOwn(geometria.lugares, lugar) ? geometria.lugares[lugar] : undefined;
    if (entrada === undefined) {
      throw new Error(`Lugar sem posição no cena3d.json: ${lugar}`);
    }
    return entrada.fallback;
  }

  function aplicarPosicao(el: HTMLElement, ponto: Ponto): void {
    el.style.left = pct(ponto.x);
    el.style.top = pct(ponto.y);
  }

  function desenharAbertura(visao: Visao): HTMLElement[] {
    const abertura = cenario.abertura();
    const estado = visao.abertura;
    if (abertura === null || estado === null || visao.fase !== "MONTANDO" || (!estado.ativa && !estado.acesa)) {
      lanternasAcesasDesenhadas = false;
      return [];
    }
    const acender = estado.acesa && !lanternasAcesasDesenhadas;
    lanternasAcesasDesenhadas = estado.acesa;
    const lados: readonly Assento[] = ["A", "B"];
    return lados.map((lado) => criarItemAbertura(abertura, estado, lado, lado === visao.voce.assento, acender));
  }

  function criarItemAbertura(
    abertura: AberturaDoCenario,
    estado: VisaoAbertura,
    lado: Assento,
    minha: boolean,
    acender: boolean,
  ): HTMLElement {
    const lugarId = abertura.lugares[lado];
    const ponto = pontoDe(lugarId);
    const tocou = estado.ativa && (minha ? estado.voceTocou : estado.outroTocou);
    const efeitos = [...(estado.acesa ? LUZ_DA_ABERTURA : []), ...(tocou ? [TREMOR_DA_CHAMA] : [])].flatMap((e) =>
      criarElementosDoEfeito(e, `abertura-${lado}`, ponto),
    );

    const container = document.createElement("div");
    container.className = "lanterna";
    container.dataset.lanterna = lado;
    container.dataset.lugarAncora = lugarId;
    container.dataset.dono = minha ? "voce" : "parceiro";
    if (estado.acesa) {
      container.dataset.acesa = "true";
    }
    if (acender) {
      container.dataset.acender = "true";
    }

    const img = new Image();
    img.src = cenario.urlMiniatura(abertura.modelo);
    img.alt = "";
    img.className = "sprite-lanterna";
    aplicarPosicao(img, ponto);

    container.append(...efeitos.filter((e) => e.camada === "piso").map((e) => e.el), img);
    if (minha && estado.ativa) {
      container.append(criarBotaoAbertura(ponto, lugarId, tocou));
    }
    container.append(...efeitos.filter((e) => e.camada === "frente").map((e) => e.el));
    return container;
  }

  function criarBotaoAbertura(ponto: Ponto, lugarId: string, tocou: boolean): HTMLButtonElement {
    const botao = document.createElement("button");
    botao.type = "button";
    botao.className = "botao-lanterna";
    botao.dataset.abertura = "";
    botao.dataset.lugarAncora = lugarId;
    botao.setAttribute("aria-pressed", String(tocou));
    botao.setAttribute("aria-label", cenario.textos.acaoAbertura);
    aplicarPosicao(botao, ponto);
    botao.append(criarIconeDeAcender());
    botao.addEventListener("click", () => {
      aoTocarAbertura();
    });
    return botao;
  }

  function desenharPecas(visao: Visao, { selecionada, sugerindo, destaques }: MarcasDaCena): void {
    const fragmento = document.createDocumentFragment();
    fragmento.append(...desenharAbertura(visao));
    const colocadas = visao.pecas.filter(colocada);
    colocadas.sort((a, b) => pontoDe(a.lugar).y - pontoDe(b.lugar).y);

    for (const p of colocadas) {
      const ponto = pontoDe(p.lugar);
      const minha = p.assento === visao.voce.assento;
      const dono = minha ? visao.voce.nome : (visao.parceiro?.nome ?? "");

      const efeitos = cenario.revelacao(p.peca).flatMap((e) => criarElementosDoEfeito(e, p.peca, ponto));
      const naCamada = (camada: CamadaDoEfeito) => efeitos.filter((e) => e.camada === camada).map((e) => e.el);
      fragmento.append(...naCamada("piso"));

      const botao = document.createElement("button");
      botao.type = "button";
      botao.className = "peca";
      botao.dataset.peca = p.peca;
      botao.dataset.lugarAncora = p.lugar;
      botao.dataset.dono = minha ? "voce" : "parceiro";
      aplicarPosicao(botao, ponto);

      const sinalizada = sinalDaMontagem(visao)?.peca === p.peca;
      const emDestaque = destaques.includes(p.peca);
      const sugerivel = !minha && (p.destinosSugeriveis?.length ?? 0) > 0;
      const complementos = [
        minha ? CENA.voceColocou : null,
        sinalizada ? CENA.sugeridoMover : null,
        sugerivel ? CENA.ativeParaSugerir : null,
        emDestaque ? CENA.mudouAgora : null,
      ].filter((c): c is string => c !== null);
      botao.setAttribute(
        "aria-label",
        [CENA.pecaNoLugar(cenario.peca(p.peca).nome, dono, cenario.lugar(p.lugar).nome), ...complementos].join(". "),
      );
      if (minha) {
        botao.setAttribute("aria-pressed", String(selecionada === p.peca));
      } else if (sugerivel) {
        botao.setAttribute("aria-pressed", String(sugerindo === p.peca));
      } else {
        botao.setAttribute("aria-disabled", "true");
      }
      if (sinalizada) {
        botao.dataset.sinalizada = "true";
      }
      if (emDestaque) {
        botao.dataset.destaque = "true";
      }

      const img = new Image();
      img.src = cenario.urlMiniatura(p.peca);
      img.alt = "";
      img.className = "sprite-fallback";
      botao.append(img);

      const selo = document.createElement("span");
      selo.className = "selo";
      selo.textContent = minha ? CENA.voce : dono;
      selo.setAttribute("aria-hidden", "true");
      botao.append(selo);

      if (sinalizada) {
        const seloSinal = document.createElement("span");
        seloSinal.className = "selo selo-sinal";
        seloSinal.textContent = CENA.sugeridoMover;
        seloSinal.setAttribute("aria-hidden", "true");
        botao.append(seloSinal);
      }

      if (emDestaque) {
        botao.append(...criarDestaque(!destaquesDesenhados.has(`${p.peca}@${p.lugar}`)));
      }

      botao.addEventListener("click", () => {
        aoEscolherPeca(p.peca, minha);
      });
      fragmento.append(botao, ...naCamada("frente"));
    }
    camadaPecas.replaceChildren(fragmento);
    destaquesDesenhados = new Set(
      colocadas.filter((p) => destaques.includes(p.peca)).map((p) => `${p.peca}@${p.lugar}`),
    );
  }

  function criarDestaque(pulsar: boolean): HTMLElement[] {
    const anel = document.createElement("span");
    anel.className = "anel-destaque";
    if (pulsar) {
      anel.dataset.pulsar = "true";
    }
    anel.setAttribute("aria-hidden", "true");

    const selo = document.createElement("span");
    selo.className = "selo selo-mudou";
    selo.textContent = CENA.mudou;
    selo.setAttribute("aria-hidden", "true");
    return [anel, selo];
  }

  function desenharLugares(visao: Visao, { selecionada, sugerindo }: MarcasDaCena): void {
    camadaLugares.replaceChildren();
    const sinal = sinalDaMontagem(visao);
    const recebido = sinal !== null && sinal.deAssento !== visao.voce.assento ? sinal : null;
    if (recebido) {
      camadaLugares.append(criarLugarSugerido(recebido.lugar));
    }
    if (sugerindo) {
      const doParceiro = visao.pecas.find((p) => p.peca === sugerindo);
      for (const id of doParceiro?.destinosSugeriveis ?? []) {
        camadaLugares.append(criarSugestao(id, sugerindo));
      }
      return;
    }
    if (!selecionada) {
      return;
    }
    const minha = visao.pecas.find((p) => p.peca === selecionada);
    for (const id of minha?.lugaresPermitidos ?? []) {
      camadaLugares.append(criarLugar(id, selecionada, null));
    }
    const zona = cenario.peca(selecionada).zona;
    for (const p of visao.pecas.filter(colocada)) {
      if (p.assento !== visao.voce.assento && cenario.peca(p.peca).zona === zona) {
        camadaLugares.append(
          criarLugar(p.lugar, selecionada, CENA.ocupadoPor(visao.parceiro?.nome ?? CENA.outraPessoa)),
        );
      }
    }
  }

  function posicionarNoLugar(el: HTMLElement, id: string): void {
    el.dataset.lugar = id;
    el.dataset.lugarAncora = id;
    aplicarPosicao(el, pontoDe(id));
  }

  function criarLugarSugerido(id: string): HTMLElement {
    const marca = document.createElement("div");
    marca.className = "lugar-sugerido";
    marca.setAttribute("aria-hidden", "true");
    posicionarNoLugar(marca, id);
    return marca;
  }

  function criarSugestao(id: string, peca: string): HTMLButtonElement {
    const botao = document.createElement("button");
    botao.type = "button";
    botao.className = "lugar";
    botao.dataset.sugestao = "true";
    posicionarNoLugar(botao, id);
    botao.setAttribute("aria-label", CENA.sugerir(cenario.peca(peca).artigo, cenario.lugar(id).nome));
    const etiqueta = document.createElement("span");
    etiqueta.className = "rotulo-lugar";
    etiqueta.textContent = CENA.queTalAqui;
    etiqueta.setAttribute("aria-hidden", "true");
    botao.append(etiqueta);
    botao.addEventListener("click", () => {
      aoEscolherLugar(id, null);
    });
    return botao;
  }

  function criarLugar(id: string, peca: string, bloqueio: string | null): HTMLButtonElement {
    const nomeLugar = cenario.lugar(id).nome;
    const botao = document.createElement("button");
    botao.type = "button";
    botao.className = "lugar";
    posicionarNoLugar(botao, id);
    const rotulo = CENA.colocar(cenario.peca(peca).artigo, nomeLugar);
    if (bloqueio) {
      botao.setAttribute("aria-disabled", "true");
      botao.setAttribute("aria-label", `${nomeLugar}, ${bloqueio}`);
      botao.title = CENA.lugarOcupado(bloqueio);
    } else {
      botao.setAttribute("aria-label", rotulo);
      const etiqueta = document.createElement("span");
      etiqueta.className = "rotulo-lugar";
      etiqueta.textContent = nomeLugar;
      etiqueta.setAttribute("aria-hidden", "true");
      botao.append(etiqueta);
    }
    botao.addEventListener("click", () => {
      aoEscolherLugar(id, bloqueio);
    });
    return botao;
  }

  return {
    desenhar(visao, marcas) {
      const { selecionada, sugerindo } = marcas;
      desenharPecas(visao, marcas);
      desenharLugares(visao, marcas);
      palco.dataset.selecionando = selecionada ? "true" : "false";
      palco.dataset.sugerindo = sugerindo ? "true" : "false";
    },
    reposicionar(posicoes) {
      posicoesAtuais = posicoes;
      for (const camada of [camadaPecas, camadaLugares]) {
        for (const el of camada.querySelectorAll<HTMLElement>("[data-lugar-ancora]")) {
          const lugar = el.dataset.lugarAncora;
          if (!lugar) {
            continue;
          }
          const ponto = pontoDe(lugar);
          if (el.classList.contains("lanterna")) {
            for (const filho of el.querySelectorAll<HTMLElement>(".sprite-lanterna, .botao-lanterna")) {
              aplicarPosicao(filho, ponto);
            }
          } else {
            aplicarPosicao(el, ponto);
          }
        }
      }
    },
    limpar() {
      destaquesDesenhados = new Set();
      lanternasAcesasDesenhadas = false;
      camadaPecas.replaceChildren();
      camadaLugares.replaceChildren();
      palco.dataset.selecionando = "false";
      palco.dataset.sugerindo = "false";
    },
    focarPrimeiroLugar() {
      const lugar = camadaLugares.querySelector<HTMLElement>(".lugar:not([aria-disabled])");
      lugar?.focus();
      return Boolean(lugar);
    },
    focarPeca(peca) {
      const botao = camadaPecas.querySelector<HTMLElement>(`button[data-peca="${peca}"]`);
      botao?.focus();
      return Boolean(botao);
    },
  };
}
