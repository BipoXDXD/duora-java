import { lerCenario } from "../cenario/ler";
import type { CenarioFront } from "../cenario/tipos";

const prop = (modelo: string) => ({ modelo, escala: 1, rotacaoY: 0, alturaAncora: 0.8 });

/** Cenário de duas peças e dois lugares, sem revelação: prova que nada é do terraço. */
export const CENARIO_MINIMO: CenarioFront = lerCenario(
  {
    id: "minimo",
    nome: "Mínimo",
    fundo: "chao",
    textos: {
      noLocal: "Na cena",
      retirar: "Tirar da cena",
      tituloCena: "Mínimo",
      acaoAbertura: "Acender",
      pronto: "Pronto",
    },
    zonas: {
      unica: { descricao: "Vai em qualquer lugar", instrucao: "em qualquer lugar", checklist: "{nome} na cena" },
    },
    lugares: {
      P1: { nome: "primeiro lugar" },
      P2: { nome: "segundo lugar" },
    },
    pecas: {
      pedra: { nome: "Pedra", artigo: "a pedra", assento: "A", zona: "unica", obrigatoria: true },
      folha: { nome: "Folha", artigo: "a folha", assento: "B", zona: "unica", obrigatoria: true },
    },
    sons: {
      ambiente: { volume: 0.35 },
      evento: { som: "meteoro", volume: 0.5 },
      revelacao: { volume: 0.6 },
    },
    legenda: { titulo: "Juntos: {juntos}", texto: "{nomeA} e {nomeB} terminaram." },
  },
  {
    versao: 1,
    tema: "minimo",
    camera: {
      desktop: { pos: [0, 5, 8], alvo: [0, 0.5, 0], fov: 40 },
      mobile: { pos: [0, 6, 10], alvo: [0, 0.5, 0], fov: 44 },
      parallaxMax: [0.1, 0.05],
    },
    lugares: {
      P1: { pos: [-1, 0, 0], fallback: { x: 0.33, y: 0.59 } },
      P2: { pos: [1, 0, 0], fallback: { x: 0.67, y: 0.59 } },
    },
    props: {
      pedra: prop("pedra"),
      folha: prop("folha"),
    },
    posters: {
      crepusculo: "posters/poster-crepusculo.webp",
      noite: "posters/poster-noite.webp",
    },
  },
  "minimo",
);
