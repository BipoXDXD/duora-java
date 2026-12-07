import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { enviarFeedback } from "../api/feedback";
import { ErroHttp } from "../api/http";
import { FeedbackTela } from "./FeedbackTela";

vi.mock("../api/feedback", async () => {
  const real = await vi.importActual<typeof import("../api/feedback")>("../api/feedback");
  return { ...real, enviarFeedback: vi.fn() };
});

afterEach(() => {
  vi.clearAllMocks();
});

describe("FeedbackTela", () => {
  it("enviarExigeResposta", async () => {
    const usuario = userEvent.setup();

    render(<FeedbackTela encontroId="enc-1" />);

    expect(screen.getByRole("radiogroup")).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Enviar" }));

    expect(enviarFeedback).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("Escolha uma opção antes de enviar.");
  });

  it("pularNaoEnvia", async () => {
    const usuario = userEvent.setup();
    const aoPular = vi.fn();

    render(<FeedbackTela encontroId="enc-1" aoPular={aoPular} />);

    await usuario.click(screen.getByRole("button", { name: "Pular" }));

    expect(enviarFeedback).not.toHaveBeenCalled();
    expect(aoPular).toHaveBeenCalledOnce();
    expect(screen.queryByRole("radiogroup")).not.toBeInTheDocument();
  });

  it("contadorAte500", async () => {
    const usuario = userEvent.setup();

    render(<FeedbackTela encontroId="enc-1" />);

    const campo = screen.getByLabelText("Quer contar mais?");
    expect(campo).toHaveAttribute("maxLength", "500");
    expect(screen.getByText("0/500")).toBeInTheDocument();

    await usuario.type(campo, "Gostei bastante");

    expect(screen.getByText("15/500")).toBeInTheDocument();
  });

  it("agradeceDepoisDeEnviar", async () => {
    const usuario = userEvent.setup();
    const aoEnviar = vi.fn();
    vi.mocked(enviarFeedback).mockResolvedValueOnce(undefined);

    render(<FeedbackTela encontroId="enc-1" aoEnviar={aoEnviar} />);

    await usuario.click(screen.getByRole("radio", { name: "Sim" }));
    await usuario.type(screen.getByLabelText("Quer contar mais?"), "Conversa leve");
    await usuario.click(screen.getByRole("button", { name: "Enviar" }));

    expect(enviarFeedback).toHaveBeenCalledWith("enc-1", "SIM", "Conversa leve", expect.any(String));
    expect(await screen.findByText("Recebemos sua resposta. Ela ajuda a melhorar o Duora.")).toBeVisible();
    expect(aoEnviar).toHaveBeenCalledOnce();
  });

  it("exibeMensagemDeErroDaApiQuandoEnvioFalha", async () => {
    const usuario = userEvent.setup();
    vi.mocked(enviarFeedback).mockRejectedValueOnce(
      new ErroHttp({
        status: 409,
        codigo: "FEEDBACK_JA_REGISTRADO",
        mensagem: "Você já respondeu sobre este encontro.",
      }),
    );

    render(<FeedbackTela encontroId="enc-1" />);

    await usuario.click(screen.getByRole("radio", { name: "Talvez" }));
    await usuario.click(screen.getByRole("button", { name: "Enviar" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Você já respondeu sobre este encontro.");
  });
});
