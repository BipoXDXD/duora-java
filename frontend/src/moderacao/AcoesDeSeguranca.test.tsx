import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { bloquear, denunciar, enviarClipe } from "../api/moderacao";
import type { ClipeDeVoz } from "../voz/clipe/ClipeDeVoz";
import { AcoesDeSeguranca } from "./AcoesDeSeguranca";

vi.mock("../api/moderacao", () => ({
  denunciar: vi.fn(),
  bloquear: vi.fn(),
  enviarClipe: vi.fn(),
}));

afterEach(() => {
  vi.clearAllMocks();
});

describe("AcoesDeSeguranca", () => {
  it("acoesSempreVisiveis", async () => {
    const usuario = userEvent.setup();
    vi.mocked(bloquear).mockResolvedValueOnce(undefined);
    const aoSair = vi.fn();
    const aoBloquear = vi.fn();

    render(
      <AcoesDeSeguranca
        contexto={{ tipo: "ENCONTRO", id: "encontro-1" }}
        apelido="Bia"
        aoSair={aoSair}
        aoBloquear={aoBloquear}
      />,
    );

    expect(screen.getByRole("button", { name: "Sair" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Denunciar" })).toBeVisible();
    const botaoBloquear = screen.getByRole("button", { name: "Bloquear" });
    expect(botaoBloquear).toBeVisible();

    await usuario.click(botaoBloquear);
    const dialogo = screen.getByRole("dialog", { name: "Bloquear Bia" });
    expect(within(dialogo).getByText("Bloquear Bia? Vocês não vão se encontrar de novo.")).toBeVisible();

    await usuario.click(within(dialogo).getByRole("button", { name: "Confirmar bloqueio" }));
    expect(bloquear).toHaveBeenCalledWith({ tipo: "ENCONTRO", id: "encontro-1" });
    expect(aoBloquear).toHaveBeenCalledTimes(1);
  });

  it("denunciarExigeMotivo", async () => {
    const usuario = userEvent.setup();
    vi.mocked(denunciar).mockResolvedValueOnce({ registrada: true, id: "denuncia-1" });
    const aoDenunciar = vi.fn();

    render(
      <AcoesDeSeguranca
        contexto={{ tipo: "ENCONTRO", id: "encontro-1" }}
        apelido="Bia"
        aoSair={vi.fn()}
        aoDenunciar={aoDenunciar}
      />,
    );

    await usuario.click(screen.getByRole("button", { name: "Denunciar" }));
    const dialogo = screen.getByRole("dialog", { name: "Denunciar comportamento" });
    const enviar = within(dialogo).getByRole("button", { name: "Enviar denúncia" });

    expect(enviar).toHaveAttribute("aria-disabled", "true");
    await usuario.click(enviar);
    expect(denunciar).not.toHaveBeenCalled();

    await usuario.click(within(dialogo).getByRole("radio", { name: "Assédio ou ofensa" }));
    expect(enviar).not.toHaveAttribute("aria-disabled");

    await usuario.type(within(dialogo).getByRole("textbox"), "  Ofensas no chat  ");
    await usuario.click(enviar);

    expect(denunciar).toHaveBeenCalledWith({
      motivo: "ASSEDIO",
      detalhe: "Ofensas no chat",
      contexto: { tipo: "ENCONTRO", id: "encontro-1" },
      sinal: expect.any(AbortSignal) as AbortSignal,
    });
    expect(aoDenunciar).toHaveBeenCalledTimes(1);
  });

  it("transportaClipeEAoRegistrarNaDenuncia", async () => {
    const usuario = userEvent.setup();
    const audio = new Blob(["wav"], { type: "audio/wav" });
    const clipe: ClipeDeVoz = {
      ligar: () => Promise.resolve(),
      temAudio: () => true,
      exportarWav: () => Promise.resolve(audio),
      descartar: vi.fn(),
    };
    const aoRegistrarDenuncia = vi.fn();
    const aoDenunciar = vi.fn();
    vi.mocked(denunciar).mockResolvedValueOnce({ registrada: true, id: "denuncia-2" });
    vi.mocked(enviarClipe).mockResolvedValueOnce(undefined);

    render(
      <AcoesDeSeguranca
        contexto={{ tipo: "CONEXAO", id: "con-1" }}
        apelido="Bia"
        clipe={clipe}
        aoRegistrarDenuncia={aoRegistrarDenuncia}
        aoSair={vi.fn()}
        aoDenunciar={aoDenunciar}
      />,
    );

    await usuario.click(screen.getByRole("button", { name: "Denunciar" }));
    const dialogo = screen.getByRole("dialog", { name: "Denunciar comportamento" });
    await usuario.click(within(dialogo).getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(
      within(dialogo).getByRole("checkbox", { name: "Enviar os últimos 60 segundos do áudio que recebi" }),
    );
    await usuario.click(within(dialogo).getByRole("button", { name: "Enviar denúncia" }));

    expect(aoRegistrarDenuncia).toHaveBeenCalledTimes(1);
    expect(enviarClipe).toHaveBeenCalledWith("denuncia-2", audio, true, expect.any(AbortSignal));
    expect(aoDenunciar).toHaveBeenCalledTimes(1);
  });
});
