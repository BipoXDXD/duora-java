import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { urlDoPedido } from "../teste/conexao";
import type { ClipeDeVoz } from "../voz/clipe/ClipeDeVoz";
import { DenunciarDialogo } from "./DenunciarDialogo";

const DENUNCIA = "3f2a9c1e-0000-4000-8000-000000000009";
const CONTEXTO = { tipo: "CONEXAO", id: "3f2a9c1e-0000-4000-8000-000000000001" } as const;

function pendente<T>() {
  let resolver!: (valor: T) => void;
  const promessa = new Promise<T>((resolve) => {
    resolver = resolve;
  });
  return { promessa, resolver };
}

function registrada() {
  return new Response(JSON.stringify({ registrada: true, id: DENUNCIA }), {
    status: 201,
    headers: { "Content-Type": "application/json" },
  });
}

function wavDeUmSegundo() {
  const header = new Uint8Array([
    82, 73, 70, 70, 36, 125, 0, 0, 87, 65, 86, 69, 102, 109, 116, 32, 16, 0, 0, 0, 1, 0, 1, 0, 128, 62, 0, 0, 0, 125, 0,
    0, 2, 0, 16, 0, 100, 97, 116, 97, 0, 125, 0, 0,
  ]);
  return new Blob([header, new Uint8Array(32_000)], { type: "audio/wav" });
}

function dispositivo(exportarWav: () => Promise<Blob>, disponivel = true): ClipeDeVoz {
  return {
    ligar: () => Promise.resolve(),
    temAudio: () => disponivel,
    exportarWav,
    descartar: () => undefined,
  };
}

function DialogoMontado({
  clipe,
  contexto = CONTEXTO,
}: {
  clipe?: ClipeDeVoz;
  contexto?: { tipo: "CONEXAO" | "ENCONTRO" | "IMAGEM_ENCONTRO"; id: string };
}) {
  const [aberto, definirAberto] = useState(true);
  const [registro, definirRegistro] = useState(false);
  const [concluido, definirConcluido] = useState(false);
  return (
    <>
      <DenunciarDialogo
        aberto={aberto}
        contexto={contexto}
        clipe={clipe}
        aoRegistrar={() => {
          definirRegistro(true);
        }}
        aoConcluir={() => {
          definirConcluido(true);
          definirAberto(false);
        }}
        aoFechar={() => {
          definirAberto(false);
        }}
      />
      {registro && <p>Registro confirmado pelo servidor.</p>}
      {concluido && <p>Fluxo de denúncia concluído.</p>}
    </>
  );
}

interface Pedido {
  url: string;
  corpo: BodyInit | null | undefined;
  sinal: AbortSignal | null | undefined;
}

