import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { ConteudoRevisado } from "./ConteudoRevisado";

describe("ConteudoRevisado", () => {
  it("linkNoPainelNaoEClicavelEHostFicaEmNegrito", () => {
    const { container } = render(
      <ConteudoRevisado
        denunciaId="den-1"
        conteudo={{
          disponivel: true,
          contexto: "ENCONTRO",
          cenario: null,
          itens: [
            {
              id: "msg-1",
              tipo: "MENSAGEM",
              segmentos: [
                { tipo: "TEXTO", texto: "Veja ", dominio: null },
                {
                  tipo: "LINK",
                  texto: "https://banco.com@golpe.example/x",
                  dominio: "golpe.example",
                },
              ],
              imagemId: null,
              criadoEm: "2026-12-06T00:00:00Z",
            },
          ],
        }}
      />,
    );

    expect(container.querySelectorAll("a[href]")).toHaveLength(0);
    const strong = screen.getByText("golpe.example");
    expect(strong.tagName).toBe("STRONG");
  });

  it("imagemComecaBorradaETrocaParaNitidaAoClicar", async () => {
    render(
      <ConteudoRevisado
        denunciaId="den-1"
        conteudo={{
          disponivel: true,
          contexto: "ENCONTRO",
          cenario: null,
          itens: [
            {
              id: "img-item",
              tipo: "IMAGEM",
              segmentos: [],
              imagemId: "img-42",
              criadoEm: "2026-12-06T00:00:00Z",
            },
          ],
        }}
      />,
    );

    const img = screen.getByRole("img");
    expect(img).toHaveAttribute("src", "/api/admin/denuncias/den-1/imagens/img-42/borrada");

    await userEvent.click(screen.getByRole("button", { name: "Ver imagem" }));

    expect(img).toHaveAttribute("src", "/api/admin/denuncias/den-1/imagens/img-42/nitida");
  });

  it("conteudoIndisponivelMostraMensagemExata", () => {
    render(
      <ConteudoRevisado
        denunciaId="den-1"
        conteudo={{
          disponivel: false,
          contexto: "ENCONTRO",
          cenario: null,
          itens: [],
        }}
      />,
    );

    expect(screen.getByText("Conteúdo indisponível (expirou ou foi apagado).")).toBeInTheDocument();
  });
});
