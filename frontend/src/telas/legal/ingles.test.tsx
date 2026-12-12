import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import mensagensEmIngles from "../../../../src/main/resources/idioma/mensagens.en.json";
import { importarEmIngles, portuguesEm, textosDe } from "../../teste/emIngles";
import { semResposta, stubarFetch, VERSOES_LEGAIS } from "../../teste/fetchFalso";
import { textosVisiveis } from "../../teste/textosVisiveis";
import { turnstileFalso } from "../../teste/turnstileFalso";

function montar(tela: ReactElement) {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      {tela}
    </QueryClientProvider>,
  );
}

function json(status: number, corpo: unknown): Promise<Response> {
  return Promise.resolve(
    new Response(JSON.stringify(corpo), { status, headers: { "Content-Type": "application/json" } }),
  );
}

function esperarSoIngles(...permitidas: string[]) {
  expect(portuguesEm(textosVisiveis().join("\n"), permitidas)).toEqual([]);
}

/** A denúncia montada, com o desafio resolvido; `resposta` é a do envio. */
async function abrirDenuncia(resposta: () => Promise<Response>) {
  const { DenunciarPublico } = await importarEmIngles(() => import("./DenunciarPublico"));
  stubarFetch((entrada) =>
    entrada === "/api/conta/configuracao" ? json(200, { chaveDoSiteTurnstile: "chave" }) : resposta(),
  );
  const widget = turnstileFalso();
  montar(<DenunciarPublico carregarTurnstile={widget.carregar} />);
  await vi.waitFor(() => {
    expect(widget.desenhar).toHaveBeenCalled();
  });
  esperarSoIngles();
  widget.resolverDesafio("token");
}

function escrever(descricao: string) {
  fireEvent.change(screen.getByRole("textbox", { name: "Tell us what happened" }), { target: { value: descricao } });
}

const enviar = () => userEvent.click(screen.getByRole("button", { name: "Send report" }));

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("telas legais em inglês", () => {
  it("todo texto do catálogo", async () => {
    const catalogo = await importarEmIngles(() => import("./textos"));

    expect(portuguesEm(textosDe(catalogo).join("\n"))).toEqual([]);
  });

  // A tela acha o campo recusado pela mensagem do servidor: as duas versões têm de ser a mesma frase.
  it("as recusas por campo são as do servidor", async () => {
    const { DENUNCIAR } = await importarEmIngles(() => import("./textos"));

    expect(DENUNCIAR.semMotivo).toBe(mensagensEmIngles["Escolha o que aconteceu."]);
    expect(DENUNCIAR.descricaoForaDoTamanho).toBe(mensagensEmIngles["Conte o que aconteceu em 10 a 2000 caracteres."]);
    expect(DENUNCIAR.referenciaLonga).toBe(mensagensEmIngles["Use até 200 caracteres no apelido ou link."]);
    expect(DENUNCIAR.emailInvalido).toBe(mensagensEmIngles["Confira o e-mail para resposta."]);
  });

  it("denunciar, com as recusas de cada campo", async () => {
    await abrirDenuncia(semResposta as () => Promise<Response>);
    expect(document.title).toBe("Report · Duora");

    await enviar();
    expect(screen.getByText("Choose what happened.")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("radio", { name: "Scam" }));
    escrever("a".repeat(2001));
    await enviar();
    expect(screen.getByText("2,001 of 2,000")).toBeInTheDocument();
    expect(screen.getByText("Tell us what happened in 10 to 2,000 characters.")).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o e-mail que o servidor recusa volta para o campo", async () => {
    await abrirDenuncia(() =>
      json(422, { codigo: "DENUNCIA_PUBLICA_INVALIDA", mensagem: "Check the email address for our reply." }),
    );
    await userEvent.click(screen.getByRole("radio", { name: "Other" }));
    escrever("Asked for money up front.");

    await enviar();

    const email = screen.getByRole("textbox", { name: "Your email for a reply (optional)" });
    await vi.waitFor(() => {
      expect(email).toHaveAccessibleDescription("Check the email address for our reply.");
    });
    esperarSoIngles();
  });

  it("a falha do envio da denúncia", async () => {
    await abrirDenuncia(() => Promise.reject(new TypeError("Failed to fetch")));
    await userEvent.click(screen.getByRole("radio", { name: "Other" }));
    escrever("Asked for money up front.");

    await enviar();

    expect(
      await screen.findByText("We couldn't confirm that your report was sent. Try again in a moment."),
    ).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o contato do encarregado", async () => {
    const { Encarregado } = await importarEmIngles(() => import("./Encarregado"));
    stubarFetch();

    montar(<Encarregado />);
    esperarSoIngles();

    expect(await screen.findByText(VERSOES_LEGAIS.encarregado.nome)).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: "Data protection contact" })).toBeInTheDocument();
    esperarSoIngles(VERSOES_LEGAIS.encarregado.nome, VERSOES_LEGAIS.encarregado.email);
  });

  it("o contato do encarregado que não carrega", async () => {
    const { Encarregado } = await importarEmIngles(() => import("./Encarregado"));
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>(() => Promise.reject(new TypeError("Failed to fetch"))),
    );

    montar(<Encarregado />);

    expect(await screen.findByRole("alert")).toHaveTextContent("We couldn't load the contact. Try again in a moment.");
    esperarSoIngles();
  });

  it.each([
    ["termos", "Terms of Use"],
    ["privacidade", "Privacy Policy"],
    ["seguranca", "Safety Center"],
  ] as const)("o documento %s", async (documento, titulo) => {
    const { DocumentoLegalPagina } = await importarEmIngles(() => import("./DocumentoLegalPagina"));
    stubarFetch(() => json(200, { versao: "2026-11-22", html: "<h1>Title</h1><p>Text.</p>" }));

    montar(<DocumentoLegalPagina documento={documento} />);
    esperarSoIngles();

    expect(await screen.findByText("Version from November 22, 2026")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: titulo })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("uma data impossível aparece como veio", async () => {
    const { DocumentoLegalPagina } = await importarEmIngles(() => import("./DocumentoLegalPagina"));
    stubarFetch(() => json(200, { versao: "2026-13-45", html: "<p>Text.</p>" }));

    montar(<DocumentoLegalPagina documento="termos" />);

    expect(await screen.findByText("Version from 2026-13-45")).toBeInTheDocument();
  });

  it("o documento que não carrega", async () => {
    const { DocumentoLegalPagina } = await importarEmIngles(() => import("./DocumentoLegalPagina"));
    stubarFetch(() => json(503, { codigo: "SERVIDOR" }));

    montar(<DocumentoLegalPagina documento="termos" />);

    expect(await screen.findByText("We couldn't load the document. Try again in a moment.")).toBeInTheDocument();
    esperarSoIngles();
  });
});
