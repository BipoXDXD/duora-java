import { describe, expect, it } from "vitest";
import cenarioPraiaJson from "../../../src/main/resources/static/assets/cenarios/praia/cenario.json?raw";
import cenaPraiaJson from "../../../src/main/resources/static/assets/cenarios/praia/cena/cena3d.json?raw";
import { lerCenario } from "../cenario/ler";
import type { Visao, VisaoAbertura } from "../dominio/visao";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { instrucao, novidade, textoSinalEnviado, textoSinalRecebido } from "./novidade";

const CENARIO = cenarioDoTerraco();
const PRAIA = lerCenario(JSON.parse(cenarioPraiaJson) as unknown, JSON.parse(cenaPraiaJson) as unknown, "praia");

const BRUNO = { assento: "B", nome: "Bruno", conectado: true } as const;

function visao(mudancas: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: BRUNO,
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: null },
      { peca: "manta", assento: "A", lugar: null },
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

const ABERTURA_ATIVA: VisaoAbertura = { ativa: true, voceTocou: false, outroTocou: false, acesa: false };

describe("novidade", () => {
  it("sinal novo do parceiro", () => {
    const agora = visao({ sinal: { peca: "manta", deAssento: "B", lugar: "L2" } });

    expect(novidade(CENARIO, visao(), agora, false)).toBe("Bruno sugeriu mover a manta: frente, à esquerda.");
  });

  it("novidadeDoSinalCitaODestino", () => {
    const deBruno = visao({
      voce: { assento: "B", nome: "Bruno" },
      parceiro: { assento: "A", nome: "Ana", conectado: true },
    });
    const agora = { ...deBruno, sinal: { peca: "lanterna", deAssento: "A", lugar: "R1" } } as const;

    expect(novidade(CENARIO, deBruno, agora, false)).toBe("Ana sugeriu mover a lanterna: fundo, à direita.");
  });

  it("sinal que chega com a revelação não esconde o aviso da noite", () => {
    const noite = visao({ fase: "REVELADO", sinal: { peca: "manta", deAssento: "B", lugar: "L2" } });

    expect(novidade(CENARIO, visao(), noite, false)).toBe("Vocês confirmaram. Olhem o céu.");
  });

  it("o mesmo sinal para outro lugar é novidade", () => {
    const antes = visao({ sinal: { peca: "manta", deAssento: "B", lugar: "L2" } });
    const agora = visao({ sinal: { peca: "manta", deAssento: "B", lugar: "R1" } });

    expect(novidade(CENARIO, antes, agora, false)).toBe("Bruno sugeriu mover a manta: fundo, à direita.");
  });

  it("o próprio sinal não é novidade", () => {
    const agora = visao({ sinal: { peca: "banco", deAssento: "A", lugar: "C1" } });

    expect(novidade(CENARIO, visao(), agora, false)).toBeNull();
  });

  it("parceiro entrou", () => {
    const antes = visao({ fase: "AGUARDANDO_PAR", parceiro: null });

    expect(novidade(CENARIO, antes, visao(), false)).toBe("Bruno entrou no terraço. Escolham as primeiras peças.");
  });

  it("vocês confirmaram", () => {
    expect(novidade(CENARIO, visao(), visao({ fase: "REVELADO" }), false)).toBe("Vocês confirmaram. Olhem o céu.");
  });

  it("aceiteVistoPorQuemPediu", () => {
    const pedido = visao({ fase: "REVELADO", ajuste: { deAssento: "A" } });

    expect(novidade(CENARIO, pedido, visao(), false)).toBe("Bruno aceitou. De volta à montagem.");
  });

  it("pedidoDoParceiroChegaComoNovidade", () => {
    const noite = visao({ fase: "REVELADO" });

    expect(novidade(CENARIO, noite, { ...noite, ajuste: { deAssento: "B" } }, false)).toBe(
      "Bruno quer ajustar a composição.",
    );
  });

  it("recusaVistaPorQuemPediu", () => {
    const noite = visao({ fase: "REVELADO" });

    expect(novidade(CENARIO, { ...noite, ajuste: { deAssento: "A" } }, noite, false)).toBe(
      "Bruno prefere manter esta noite.",
    );
  });

  it("pedidoCanceladoPeloParceiro", () => {
    const noite = visao({ fase: "REVELADO" });

    expect(novidade(CENARIO, { ...noite, ajuste: { deAssento: "B" } }, noite, false)).toBe("Bruno cancelou o pedido.");
  });

  it("pedidoFeitoEmOutraAbaChegaComoEspera", () => {
    const noite = visao({ fase: "REVELADO" });

    expect(novidade(CENARIO, noite, { ...noite, ajuste: { deAssento: "A" } }, false)).toBe("Esperando Bruno aceitar.");
  });

  it("pedidoEQuedaDoParceiroNoMesmoPollingSaemJuntos", () => {
    const noite = visao({ fase: "REVELADO" });
    const pedidoEQueda = { ...noite, ajuste: { deAssento: "B" }, parceiro: { ...BRUNO, conectado: false } } as const;

    expect(novidade(CENARIO, noite, pedidoEQueda, false)).toBe(
      "Bruno quer ajustar a composição. Bruno ficou sem sinal.",
    );
  });

  it("aceiteDaPropriaPessoaNaoViraNovidadeDoParceiro", () => {
    const pedidoDoBruno = visao({
      fase: "REVELADO",
      ajuste: { deAssento: "B" },
      prontos: { voce: true, parceiro: true },
    });

    expect(novidade(CENARIO, pedidoDoBruno, visao(), true)).toBeNull();
  });

  it("recusaDaPropriaPessoaNaoViraNovidadeDoParceiro", () => {
    const noite = visao({ fase: "REVELADO", prontos: { voce: true, parceiro: true } });

    expect(novidade(CENARIO, { ...noite, ajuste: { deAssento: "B" } }, noite, true)).toBeNull();
  });

  it("confirmação desfeita pela mudança", () => {
    const antes = visao({ prontos: { voce: true, parceiro: false } });

    expect(novidade(CENARIO, antes, visao(), false)).toBe(
      "A composição mudou e sua confirmação foi desfeita. Confirme de novo quando quiser.",
    );
  });

  it("o parceiro confirmou, junto com a peça que ele moveu", () => {
    const agora = visao({
      prontos: { voce: false, parceiro: true },
      pecas: [{ peca: "banco", assento: "B", lugar: "C1" }],
    });

    expect(novidade(CENARIO, visao(), agora, false)).toBe(
      "Bruno colocou o banco: centro, à esquerda. Bruno confirmou esta composição.",
    );
  });

  it("visão da própria ação só conta as peças do parceiro", () => {
    const antes = visao({ fase: "AGUARDANDO_PAR", parceiro: null });

    expect(novidade(CENARIO, antes, visao(), true)).toBeNull();
  });

  it("nada mudou", () => {
    expect(novidade(CENARIO, visao(), visao(), false)).toBeNull();
  });
});

