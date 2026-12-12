import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import { stubarFetch } from "../teste/fetchFalso";
import { textosVisiveis } from "../teste/textosVisiveis";

const CONTATO = "suporte@exemplo.com";
/** Texto livre de quem moderou: aparece como foi escrito. */
const MOTIVO = "Ofensa a outra pessoa";

function esperarSoIngles(...permitidas: string[]) {
  expect(portuguesEm(textosVisiveis().join("\n"), permitidas)).toEqual([]);
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("conta indisponível e revisão em inglês", () => {
  it("todo texto do catálogo", async () => {
    const catalogo = await importarEmIngles(() => import("./textos"));

    expect(portuguesEm(textosDe(catalogo).join("\n"))).toEqual([]);
  });

  it.each([
    [null, "Your account is suspended while we review a report."],
    [CONTATO, `Your account is suspended while we review a report. If you have questions, write to ${CONTATO}.`],
  ])("a conta suspensa, com o contato %s", async (contato, texto) => {
    const { ContaIndisponivelTela } = await importarEmIngles(() => import("./ContaIndisponivelTela"));

    render(<ContaIndisponivelTela situacao="SUSPENSA" contato={contato} />);

    expect(screen.getByText(texto)).toBeInTheDocument();
    esperarSoIngles(CONTATO);
  });

  it.each([
    [null, "We emailed you a link to appeal."],
    [CONTATO, `We emailed you a link to appeal. If you think this was a mistake, write to ${CONTATO}.`],
  ])("a conta encerrada, com o contato %s", async (contato, texto) => {
    const { ContaIndisponivelTela } = await importarEmIngles(() => import("./ContaIndisponivelTela"));

    render(<ContaIndisponivelTela situacao="BANIDA" motivo={MOTIVO} contato={contato} />);

    expect(screen.getByText("Your account was closed for breaking the Terms of Use.")).toBeInTheDocument();
    expect(screen.getByText(`Reason: ${MOTIVO}`)).toBeInTheDocument();
    expect(screen.getByText(texto)).toBeInTheDocument();
    esperarSoIngles(MOTIVO, CONTATO);
  });

  it("a conta indisponível sem situação", async () => {
    const { ContaIndisponivelTela } = await importarEmIngles(() => import("./ContaIndisponivelTela"));

    render(<ContaIndisponivelTela deErro />);

    expect(screen.getByRole("heading", { level: 1, name: "Account unavailable" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o pedido de revisão com o link incompleto", async () => {
    const { PedirRevisaoTela } = await importarEmIngles(() => import("./PedirRevisaoTela"));

    render(<PedirRevisaoTela token={null} />);

    expect(screen.getByRole("heading", { level: 1, name: "Submit an appeal" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o pedido de revisão, dos erros de campo à falha", async () => {
    const { PedirRevisaoTela } = await importarEmIngles(() => import("./PedirRevisaoTela"));
    stubarFetch(() => Promise.reject(new TypeError("Failed to fetch")));
    render(<PedirRevisaoTela token="abc" />);
    const campo = screen.getByRole("textbox", { name: "Your appeal" });
    const enviar = screen.getByRole("button", { name: "Send appeal" });

    await userEvent.click(enviar);
    expect(screen.getByRole("alert")).toHaveTextContent("Write the reason for your appeal.");
    esperarSoIngles();

    await userEvent.click(campo);
    await userEvent.paste("a".repeat(1001));
    expect(screen.getByText("1,001 / 1,000")).toBeInTheDocument();
    await userEvent.click(enviar);
    expect(screen.getByRole("alert")).toHaveTextContent("Your appeal can be up to 1,000 characters long.");

    await userEvent.clear(campo);
    await userEvent.type(campo, "Foi um engano.");
    await userEvent.click(enviar);
    expect(
      await screen.findByText("We couldn't send your appeal right now. Try again in a moment."),
    ).toBeInTheDocument();
    esperarSoIngles("Foi um engano.");
  });
});
