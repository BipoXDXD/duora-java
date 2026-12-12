import type { CenarioFront } from "../cenario/tipos";

const LOCAIS: Record<string, string> = { praia: "beach", terraco: "terrace" };

/** O cenário com textos de teste em inglês no lugar dos do JSON, para procurar português só na tela. */
export function cenarioEmIngles(base: CenarioFront): CenarioFront {
  const local = LOCAIS[base.id] ?? "scene";
  return {
    ...base,
    textos: {
      noLocal: `On the ${local}`,
      retirar: `Take off the ${local}`,
      tituloCena: "Scene",
      acaoAbertura: "Light yours",
      pronto: "Ready to look up",
    },
    peca: (id) => ({ ...base.peca(id), nome: "Blanket", artigo: "the blanket" }),
    lugar: () => ({ nome: "front left" }),
    zona: () => ({ descricao: "Goes on a side", instrucao: "on either side", checklist: "{nome} in the center" }),
    legenda: () => ({ titulo: "One night", texto: "You made this together." }),
    frasesDeRelacao: () => [],
  };
}
