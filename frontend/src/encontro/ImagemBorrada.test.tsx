import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ImagemBorrada } from "./ImagemBorrada";

const IMAGEM = {
  id: "11111111-1111-4000-8000-111111111111",
  urlBorrada: "/api/encontro/imagens/11111111-1111-4000-8000-111111111111/borrada",
  urlNitida: "/api/encontro/imagens/11111111-1111-4000-8000-111111111111/nitida",
  largura: 800,
  altura: 1200,
};

describe("ImagemBorrada", () => {
  it("imagemChegaBorradaEToqueMostraNitida", async () => {
    const usuario = userEvent.setup();
    const aoDenunciar = vi.fn();
    render(<ImagemBorrada imagem={IMAGEM} minha={false} aoDenunciar={aoDenunciar} />);

    const img = screen.getByRole("img");
    expect(img).toHaveAttribute("src", IMAGEM.urlBorrada);

    await usuario.click(screen.getByRole("button", { name: "Ver imagem" }));
    expect(img).toHaveAttribute("src", IMAGEM.urlNitida);
    expect(screen.queryByRole("button", { name: "Ver imagem" })).not.toBeInTheDocument();

    await usuario.click(screen.getByRole("button", { name: "Denunciar imagem" }));
    expect(aoDenunciar).toHaveBeenCalledWith(IMAGEM.id);
  });
});
