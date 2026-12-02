import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { MensagemComLinks } from "./MensagemComLinks";

describe("MensagemComLinks", () => {
  it("linkMostraDominioEmDestaque", () => {
    render(
      <MensagemComLinks
        segmentos={[
          { tipo: "TEXTO", texto: "veja ", url: null, dominio: null },
          { tipo: "LINK", texto: "https://exemplo.com/a", url: "https://exemplo.com/a", dominio: "exemplo.com" },
          { tipo: "TEXTO", texto: ".", url: null, dominio: null },
        ]}
        aoClicarLink={vi.fn()}
      />,
    );

    const botao = screen.getByRole("button", { name: "exemplo.com" });
    expect(botao.querySelector("strong")).toHaveTextContent("exemplo.com");
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("cliqueAbreAvisoENaoNavega", async () => {
    const usuario = userEvent.setup();
    const aoClicar = vi.fn();
    render(
      <MensagemComLinks
        segmentos={[
          { tipo: "LINK", texto: "https://exemplo.com/a", url: "https://exemplo.com/a", dominio: "exemplo.com" },
        ]}
        aoClicarLink={aoClicar}
      />,
    );

    await usuario.click(screen.getByRole("button", { name: "exemplo.com" }));
    expect(aoClicar).toHaveBeenCalledWith({
      url: "https://exemplo.com/a",
      dominio: "exemplo.com",
    });
  });

  it("textoComHtmlApareceComoTexto", () => {
    const html = "<img src=x onerror=alert(1)><b>negrito</b>";
    const { container } = render(
      <MensagemComLinks
        segmentos={[{ tipo: "TEXTO", texto: html, url: null, dominio: null }]}
        aoClicarLink={vi.fn()}
      />,
    );

    expect(screen.getByText(html)).toBeInTheDocument();
    expect(container.querySelector("img")).toBeNull();
    expect(container.querySelector("b")).toBeNull();
  });
});
