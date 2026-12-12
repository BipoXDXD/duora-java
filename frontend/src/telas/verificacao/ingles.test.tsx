import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { SituacaoDaVerificacao } from "../../api/verificacao";
import { importarEmIngles, portuguesEm, textosDe } from "../../teste/emIngles";
import { stubarFetch, VERSOES_LEGAIS } from "../../teste/fetchFalso";
import { textosVisiveis } from "../../teste/textosVisiveis";
import type { ResultadoDaCamera } from "./camera";
import type { AvisoDoDocumento, TipoDeDesfecho } from "./etapas";

/** O jsdom não decodifica imagem: a foto escolhida sobe como veio, e a prévia não desenha. */
vi.mock("./fotos", () => ({
  reduzirFoto: (arquivo: File) => Promise.resolve(arquivo),
  desenharPrevia: () => Promise.resolve(),
}));

const EMAIL = VERSOES_LEGAIS.encarregado.email;
const CONSENTIMENTO = "I agree to the use of my image to confirm my age";
const SITUACAO: SituacaoDaVerificacao = {
  estado: "AGUARDANDO",
  tentativasRestantesHoje: 3,
  enviosDeDocumentoRestantesHoje: 2,
  modo: "falso",
};
const SESSAO = {
  sessaoId: "abc",
  regiao: "us-east-1",
  modo: "falso",
  credencial: { accessKeyId: "a", secretAccessKey: "b", sessionToken: "c", expiraEm: "2026-11-27T12:15:00Z" },
};

function esperarSoIngles() {
  expect(portuguesEm(textosVisiveis().join("\n"), [EMAIL])).toEqual([]);
}

function json(status: number, corpo: unknown): Promise<Response> {
  return Promise.resolve(
    new Response(JSON.stringify(corpo), { status, headers: { "Content-Type": "application/json" } }),
  );
}

/** A página com a sessão falsa; `resultado` é a resposta da conferência da selfie. */
async function abrirPagina(
  situacao: Partial<SituacaoDaVerificacao> = {},
  camera: ResultadoDaCamera = "ok",
  resultado: () => Promise<Response> = () => new Promise(() => undefined),
) {
  const { VerificacaoPagina } = await importarEmIngles(() => import("./VerificacaoPagina"));
  stubarFetch((entrada) => {
    if (entrada === "/api/conta/verificacao/sessao") {
      return json(200, SESSAO);
    }
    return entrada === "/api/conta/verificacao/sessao/abc/resultado" ? resultado() : new Promise(() => undefined);
  });
  const roteador = createMemoryRouter([
    {
      path: "/",
      loader: () => ({
        conta: { estado: "AGUARDANDO_VERIFICACAO", cadastroConcluido: false, verificada: false },
        situacao: { ...SITUACAO, ...situacao },
        legal: VERSOES_LEGAIS,
      }),
      HydrateFallback: () => null,
      element: (
        <VerificacaoPagina
          navegarParaPagina={vi.fn()}
          checarCamera={() => Promise.resolve(camera)}
          temSuporte={() => true}
        />
      ),
    },
  ]);
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
}

