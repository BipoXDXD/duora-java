import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { describe, expect, it, vi } from "vitest";
import { AvisoDeImagens } from "./AvisoDeImagens";

function Cenario({ aoPermitir }: { aoPermitir: () => void }): ReactElement {
  const [aberto, definirAberto] = useState(false);
  return (
    <>
      <button
        type="button"
        onClick={() => {
          definirAberto(true);
        }}
      >
        Permitir imagens
      </button>
      <AvisoDeImagens
        aberto={aberto}
        aoPermitir={() => {
          aoPermitir();
          definirAberto(false);
        }}
        aoFechar={() => {
          definirAberto(false);
        }}
      />
    </>
  );
}

describe("AvisoDeImagens", () => {
  it("permitirExigeMarcarEntendi", async () => {
    const usuario = userEvent.setup();
    const aoPermitir = vi.fn();
    render(<Cenario aoPermitir={aoPermitir} />);

    await usuario.click(screen.getByRole("button", { name: "Permitir imagens" }));
    const dialogo = screen.getByRole("dialog", { name: "Permitir envio de imagens" });
    const permitir = within(dialogo).getByRole("button", { name: "Permitir" });

    expect(permitir).toHaveAttribute("aria-disabled", "true");
    await usuario.click(permitir);
    expect(aoPermitir).not.toHaveBeenCalled();

    await usuario.click(within(dialogo).getByRole("checkbox", { name: "Entendi as regras" }));
    expect(permitir).not.toHaveAttribute("aria-disabled");

    await usuario.click(permitir);
    expect(aoPermitir).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();

    await usuario.click(screen.getByRole("button", { name: "Permitir imagens" }));
    const dialogoReaberto = screen.getByRole("dialog", { name: "Permitir envio de imagens" });
    expect(within(dialogoReaberto).getByRole("checkbox", { name: "Entendi as regras" })).not.toBeChecked();
    expect(within(dialogoReaberto).getByRole("button", { name: "Permitir" })).toHaveAttribute("aria-disabled", "true");
  });
});
