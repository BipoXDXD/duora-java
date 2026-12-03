import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ImagensDoEncontro } from "./ImagensDoEncontro";

describe("ImagensDoEncontro", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("desligarSempreVisivelComImagensLigadas", async () => {
    const usuario = userEvent.setup();
    const aoAtualizar = vi.fn();
    const desligado = { voce: false, parceiro: true, habilitadas: false };
    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(
      new Response(JSON.stringify({ imagens: desligado }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );

    render(
      <ImagensDoEncontro
        imagens={{ voce: true, parceiro: true, habilitadas: true }}
        aoAtualizarConsentimento={aoAtualizar}
      />,
    );

    const desligar = screen.getByRole("button", { name: "Desligar imagens" });
    expect(desligar).toBeVisible();
    expect(screen.getByRole("button", { name: "Enviar imagem" })).toBeVisible();

    await usuario.click(desligar);
    expect(aoAtualizar).toHaveBeenCalledWith(desligado);
  });
});
