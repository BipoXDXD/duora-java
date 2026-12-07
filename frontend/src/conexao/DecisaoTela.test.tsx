import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { enviarDecisao } from "../api/decisao";
import { obterSituacaoFeedback } from "../api/feedback";
import type { Canal } from "../eventos/canal";
import { DecisaoTela } from "./DecisaoTela";

vi.mock("../api/decisao", async () => {
  const real = await vi.importActual<typeof import("../api/decisao")>("../api/decisao");
  return { ...real, enviarDecisao: vi.fn() };
});

vi.mock("../api/feedback", async () => {
  const real = await vi.importActual<typeof import("../api/feedback")>("../api/feedback");
  return { ...real, obterSituacaoFeedback: vi.fn().mockResolvedValue({ pode: false }) };
});

function canalFalso() {
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const canal: Canal = {
    assinar: (nome, fn) => {
      const conjunto = assinantes.get(nome) ?? new Set();
      conjunto.add(fn as (dados: unknown) => void);
      assinantes.set(nome, conjunto);
      return () => {
        conjunto.delete(fn as (dados: unknown) => void);
      };
    },
    aoReconectar: () => () => undefined,
    aoMudarEstado: () => () => undefined,
    estado: () => "conectado",
    retomar: () => undefined,
  };
  return {
    canal,
    emitir: (nome: string, dados: unknown) => {
      for (const fn of assinantes.get(nome) ?? []) {
        fn(dados);
      }
    },
  };
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("DecisaoTela", () => {
  it.each([
    { rotulo: "Sim, quero me conectar", escolha: "SIM" },
    { rotulo: "Agora não", escolha: "NAO" },
    { rotulo: "Topo outro encontro antes de decidir", escolha: "OUTRO_ENCONTRO" },
  ])("mesmaMensagemParaQualquerResposta ($escolha)", async ({ rotulo, escolha }) => {
    const usuario = userEvent.setup();
    vi.mocked(enviarDecisao).mockResolvedValueOnce(undefined);
    const { canal } = canalFalso();

    render(
      <DecisaoTela
        encontroId="enc-1"
        apelido="Bia"
        inicial={{ minhaResposta: null, prazo: "2026-11-23T12:00:00Z" }}
        canalEventos={canal}
        aoSair={vi.fn()}
      />,
    );

    expect(screen.getByRole("button", { name: "Sair" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Denunciar" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Bloquear" })).toBeVisible();

    await usuario.click(screen.getByRole("button", { name: rotulo }));

    expect(enviarDecisao).toHaveBeenCalledWith("enc-1", escolha, expect.any(String));
    expect(await screen.findByText("Resposta registrada. Se for mútuo, Bia aparece nas suas conexões.")).toBeVisible();
  });

  it("conexaoCriadaMostraVocesSeConectaram", async () => {
    const usuario = userEvent.setup();
    vi.mocked(enviarDecisao).mockResolvedValueOnce(undefined);
    const { canal, emitir } = canalFalso();

    render(
      <DecisaoTela
        encontroId="enc-1"
        apelido="Bia"
        inicial={{ minhaResposta: null, prazo: "2026-11-23T12:00:00Z" }}
        canalEventos={canal}
        aoSair={vi.fn()}
      />,
    );

    await usuario.click(screen.getByRole("button", { name: "Sim, quero me conectar" }));
    act(() => {
      emitir("conexao.criada", { conexaoId: "con-1", apelido: "Bia", fotoBorradaUrl: null });
    });

    expect(await screen.findByRole("heading", { name: "Vocês se conectaram." })).toBeVisible();
    expect(screen.getByRole("link", { name: "Ver conexões" })).toHaveAttribute("href", "/conexoes");
  });

  it("exibeFeedbackAposDecisaoQuandoElegivelEPermitePular", async () => {
    const usuario = userEvent.setup();
    vi.mocked(enviarDecisao).mockResolvedValueOnce(undefined);
    vi.mocked(obterSituacaoFeedback).mockResolvedValueOnce({ pode: true });
    const { canal } = canalFalso();

    render(
      <DecisaoTela
        encontroId="enc-2"
        apelido="Bia"
        inicial={{ minhaResposta: null, prazo: "2026-11-23T12:00:00Z" }}
        canalEventos={canal}
        aoSair={vi.fn()}
      />,
    );

    await usuario.click(screen.getByRole("button", { name: "Agora não" }));

    expect(
      await screen.findByRole("heading", { name: "Você gostaria de fazer algo assim de novo com alguém?" }),
    ).toBeVisible();

    await usuario.click(screen.getByRole("button", { name: "Pular" }));

    expect(
      screen.queryByRole("heading", { name: "Você gostaria de fazer algo assim de novo com alguém?" }),
    ).not.toBeInTheDocument();
  });

  it("silenciaFalhaNaConsultaDeFeedbackSemBloquearATela", async () => {
    vi.mocked(obterSituacaoFeedback).mockRejectedValueOnce(new Error("falha de rede"));
    const { canal } = canalFalso();

    render(
      <DecisaoTela
        encontroId="enc-3"
        apelido="Bia"
        inicial={{ minhaResposta: "SIM", prazo: "2026-11-23T12:00:00Z" }}
        canalEventos={canal}
        aoSair={vi.fn()}
      />,
    );

    expect(await screen.findByText("Resposta registrada. Se for mútuo, Bia aparece nas suas conexões.")).toBeVisible();
    expect(
      screen.queryByRole("heading", { name: "Você gostaria de fazer algo assim de novo com alguém?" }),
    ).not.toBeInTheDocument();
  });
});
