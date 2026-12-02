import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { SairDoEncontro } from "./SairDoEncontro";

describe("SairDoEncontro", () => {
  it("sairPedeConfirmacao", async () => {
    const aoConfirmar = vi.fn();
    render(<SairDoEncontro aoConfirmar={aoConfirmar} />);

    const sair = screen.getByRole("button", { name: "Sair" });
    expect(sair).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("group")).not.toBeInTheDocument();

    await userEvent.click(sair);

    expect(sair).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByText("Sair agora? Você vai direto para a sua decisão.")).toBeVisible();
    await userEvent.click(screen.getByRole("button", { name: "Continuar" }));
    expect(screen.queryByRole("group")).not.toBeInTheDocument();
    expect(sair).toHaveFocus();
    expect(aoConfirmar).not.toHaveBeenCalled();

    await userEvent.click(sair);
    await userEvent.click(screen.getByRole("button", { name: "Sair agora" }));
    expect(aoConfirmar).toHaveBeenCalledOnce();
  });

  it("escFechaConfirmacaoSemPropagarEDevolveFoco", async () => {
    const aoConfirmar = vi.fn();
    const noDocumento = vi.fn();
    document.addEventListener("keydown", noDocumento);
    render(<SairDoEncontro aoConfirmar={aoConfirmar} />);

    const sair = screen.getByRole("button", { name: "Sair" });
    await userEvent.click(sair);
    screen.getByRole("button", { name: "Continuar" }).focus();
    await userEvent.keyboard("{Escape}");
    document.removeEventListener("keydown", noDocumento);

    expect(screen.queryByRole("group")).not.toBeInTheDocument();
    expect(sair).toHaveFocus();
    expect(noDocumento).not.toHaveBeenCalled();
    expect(aoConfirmar).not.toHaveBeenCalled();
  });

  it("duranteEnvioIgnoraCliques", async () => {
    const aoConfirmar = vi.fn();
    render(<SairDoEncontro enviando aoConfirmar={aoConfirmar} />);

    await userEvent.click(screen.getByRole("button", { name: "Sair" }));
    expect(screen.queryByRole("group")).not.toBeInTheDocument();
    expect(aoConfirmar).not.toHaveBeenCalled();
  });

  it("duranteEnvioComConfirmacaoAbertaMantemConfirmacaoEDesabilitaAcoes", async () => {
    const aoConfirmar = vi.fn();
    const { rerender } = render(<SairDoEncontro aoConfirmar={aoConfirmar} />);

    await userEvent.click(screen.getByRole("button", { name: "Sair" }));
    rerender(<SairDoEncontro enviando aoConfirmar={aoConfirmar} />);

    const grupo = screen.getByRole("group", { name: "Sair agora? Você vai direto para a sua decisão." });
    const continuar = screen.getByRole("button", { name: "Continuar" });
    const enviando = screen.getByRole("button", { name: "Enviando…" });
    expect(continuar).toHaveAttribute("aria-disabled", "true");
    expect(enviando).toHaveAttribute("aria-disabled", "true");

    await userEvent.click(continuar);
    await userEvent.click(enviando);
    continuar.focus();
    await userEvent.keyboard("{Escape}");

    expect(grupo).toBeVisible();
    expect(aoConfirmar).not.toHaveBeenCalled();
  });
});