describe("novidade: abertura", () => {
  it("lanternasAcesasAnunciam", () => {
    const antes = visao({ abertura: { ...ABERTURA_ATIVA, outroTocou: true } });
    const agora = visao({ abertura: { ativa: false, voceTocou: true, outroTocou: true, acesa: true } });

    expect(novidade(CENARIO, antes, agora, false)).toBe("As lanternas acenderam.");
  });

  it("lanternasAcesasPeloProprioToqueTambemAnunciam", () => {
    const antes = visao({ abertura: { ...ABERTURA_ATIVA, outroTocou: true } });
    const agora = visao({ abertura: { ativa: false, voceTocou: true, outroTocou: true, acesa: true } });

    expect(novidade(CENARIO, antes, agora, true)).toBe("As lanternas acenderam.");
  });

  it("aberturaPeloTempoNaoAnuncia", () => {
    const antes = visao({ abertura: { ...ABERTURA_ATIVA, voceTocou: true } });
    const agora = visao({ abertura: { ativa: false, voceTocou: false, outroTocou: false, acesa: false } });

    expect(novidade(CENARIO, antes, agora, false)).toBeNull();
  });

  it("lanternasJaAcesasNaoAnunciamDeNovo", () => {
    const acesa = visao({ abertura: { ativa: false, voceTocou: false, outroTocou: false, acesa: true } });

    expect(novidade(CENARIO, acesa, { ...acesa, versao: 4 }, false)).toBeNull();
  });

  it("parceiroEntrouDuranteAAberturaNaoPedePecas", () => {
    const antes = visao({ fase: "AGUARDANDO_PAR", parceiro: null });

    expect(novidade(CENARIO, antes, visao({ abertura: ABERTURA_ATIVA }), false)).toBe("Bruno entrou no terraço.");
  });
});

