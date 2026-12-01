import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ativarAvisos, type ResultadoDosAvisos } from "../../notificacao/avisos";
import { AtivarAvisos } from "./AtivarAvisos";

vi.mock("../../notificacao/avisos", () => ({ ativarAvisos: vi.fn() }));

const ativar = vi.mocked(ativarAvisos);

afterEach(() => {
  ativar.mockReset();
});

function resultado(): HTMLElement {
  return screen.getByTestId("resultado-dos-avisos");
}

describe("AtivarAvisos", () => {
  it("pedeSoNoClique", async () => {
    ativar.mockResolvedValue("ativado");
    render(<AtivarAvisos aoMudar={vi.fn()} />);

    expect(ativar).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole("button", { name: "Ativar avisos" }));

    expect(ativar).toHaveBeenCalledOnce();
  });

  it.each<[ResultadoDosAvisos, string]>([
    ["ativado", "Avisos ativados."],
    [
      "negado",
      "Os avisos estão bloqueados neste navegador. Libere as notificações do Duora nas configurações do navegador.",
    ],
    ["adiado", "Tudo bem. Você pode ativar os avisos depois."],
    ["indisponivel", "Este navegador não recebe avisos."],
    ["telaDeInicio", "No iPhone, adicione o Duora à Tela de Início para receber avisos."],
    ["desligado", "Os avisos não estão disponíveis agora."],
    ["atualizar", "Feche todas as abas do Duora e abra de novo para ativar os avisos."],
    ["falhou", "Não conseguimos ativar os avisos. Tente de novo em instantes."],
  ])("cadaResultadoTemSeuTexto (%s)", async (devolvido, texto) => {
    ativar.mockResolvedValue(devolvido);
    render(<AtivarAvisos aoMudar={vi.fn()} />);

    await userEvent.click(screen.getByRole("button", { name: "Ativar avisos" }));

    expect(await screen.findByText(texto)).toBeVisible();
    expect(resultado()).toHaveAttribute("role", "status");
    expect(resultado()).toHaveTextContent(texto);
  });

  it("ativadoAvisaQuemUsa", async () => {
    ativar.mockResolvedValue("ativado");
    const aoMudar = vi.fn();
    render(<AtivarAvisos aoMudar={aoMudar} />);

    await userEvent.click(screen.getByRole("button", { name: "Ativar avisos" }));

    expect(aoMudar).toHaveBeenCalledWith(true);
  });

  /** O ativarAvisos fica pendente até o teste chamar o concluir devolvido. */
  function pedidoPendente() {
    let concluir: (r: ResultadoDosAvisos) => void = () => undefined;
    ativar.mockReturnValue(
      new Promise((resolver) => {
        concluir = resolver;
      }),
    );
    return (r: ResultadoDosAvisos) => {
      concluir(r);
    };
  }

  it("cliqueDuploPedeUmaVez", async () => {
    pedidoPendente();
    render(<AtivarAvisos aoMudar={vi.fn()} />);

    await userEvent.dblClick(screen.getByRole("button", { name: "Ativar avisos" }));

    expect(ativar).toHaveBeenCalledOnce();
  });

  it("pedidoNoArDeixaOBotaoIndisponivel", async () => {
    pedidoPendente();
    render(<AtivarAvisos aoMudar={vi.fn()} />);

    await userEvent.click(screen.getByRole("button", { name: "Ativar avisos" }));

    expect(screen.getByRole("button", { name: "Ativando…" })).toHaveAttribute("aria-disabled", "true");
  });

  it("respostaDevolveOBotao", async () => {
    const concluir = pedidoPendente();
    render(<AtivarAvisos aoMudar={vi.fn()} />);
    await userEvent.click(screen.getByRole("button", { name: "Ativar avisos" }));

    concluir("adiado");

    expect(await screen.findByRole("button", { name: "Ativar avisos" })).not.toHaveAttribute("aria-disabled");
  });

  it("concessaoDepoisDoAdiadoAvisaQuemUsa", async () => {
    let depois: (() => void) | undefined;
    ativar.mockImplementation((aoAtivarDepois) => {
      depois = aoAtivarDepois;
      return Promise.resolve("adiado");
    });
    const aoMudar = vi.fn();
    render(<AtivarAvisos aoMudar={aoMudar} />);

    await userEvent.click(screen.getByRole("button", { name: "Ativar avisos" }));
    await screen.findByText("Tudo bem. Você pode ativar os avisos depois.");
    depois?.();

    expect(aoMudar).toHaveBeenCalledWith(true);
  });
});
