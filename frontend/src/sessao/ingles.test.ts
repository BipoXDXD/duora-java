import { describe, expect, it, vi } from "vitest";
import { type Api, ErroApi, type Resposta } from "../api/cliente";
import type { GanchosDoPolling } from "../api/polling";
import type { CenarioFront } from "../cenario/tipos";
import type { Visao } from "../dominio/visao";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { cenarioEmIngles } from "../teste/cenarioEmIngles";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import type { EscolhaDaVez } from "./novidade";
import type { EstadoDaSessao } from "./tipos";

const TERRACO = cenarioEmIngles(cenarioDoTerraco());
const PRAIA = cenarioEmIngles(cenarioDaPraia());
/** As visões daqui têm as peças do terraço; da praia bastam o id e os textos. */
const CENARIOS: [nome: string, cenario: CenarioFront, local: string][] = [
  ["terraço", TERRACO, "on the terrace"],
  ["praia", { ...TERRACO, id: PRAIA.id, textos: PRAIA.textos }, "on the beach"],
];

const ABERTURA = { ativa: true, voceTocou: false, outroTocou: false, acesa: false };
const NADA_ESCOLHIDO: EscolhaDaVez = { selecionada: null, enviando: null };

function visao(mudancas: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true },
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: null, lugaresPermitidos: [], bloqueio: null },
      { peca: "banco", assento: "B", lugar: null },
    ],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 4 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
    ...mudancas,
  };
}

const NOITE = visao({ fase: "REVELADO" });

describe("textos da sessão em inglês", () => {
  it("todo texto do catálogo", async () => {
    const catalogo = await importarEmIngles(() => import("./textos"));

    expect(portuguesEm(textosDe(catalogo).join("\n"))).toEqual([]);
  });

  it.each(CENARIOS)("a chegada da outra pessoa (%s)", async (_nome, c, local) => {
    const { novidade } = await importarEmIngles(() => import("./novidade"));
    const antes = visao({ fase: "AGUARDANDO_PAR", parceiro: null });

    expect(novidade(c, antes, visao(), false)).toBe(`Bruno joined you ${local}. Choose your first items.`);
    expect(novidade(c, antes, visao({ abertura: ABERTURA }), false)).toBe(`Bruno joined you ${local}.`);
  });

  it.each([
    [TERRACO, "The lanterns are lit."],
    [PRAIA, "The torches are lit."],
  ])("a abertura acesa", async (c, texto) => {
    const { novidade } = await importarEmIngles(() => import("./novidade"));
    const acesa = visao({ abertura: { ...ABERTURA, ativa: false, acesa: true } });

    expect(novidade(c, visao({ abertura: ABERTURA }), acesa, false)).toBe(texto);
  });

  it("as mudanças do outro lado", async () => {
    const { novidade, textoSinalEnviado, textoSinalRecebido } = await importarEmIngles(() => import("./novidade"));
    const confirmada = visao({ prontos: { voce: true, parceiro: false } });

    expect(novidade(TERRACO, visao(), NOITE, false)).toBe("You both confirmed. Look up at the sky.");
    expect(novidade(TERRACO, NOITE, visao(), false)).toBe("Bruno agreed. Back to setting up.");
    expect(novidade(TERRACO, { ...NOITE, ajuste: { deAssento: "A" } }, NOITE, false)).toBe(
      "Bruno would rather keep tonight as it is.",
    );
    expect(novidade(TERRACO, { ...NOITE, ajuste: { deAssento: "B" } }, NOITE, false)).toBe(
      "Bruno canceled the request.",
    );
    expect(novidade(TERRACO, confirmada, visao(), false)).toBe(
      "The scene changed, so your confirmation was undone. Confirm again whenever you're ready.",
    );
    expect(novidade(TERRACO, visao(), visao({ prontos: { voce: false, parceiro: true } }), false)).toBe(
      "Bruno confirmed this scene.",
    );
    expect(textoSinalRecebido(TERRACO, visao(), { peca: "manta", deAssento: "B", lugar: "L2" })).toBe(
      "Bruno suggested moving the blanket to the front left.",
    );
    expect(textoSinalEnviado(TERRACO, visao(), "banco", "C1")).toBe(
      "You suggested that Bruno move the blanket to the front left.",
    );
  });

  it.each(CENARIOS)("a instrução da vez (%s)", async (_nome, c, local) => {
    const { instrucao } = await importarEmIngles(() => import("./novidade"));
    const colocada = visao({ pecas: [{ peca: "telescopio", assento: "A", lugar: "C1" }] });

    expect(instrucao(c, visao(), NADA_ESCOLHIDO)).toBe(`Choose one of your items, then a spot ${local}.`);
    expect(instrucao(c, colocada, NADA_ESCOLHIDO)).toBe("Choose your second item or rearrange the ones you've placed.");
    expect(instrucao(c, visao(), { ...NADA_ESCOLHIDO, enviando: "pecas" })).toBe("Sending…");
    expect(instrucao(c, NOITE, NADA_ESCOLHIDO)).toBe("Look up.");
    expect(instrucao(c, visao(), { ...NADA_ESCOLHIDO, selecionada: "telescopio" })).toBe(
      "Choose where the blanket goes: on either side. Press Esc to cancel.",
    );
    expect(instrucao(c, visao(), { ...NADA_ESCOLHIDO, sugerindo: "banco", sufixoCancelar: "" })).toBe(
      "Choose a better spot for Bruno's blanket.",
    );
    expect(instrucao(c, visao({ prontos: { voce: true, parceiro: false } }), NADA_ESCOLHIDO)).toBe(
      "Waiting for Bruno to confirm the same scene.",
    );
    expect(instrucao(c, visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), NADA_ESCOLHIDO)).toBe(
      "Everything's in place. Once you both confirm, the sky goes dark.",
    );
  });
});

