import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ContaIndisponivelTela } from "./ContaIndisponivelTela";
import { guardarContaIndisponivel } from "./estadoIndisponivel";

afterEach(() => {
  vi.unstubAllGlobals();
  sessionStorage.clear();
});

function responderVersoes(contato = "suporte@duora.exemplo") {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>((entrada) =>
      entrada === "/api/legal/versoes"
        ? Promise.resolve(
            new Response(
              JSON.stringify({
                termos: { versao: "2026-11-23" },
                privacidade: { versao: "2026-11-23" },
                contato,
                encarregado: { nome: "responsável", email: "encarregado@duora.exemplo" },
              }),
              { headers: { "Content-Type": "application/json" } },
            ),
          )
        : Promise.resolve(new Response(null, { status: 404 })),
    ),
  );
}

describe("ContaIndisponivelTela", () => {
  it("suspensaMostraTextoNeutroEContatoSemLinksProtegidos", async () => {
    responderVersoes("ajuda@duora.exemplo");

    render(<ContaIndisponivelTela situacao="SUSPENSA" />);

    expect(screen.getByRole("heading", { level: 1, name: "Conta indisponível" })).toBeInTheDocument();
    expect(
      await screen.findByText(
        "Sua conta está suspensa enquanto analisamos uma denúncia. Se tiver dúvidas, escreva para ajuda@duora.exemplo.",
      ),
    ).toBeInTheDocument();
    const links = screen.getAllByRole("link");
    expect(links).toHaveLength(1);
    expect(links[0]).toHaveAttribute("href", "/");
    expect(links[0]).toHaveTextContent("Voltar ao terraço");
    expect(screen.queryByRole("link", { name: /perfil|encontrar|conex/i })).not.toBeInTheDocument();
  });

  it("suspensaTemFallbackEleganteEnquantoContatoCarrega", () => {
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>(() => new Promise<Response>(() => undefined)),
    );

    render(<ContaIndisponivelTela situacao="SUSPENSA" />);

    expect(screen.getByText("Sua conta está suspensa enquanto analisamos uma denúncia.")).toBeInTheDocument();
    expect(screen.queryByText(/\{contato\}/)).not.toBeInTheDocument();
  });

  it("banidaComMotivoMostraEncerramentoMotivoERevisao", async () => {
    responderVersoes("ajuda@duora.exemplo");

    render(<ContaIndisponivelTela situacao="BANIDA" motivo="Spam ou tentativa de golpe." />);

    expect(screen.getByText("Sua conta foi encerrada por violar os termos de uso.")).toBeInTheDocument();
    expect(screen.getByText("Motivo: Spam ou tentativa de golpe.")).toBeInTheDocument();
    expect(
      await screen.findByText(
        "Enviamos ao seu e-mail um link para pedir revisão. Se achar que foi um engano, escreva para ajuda@duora.exemplo.",
      ),
    ).toBeInTheDocument();
    const links = screen.getAllByRole("link");
    expect(links).toHaveLength(1);
    expect(links[0]).toHaveAttribute("href", "/");
  });

  it("banidaSemMotivoOmiteLinhaDeMotivo", () => {
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>(() => new Promise<Response>(() => undefined)),
    );

    render(<ContaIndisponivelTela situacao="BANIDA" />);

    expect(screen.getByText("Sua conta foi encerrada por violar os termos de uso.")).toBeInTheDocument();
    expect(screen.queryByText(/^Motivo:/)).not.toBeInTheDocument();
    expect(screen.getByText("Enviamos ao seu e-mail um link para pedir revisão.")).toBeInTheDocument();
  });

  it("leDetalhesDoSessionStorageSemPiiNaUrl", async () => {
    responderVersoes("suporte@duora.exemplo");
    guardarContaIndisponivel({ situacao: "BANIDA", motivo: "Assédio ou ofensa a outra pessoa." });

    render(<ContaIndisponivelTela />);

    expect(await screen.findByText("Sua conta foi encerrada por violar os termos de uso.")).toBeInTheDocument();
    expect(screen.getByText("Motivo: Assédio ou ofensa a outra pessoa.")).toBeInTheDocument();
  });
});
