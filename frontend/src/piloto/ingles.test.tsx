import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import { stubarFetch } from "../teste/fetchFalso";
import { textosVisiveis } from "../teste/textosVisiveis";

function esperarSoIngles() {
  expect(portuguesEm(textosVisiveis().join("\n"))).toEqual([]);
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("feedback em inglês", () => {
  it("todo texto do catálogo", async () => {
    const catalogo = await importarEmIngles(() => import("./textos"));

    expect(portuguesEm(textosDe(catalogo).join("\n"))).toEqual([]);
  });

  it("a pergunta, a falha e o agradecimento", async () => {
    const { FeedbackTela } = await importarEmIngles(() => import("./FeedbackTela"));
    let pedidos = 0;
    stubarFetch(() => {
      pedidos += 1;
      return pedidos === 1
        ? Promise.reject(new TypeError("Failed to fetch"))
        : Promise.resolve(
            new Response(JSON.stringify({ registrado: true }), { headers: { "Content-Type": "application/json" } }),
          );
    });
    render(<FeedbackTela encontroId="enc-1" />);
    expect(
      screen.getByRole("radiogroup", { name: "Would you like to do something like this with someone again?" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Skip" })).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Send" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Choose an option before you send it.");
    esperarSoIngles();

    await userEvent.click(screen.getByRole("radio", { name: "Maybe" }));
    await userEvent.click(screen.getByRole("button", { name: "Send" }));
    expect(await screen.findByText("We couldn't save your feedback right now. Try again.")).toBeInTheDocument();
    esperarSoIngles();

    await userEvent.click(screen.getByRole("button", { name: "Send" }));
    expect(await screen.findByRole("status", { name: "Thanks for your feedback" })).toHaveTextContent(
      "We got your answer. It helps make Duora better.",
    );
    esperarSoIngles();
  });
});