describe("instrucao", () => {
  it("duranteAAberturaSemInstrucao", () => {
    expect(instrucao(CENARIO, visao({ abertura: ABERTURA_ATIVA }), { selecionada: null, enviando: null })).toBe("");
  });

  it("duranteOEnvioDoToqueContinuaSemInstrucao", () => {
    expect(instrucao(CENARIO, visao({ abertura: ABERTURA_ATIVA }), { selecionada: null, enviando: "abertura" })).toBe(
      "",
    );
  });

  it("depoisDaAberturaAInstrucaoVolta", () => {
    const concluida = visao({ abertura: { ...ABERTURA_ATIVA, ativa: false, acesa: true } });

    expect(instrucao(CENARIO, concluida, { selecionada: null, enviando: null })).toBe(
      "Escolha uma das suas peças e depois um lugar no terraço.",
    );
  });

  it("durante um envio", () => {
    expect(instrucao(CENARIO, visao(), { selecionada: null, enviando: "pecas" })).toBe("Enviando…");
  });

  it("revelado", () => {
    expect(instrucao(CENARIO, visao({ fase: "REVELADO" }), { selecionada: null, enviando: null })).toBe(
      "Olhem para cima.",
    );
  });

  it("peça central selecionada", () => {
    expect(instrucao(CENARIO, visao(), { selecionada: "telescopio", enviando: null })).toBe(
      "Escolha onde o telescópio fica: na área de observação, no centro. Esc cancela.",
    );
  });

  it("peça lateral selecionada", () => {
    expect(instrucao(CENARIO, visao(), { selecionada: "manta", enviando: null })).toBe(
      "Escolha onde a manta fica: em um lugar lateral. Esc cancela.",
    );
  });

  it("sem sufixo de cancelar (toque), a instrução da seleção não cita o Esc", () => {
    expect(instrucao(CENARIO, visao(), { selecionada: "manta", enviando: null, sufixoCancelar: "" })).toBe(
      "Escolha onde a manta fica: em um lugar lateral.",
    );
  });

  it("você já confirmou", () => {
    expect(
      instrucao(CENARIO, visao({ prontos: { voce: true, parceiro: false } }), { selecionada: null, enviando: null }),
    ).toBe("Esperando Bruno confirmar a mesma composição.");
  });

  it("você já confirmou, sem parceiro", () => {
    expect(
      instrucao(CENARIO, visao({ parceiro: null, prontos: { voce: true, parceiro: false } }), {
        selecionada: null,
        enviando: null,
      }),
    ).toBe("Esperando a outra pessoa confirmar a mesma composição.");
  });

  it("tudo no lugar", () => {
    expect(
      instrucao(CENARIO, visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), {
        selecionada: null,
        enviando: null,
      }),
    ).toBe("Tudo no lugar. Quando vocês confirmarem, o céu escurece.");
  });

  it("nenhuma peça sua no terraço", () => {
    expect(instrucao(CENARIO, visao(), { selecionada: null, enviando: null })).toBe(
      "Escolha uma das suas peças e depois um lugar no terraço.",
    );
  });

  it("alguma peça sua já no terraço", () => {
    const agora = visao({ pecas: [{ peca: "telescopio", assento: "A", lugar: "C1" }] });

    expect(instrucao(CENARIO, agora, { selecionada: null, enviando: null })).toBe(
      "Escolha sua segunda peça ou reorganize as que já colocou.",
    );
  });
});

describe("textos do sinal sem parceiro na visão", () => {
  // A invariante diz que há parceiro quando há sinal; se ela quebrar, o texto não diz "undefined".
  it("quemSugeriu", () => {
    expect(textoSinalEnviado(CENARIO, visao({ parceiro: null }), "lanterna", "R1")).toBe(
      "Você sugeriu que a outra pessoa mova a lanterna: fundo, à direita.",
    );
  });

  it("quemRecebeu", () => {
    expect(
      textoSinalRecebido(CENARIO, visao({ parceiro: null }), { peca: "lanterna", deAssento: "B", lugar: "R1" }),
    ).toBe("A outra pessoa sugeriu mover a lanterna: fundo, à direita.");
  });
});

describe("praia: copy especifica do cenario", () => {
  it("anuncia tochas e entrada na praia na abertura e montagem", () => {
    const antesAbertura = visao({ abertura: { ...ABERTURA_ATIVA, outroTocou: true } });
    const acesa = visao({ abertura: { ativa: false, voceTocou: true, outroTocou: true, acesa: true } });
    expect(novidade(PRAIA, antesAbertura, acesa, false)).toBe("As tochas acenderam.");

    const antesPar = visao({ fase: "AGUARDANDO_PAR", parceiro: null });
    expect(novidade(PRAIA, antesPar, visao({ abertura: ABERTURA_ATIVA }), false)).toBe("Bruno entrou na praia.");
    expect(novidade(PRAIA, antesPar, visao(), false)).toBe("Bruno entrou na praia. Escolham as primeiras peças.");
  });

  it("instrui a escolher um lugar na praia quando nao ha pecas", () => {
    expect(instrucao(PRAIA, visao(), { selecionada: null, enviando: null })).toBe(
      "Escolha uma das suas peças e depois um lugar na praia.",
    );
  });
});