async function consentirEComecar() {
  await userEvent.click(await screen.findByRole("checkbox", { name: CONSENTIMENTO }));
  await userEvent.click(screen.getByRole("button", { name: "Start selfie" }));
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("verificação de idade em inglês", () => {
  it("todo texto dos catálogos", async () => {
    const catalogos = await importarEmIngles(async () => [
      await import("./textos"),
      await import("./textosDoDetector"),
      (await import("./DetectorFalso")).TEXTOS_DO_FALSO,
    ]);

    expect(portuguesEm(textosDe(catalogos).join("\n"))).toEqual([]);
  });

  // O documento do consentimento é versionado: a versão vale para os dois idiomas.
  it("a versão do consentimento não muda com o idioma", async () => {
    const emPortugues = await import("./textos");
    const emIngles = await importarEmIngles(() => import("./textos"));

    expect(emIngles.VERSAO_DO_CONSENTIMENTO).toBe(emPortugues.VERSAO_DO_CONSENTIMENTO);
    expect(emIngles.VERIFICACAO_DE_IDADE.consentimento).toBe(CONSENTIMENTO);
  });

  it("da explicação à selfie que pede outra", async () => {
    await abrirPagina({}, "ok", () =>
      json(200, {
        resultado: "REPETIR",
        pedeDocumento: false,
        tentativasRestantesHoje: 2,
        enviosDeDocumentoRestantesHoje: 2,
      }),
    );
    expect(await screen.findByRole("heading", { level: 1, name: "Confirm your age" })).toBeInTheDocument();
    expect(screen.getByText("Attempts left today: 3")).toBeInTheDocument();
    esperarSoIngles();

    await consentirEComecar();
    const simular = await screen.findByRole("button", { name: "Simulate capture" });
    esperarSoIngles();

    await userEvent.click(simular);
    expect(await screen.findByRole("heading", { level: 2, name: "We couldn't confirm your age" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Try again" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it.each<ResultadoDaCamera>(["negada", "ausente", "ocupada"])("a câmera %s", async (camera) => {
    await abrirPagina({ modo: "aws" }, camera);

    await consentirEComecar();

    expect(await screen.findByRole("button", { name: "Try again" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o limite do dia", async () => {
    await abrirPagina({ tentativasRestantesHoje: 0 });

    expect(
      await screen.findByText("You've reached today's limit for attempts. Try again tomorrow."),
    ).toBeInTheDocument();
    esperarSoIngles();
  });

  it("a explicação sem suporte do navegador", async () => {
    const { Explicacao } = await importarEmIngles(() => import("./Explicacao"));

    render(<Explicacao tentativas={1} emailDoEncarregado={EMAIL} temSuporte={false} aoComecar={vi.fn()} />);

    expect(screen.getByRole("button", { name: "Start selfie" })).toHaveAccessibleDescription(
      "This browser can't open the camera. Open Duora in an up-to-date version of Chrome, Safari, or Firefox.",
    );
    esperarSoIngles();
  });

  it.each<[Exclude<TipoDeDesfecho, "sessaoInvalida">, string]>([
    ["aprovada", "Age confirmed"],
    ["repetir", "We couldn't confirm your age"],
    ["analise", "Account under review"],
    ["menor", "We can't create your account"],
  ])("o desfecho %s", async (tipo, titulo) => {
    const { DesfechoDaVerificacao } = await importarEmIngles(() => import("./Desfecho"));

    render(<DesfechoDaVerificacao tipo={tipo} focar tentativas={0} emailDoEncarregado={EMAIL} aoRepetir={vi.fn()} />);

    expect(screen.getByRole("heading", { level: 2, name: titulo })).toBeInTheDocument();
    esperarSoIngles();
  });

  it.each<AvisoDoDocumento | undefined>([
    undefined,
    "naoLeu",
    "selfieVenceu",
    "selfieNaoDeuCerto",
    "fotosIlegiveis",
    "fotosGrandes",
  ])("o envio do documento com o aviso %s", async (aviso) => {
    const { EnvioDeDocumento } = await importarEmIngles(() => import("./EnvioDeDocumento"));

    await act(async () => {
      render(
        <EnvioDeDocumento
          frente={new Blob(["frente"])}
          {...(aviso === undefined ? {} : { aviso })}
          envios={2}
          emailDoEncarregado={EMAIL}
          focar
          aoEscolher={vi.fn()}
          aoFazerSelfie={vi.fn()}
        />,
      );
      await Promise.resolve();
    });

    expect(screen.getByLabelText(/Front of your ID/)).toBeInTheDocument();
    expect(screen.queryByText("Submissions left today: 2") !== null).toBe(aviso === "naoLeu");
    esperarSoIngles();
  });
});
