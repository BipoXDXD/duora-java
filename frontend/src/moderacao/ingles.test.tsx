import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import { prepararRespostas, SEM_REDE } from "../teste/respostasFalsas";
import { portuguesNaTela, textosIguais } from "../teste/telaEmIngles";
import type { ClipeDeVoz } from "../voz/clipe/ClipeDeVoz";
import * as textosEmPortugues from "./textos";

const CONEXAO = { tipo: "CONEXAO", id: "11111111-1111-4111-8111-111111111111" } as const;
const CLIPE: ClipeDeVoz = {
  ligar: () => Promise.resolve(),
  temAudio: () => true,
  exportarWav: () => Promise.resolve(new Blob(["wav"])),
  descartar: () => undefined,
};

async function abrir(contexto: typeof CONEXAO | { tipo: "ENCONTRO"; id: string } = CONEXAO) {
  const { AcoesDeSeguranca } = await importarEmIngles(() => import("./AcoesDeSeguranca"));
  render(
    <AcoesDeSeguranca
      contexto={contexto}
      apelido="João"
      confirmarSaida={false}
      clipe={CLIPE}
      aoSair={() => undefined}
    />,
  );
  return userEvent.setup();
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("moderação em inglês", () => {
  it("catalogoTraduzido", async () => {
    const textos = await importarEmIngles(() => import("./textos"));

    expect(textosDe(textos).flatMap((texto) => portuguesEm(texto))).toEqual([]);
    expect(textosIguais(textosEmPortugues, textos)).toEqual([]);
  });

  it("acoesEBloqueio", async () => {
    prepararRespostas({ "POST /api/bloqueios": SEM_REDE });
    const usuario = await abrir();

    expect(screen.getByRole("group", { name: "Safety actions" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Leave" })).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Block" }));
    const dialogo = screen.getByRole("dialog", { name: "Block João" });
    expect(dialogo).toHaveAccessibleDescription("Block João? You won't run into each other again.");
    await usuario.click(within(dialogo).getByRole("button", { name: "Confirm block" }));

    expect(await screen.findByText("We couldn't block this person right now. Try again.")).toBeInTheDocument();
    expect(portuguesNaTela(["João"])).toEqual([]);
  });

  it("denunciaNaConexao", async () => {
    prepararRespostas({ "POST /api/denuncias": SEM_REDE });
    const usuario = await abrir();

    await usuario.click(screen.getByRole("button", { name: "Report" }));
    expect(screen.getAllByRole("radio").map((opcao) => opcao.parentElement?.textContent)).toEqual([
      "Seems to be under 18",
      "Sensitive image",
      "Harassment or insults",
      "Spam or scam",
      "Other",
    ]);
    const detalhes = screen.getByRole("textbox", { name: "Optional details (up to 500 characters)" });
    await usuario.click(detalhes);
    await usuario.paste("a".repeat(501));
    expect(screen.getByRole("alert")).toHaveTextContent("Details can be up to 500 characters long.");
    await usuario.clear(detalhes);
    await usuario.click(screen.getByRole("radio", { name: "Other" }));
    await usuario.click(screen.getByRole("button", { name: "Send report" }));

    expect(await screen.findByText("We couldn't send your report right now. Try again.")).toBeInTheDocument();
    expect(portuguesNaTela(["João"])).toEqual([]);
  });

  it("denunciaNoEncontroComOAudioRecusado", async () => {
    prepararRespostas({ "POST /api/denuncias": { status: 201, corpo: { registrada: true, id: CONEXAO.id } } });
    const usuario = await abrir({ tipo: "ENCONTRO", id: CONEXAO.id });

    await usuario.click(screen.getByRole("button", { name: "Report" }));
    expect(screen.getByText(/Reporting ends the hangout right away/)).toBeInTheDocument();
    await usuario.click(screen.getByRole("radio", { name: "Spam or scam" }));
    await usuario.click(screen.getByRole("checkbox", { name: "Send the last 60 seconds of audio I received" }));
    await usuario.click(screen.getByRole("button", { name: "Send report" }));

    expect(await screen.findByText("Your report was saved, but the audio wasn't sent.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Done" })).toBeInTheDocument();
    expect(portuguesNaTela(["João"])).toEqual([]);
  });
});