function instalarHttp(
  upload: (opcoes: RequestInit) => Promise<Response>,
  respostaDenuncia: () => Promise<Response> = () => Promise.resolve(registrada()),
) {
  const pedidos: Pedido[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>((entrada, opcoes = {}) => {
      const url = urlDoPedido(entrada);
      pedidos.push({ url, corpo: opcoes.body, sinal: opcoes.signal });
      if (url === "/api/denuncias") return respostaDenuncia();
      if (url === `/api/denuncias/${DENUNCIA}/clipe`) return upload(opcoes);
      return Promise.reject(new Error(`Pedido inesperado no teste: ${url}`));
    }),
  );
  return pedidos;
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("denúncia com clipe consentido", () => {
  it("semMarcarConsentimentoRegistraSemExportarNemEnviarAudio", async () => {
    const usuario = userEvent.setup();
    const pedidos = instalarHttp(() => Promise.resolve(new Response(null, { status: 201 })));
    render(<DialogoMontado clipe={dispositivo(() => Promise.reject(new Error("Exportação sem consentimento")))} />);
    const consentimento = screen.getByRole("checkbox", {
      name: "Enviar os últimos 60 segundos do áudio que recebi",
    });
    expect(consentimento).not.toBeChecked();
    expect(
      screen.getByText("O áudio sai do seu aparelho só se você marcar esta opção, e vai só para a moderação."),
    ).toBeVisible();
    await usuario.click(screen.getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));
    await screen.findByText("Fluxo de denúncia concluído.");
    expect(pedidos.map((pedido) => pedido.url)).toEqual(["/api/denuncias"]);
  });

  it("novecentosENoventaENoveMsNaoOfereceCheckboxEImagemEncontroNuncaOferece", () => {
    const { rerender } = render(<DialogoMontado clipe={dispositivo(() => Promise.resolve(wavDeUmSegundo()), false)} />);
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();

    rerender(
      <DialogoMontado
        contexto={{ tipo: "IMAGEM_ENCONTRO", id: "img-1" }}
        clipe={dispositivo(() => Promise.resolve(wavDeUmSegundo()), true)}
      />,
    );
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
  });

  it("exportaAntesDoPostEChegaAoUploadAntesDeFecharAutomaticamente", async () => {
    const usuario = userEvent.setup();
    const exportacao = pendente<Blob>();
    const upload = pendente<Response>();
    const pedidos = instalarHttp(() => upload.promessa);
    render(<DialogoMontado clipe={dispositivo(() => exportacao.promessa)} />);
    await usuario.click(screen.getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(screen.getByRole("checkbox"));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));
    expect(pedidos).toHaveLength(0);

    await act(async () => {
      exportacao.resolver(wavDeUmSegundo());
      await Promise.resolve();
    });
    await waitFor(() => {
      expect(pedidos).toHaveLength(2);
    });
    expect(pedidos.map((pedido) => pedido.url)).toEqual(["/api/denuncias", `/api/denuncias/${DENUNCIA}/clipe`]);
    expect(screen.getByText("Registro confirmado pelo servidor.")).toBeVisible();
    expect(screen.getByRole("dialog", { name: "Denunciar comportamento" })).toBeVisible();
    expect(screen.queryByText("Fluxo de denúncia concluído.")).not.toBeInTheDocument();
    const formulario = pedidos[1]?.corpo;
    expect(formulario).toBeInstanceOf(FormData);
    if (!(formulario instanceof FormData)) throw new Error("Upload não foi multipart");
    expect(formulario.get("consentimento")).toBe("true");
    const audio = formulario.get("audio");
    expect(audio).toBeInstanceOf(Blob);
    if (!(audio instanceof Blob)) throw new Error("Upload não contém áudio");
    expect(audio.size).toBe(32_044);

    await act(async () => {
      upload.resolver(new Response(null, { status: 201 }));
      await Promise.resolve();
    });
    await screen.findByText("Fluxo de denúncia concluído.");
    expect(screen.queryByRole("dialog", { name: "Denunciar comportamento" })).not.toBeInTheDocument();
  });

  it("falhaDoPostDenunciaDescartaExportacaoENaoFazUpload", async () => {
    const usuario = userEvent.setup();
    const pedidos = instalarHttp(
      () => Promise.resolve(new Response(null, { status: 201 })),
      () => Promise.resolve(new Response(null, { status: 500 })),
    );
    render(<DialogoMontado clipe={dispositivo(() => Promise.resolve(wavDeUmSegundo()))} />);
    await usuario.click(screen.getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(screen.getByRole("checkbox"));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(/Não foi possível enviar a denúncia/);
    expect(pedidos.map((p) => p.url)).toEqual(["/api/denuncias"]);
  });

  it("falhaDoClipeMantemORegistroEInformaAudioNaoEnviado", async () => {
    const usuario = userEvent.setup();
    const pedidos = instalarHttp(() => Promise.resolve(new Response(null, { status: 500 })));
    render(<DialogoMontado clipe={dispositivo(() => Promise.resolve(wavDeUmSegundo()))} />);
    await usuario.click(screen.getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(screen.getByRole("checkbox"));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));
    expect(await screen.findByText("Registro confirmado pelo servidor.")).toBeVisible();
    expect(await screen.findByText(/áudio.*não.*enviad/i)).toBeVisible();
    expect(pedidos.filter((pedido) => pedido.url === "/api/denuncias")).toHaveLength(1);
    expect(screen.getByRole("dialog", { name: "Denunciar comportamento" })).toBeVisible();
  });

  it.each(["cancelar", "unmount"] as const)("%sAbortaOEnvioOpcionalEmAndamento", async (saida) => {
    const usuario = userEvent.setup();
    const pedidos = instalarHttp(
      (opcoes) =>
        new Promise<Response>((_resolve, reject) => {
          opcoes.signal?.addEventListener(
            "abort",
            () => {
              reject(new DOMException("Cancelado", "AbortError"));
            },
            { once: true },
          );
        }),
    );
    const montagem = render(<DialogoMontado clipe={dispositivo(() => Promise.resolve(wavDeUmSegundo()))} />);
    await usuario.click(screen.getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(screen.getByRole("checkbox"));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));
    await waitFor(() => {
      expect(pedidos).toHaveLength(2);
    });
    const sinal = pedidos[1]?.sinal;
    expect(sinal).toBeInstanceOf(AbortSignal);
    expect(sinal?.aborted).toBe(false);
    if (saida === "cancelar") await usuario.click(screen.getByRole("button", { name: /^Cancelar/ }));
    else montagem.unmount();
    expect(sinal?.aborted).toBe(true);
    expect(pedidos.filter((pedido) => pedido.url === "/api/denuncias")).toHaveLength(1);
  });

  it("prazoDezMinutosExpiradoAntesDoUploadSoltaBlobESemUpload", async () => {
    const usuario = userEvent.setup();
    let agora = 1_000;
    vi.spyOn(performance, "now").mockImplementation(() => agora);
    const exportacao = pendente<Blob>();
    const pedidos = instalarHttp(() => Promise.resolve(new Response(null, { status: 201 })));

    render(<DialogoMontado clipe={dispositivo(() => exportacao.promessa)} />);
    await usuario.click(screen.getByRole("radio", { name: "Assédio ou ofensa" }));
    await usuario.click(screen.getByRole("checkbox"));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));

    // Simula suspensão de 11 minutos antes de o POST /api/denuncias concluir.
    agora += 660_000;
    await act(async () => {
      exportacao.resolver(wavDeUmSegundo());
      await Promise.resolve();
    });

    expect(await screen.findByText("Registro confirmado pelo servidor.")).toBeVisible();
    expect(await screen.findByText(/prazo.*áudio.*expirou/i)).toBeVisible();
    expect(pedidos.map((p) => p.url)).toEqual(["/api/denuncias"]);
  });
});
