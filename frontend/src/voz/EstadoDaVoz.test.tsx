import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { EstadoDaVoz } from "./EstadoDaVoz";

describe("EstadoDaVoz", () => {
  it.each([
    ["conectando", null, "Conectando a voz…"],
    ["conectada", null, "Voz conectada."],
    ["reconectando", null, "A voz caiu. Reconectando…"],
    ["indisponivel", null, "A voz está fora do ar agora. Vocês podem continuar pelo chat."],
    ["falhou", null, "Não deu para conectar a voz."],
    [null, "encerrada", "Chamada encerrada."],
    [null, "nao-atendida", "A chamada não foi atendida."],
  ] as const)("situacao %s e fim %s dizem o texto do desenho", (situacao, fim, texto) => {
    render(<EstadoDaVoz situacao={situacao} fim={fim} />);
    const estado = screen.getByRole("status");
    expect(estado).toHaveTextContent(new RegExp(`^${texto.replaceAll(".", "\\.")}$`));
    expect(estado).toBeVisible();
  });

  it("mensagemDoServidorTomaOLugarDoTexto", () => {
    render(<EstadoDaVoz situacao="falhou" fim={null} mensagem="Muitas tentativas de voz. Espere um pouco." />);
    expect(screen.getByRole("status")).toHaveTextContent(/^Muitas tentativas de voz\. Espere um pouco\.$/);
  });

  it("pontoEhDecorativo", () => {
    render(<EstadoDaVoz situacao="conectada" fim={null} />);
    const decorativos = screen.getByRole("status").querySelectorAll("[aria-hidden='true']");
    expect(decorativos).toHaveLength(1);
    expect(decorativos[0]).toBeEmptyDOMElement();
  });

  it.each([
    ["conectando", true],
    ["reconectando", true],
    ["conectada", false],
    ["indisponivel", false],
    ["falhou", false],
  ] as const)("pontoSoPulsaEnquantoEsperaESemMovimentoReduzido: %s", (situacao, pulsa) => {
    render(<EstadoDaVoz situacao={situacao} fim={null} />);
    const ponto = screen.getByRole("status").querySelector("[aria-hidden='true']");
    expect(ponto?.classList.contains("motion-safe:animate-pulse")).toBe(pulsa);
    expect(ponto).not.toHaveClass("animate-pulse");
  });

  it("semChamadaNemFimNaoMostraNada", () => {
    const { container } = render(<EstadoDaVoz situacao={null} fim={null} />);
    expect(container).toBeEmptyDOMElement();
  });
});
