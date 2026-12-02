import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { PedidoDeEncerrar } from "./PedidoDeEncerrar";

describe("PedidoDeEncerrar", () => {
  it("semPedidoNaoRenderizaNada", () => {
    const { container } = render(
      <PedidoDeEncerrar pedido={null} nomeParceiro="Bia" aoAceitar={vi.fn()} aoRecusar={vi.fn()} />,
    );
    expect(container).toBeEmptyDOMElement();
  });

  it("pedidoRecebidoMostraOsDoisBotoes", async () => {
    const aoAceitar = vi.fn();
    const aoRecusar = vi.fn();
    render(
      <PedidoDeEncerrar pedido={{ deVoce: false }} nomeParceiro="Bia" aoAceitar={aoAceitar} aoRecusar={aoRecusar} />,
    );

    expect(screen.getByText("Bia quer encerrar o encontro agora.")).toBeVisible();
    const encerrar = screen.getByRole("button", { name: "Encerrar" });
    const continuar = screen.getByRole("button", { name: "Continuar" });
    await userEvent.click(encerrar);
    await userEvent.click(continuar);

    expect(aoAceitar).toHaveBeenCalledOnce();
    expect(aoRecusar).toHaveBeenCalledOnce();
  });

  it("pedidoProprioNaoMostraBotoesDeResposta", () => {
    render(<PedidoDeEncerrar pedido={{ deVoce: true }} nomeParceiro="Bia" aoAceitar={vi.fn()} aoRecusar={vi.fn()} />);

    expect(screen.getByText("Você pediu para encerrar agora. Esperando Bia responder.")).toBeVisible();
    expect(screen.queryByRole("button", { name: "Encerrar" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Continuar" })).not.toBeInTheDocument();
  });

  it("duranteEnvioIgnoraCliques", async () => {
    const aoAceitar = vi.fn();
    const aoRecusar = vi.fn();
    render(
      <PedidoDeEncerrar
        pedido={{ deVoce: false }}
        nomeParceiro="Bia"
        enviando
        aoAceitar={aoAceitar}
        aoRecusar={aoRecusar}
      />,
    );

    const encerrar = screen.getByRole("button", { name: "Encerrar" });
    const continuar = screen.getByRole("button", { name: "Continuar" });
    expect(encerrar).toHaveAttribute("aria-disabled", "true");
    expect(continuar).toHaveAttribute("aria-disabled", "true");

    await userEvent.click(encerrar);
    await userEvent.click(continuar);
    expect(aoAceitar).not.toHaveBeenCalled();
    expect(aoRecusar).not.toHaveBeenCalled();
  });
});