const resposta = (v: Visao): Resposta => ({ naoMudou: false, visao: v, etag: '"v"' });

/** Uma sessão em inglês, com a API e o polling falsos; `avisos` junta tudo o que o leitor de tela ouviria. */
async function sessaoEmIngles(cenario: CenarioFront, api: Partial<Api>, acesso: "legado" | "conta", convite?: string) {
  const { criarSessao, ErroApi: ErroApiEmIngles } = await importarEmIngles(async () => ({
    ...(await import("./sessao")),
    ...(await import("../api/cliente")),
  }));
  const pendente = () => new Promise<Resposta>(() => undefined);
  const avisos: string[] = [];
  let ganchos: GanchosDoPolling | null = null;
  const sessao = criarSessao({
    api: {
      criarSala: pendente,
      entrar: pendente,
      obterSala: pendente,
      moverPeca: pendente,
      sinalizar: pendente,
      marcarPronto: pendente,
      pedirAjuste: pendente,
      tocarAbertura: pendente,
      recusarAjuste: pendente,
      pedirEncerramento: pendente,
      responderEncerramento: pendente,
      sair: pendente,
      ...api,
    },
    acesso,
    convite: convite ?? null,
    cenario,
    aviso: {
      avisar: (texto) => void avisos.push(texto),
      avisarComDetalhe: (fixo, variavel) => void avisos.push(fixo, variavel),
    },
    criarPolling: (_api, recebidos) => {
      ganchos = recebidos;
      return { iniciar: vi.fn(), parar: vi.fn(), consultarAgora: vi.fn(), aceitar: vi.fn() };
    },
  });
  sessao.iniciar();
  const doPolling = (): GanchosDoPolling => {
    if (ganchos === null) {
      throw new Error("polling não foi criado");
    }
    return ganchos;
  };
  return { sessao, avisos, doPolling, ErroApi: ErroApiEmIngles };
}

/** O que a tela sem sala diz. */
function textosDaTela(estado: EstadoDaSessao): string[] {
  return estado.tela === "encontro-indisponivel" ? [estado.titulo, estado.texto] : [];
}

describe("avisos da sessão em inglês", () => {
  it("a peça retirada, a confirmação desfeita e o lugar ocupado", async () => {
    const colocada = visao({
      pecas: [{ peca: "manta", assento: "A", lugar: "L1", lugaresPermitidos: ["L2"], bloqueio: null }],
    });
    const { sessao, avisos, doPolling } = await sessaoEmIngles(
      TERRACO,
      {
        moverPeca: () => Promise.resolve(resposta(visao({ versao: 4 }))),
        marcarPronto: () => Promise.resolve(resposta(visao({ versao: 5 }))),
      },
      "legado",
    );
    doPolling().aoReceber(colocada);

    await sessao.escolherPeca("manta", true);
    await sessao.escolherLugar("L2", "taken");
    await sessao.retirar();
    await sessao.confirmar();

    expect(avisos).toContain("This spot is taken. Choose another one.");
    expect(avisos).toContain("You moved the blanket back to your items.");
    expect(avisos).toContain("Confirmation undone. Take your time adjusting.");
    expect(portuguesEm(avisos.join("\n"))).toEqual([]);
  });

  it("a queda e a volta da conexão", async () => {
    const { avisos, doPolling, ErroApi: Erro } = await sessaoEmIngles(TERRACO, {}, "legado");

    doPolling().aoFalhar(new Erro({ status: 0, codigo: "REDE" }), 4000);
    doPolling().aoRecuperar();

    expect(avisos).toEqual(["Can't reach the server.", "Trying again in 4 s.", "You're back online."]);
  });

  it.each([
    [TERRACO, "You joined Bruno's terrace."],
    [PRAIA, "You joined Bruno's beach hangout."],
  ])("a entrada pelo convite", async (cenario, texto) => {
    const {
      sessao,
      avisos,
      doPolling,
      ErroApi: Erro,
    } = await sessaoEmIngles(cenario, { entrar: () => Promise.resolve(resposta(visao())) }, "legado", "abc");
    doPolling().aoFalhar(new Erro({ status: 401, codigo: "SEM_ASSENTO" }), null);

    await sessao.enviarApelido("Ana");

    expect(avisos).toContain(texto);
  });

  it.each<["sem-encontro" | "falha"]>([["sem-encontro"], ["falha"]])("o encontro indisponível: %s", async (motivo) => {
    const { sessao, doPolling } = await sessaoEmIngles(TERRACO, {}, "conta");

    if (motivo === "falha") {
      doPolling().aoFalhar(new ErroApi({ status: 0, codigo: "REDE" }), 4000);
    } else {
      doPolling().aoSemEncontro?.();
    }

    expect(textosDaTela(sessao.obter())).toEqual(
      motivo === "falha"
        ? ["We couldn't load the hangout.", "Check your connection and try again."]
        : ["You're not in a hangout yet.", "Meet someone or open an invite to get started."],
    );
  });
});
