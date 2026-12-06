import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { describe, expect, it, vi } from "vitest";
import { AvisoDeSaida } from "./AvisoDeSaida";

function Cenario(): ReactElement {
  const [link, definirLink] = useState<{ url: string; dominio: string } | null>(null);
  return (
    <>
      <button
        type="button"
        onClick={() => {
          definirLink({ url: "https://exemplo.com/a", dominio: "exemplo.com" });
        }}
      >
        Abrir link
      </button>
      <AvisoDeSaida
        link={link}
        aoFechar={() => {
          definirLink(null);
        }}
      />
    </>
  );
}

describe("AvisoDeSaida", () => {
  it("linkDoAvisoTemRelETarget", async () => {
    const usuario = userEvent.setup();
    render(<Cenario />);

    await usuario.click(screen.getByRole("button", { name: "Abrir link" }));
    const dialogo = screen.getByRole("dialog", { name: "Você vai sair do Duora" });
    expect(dialogo).toHaveAttribute("aria-modal", "true");
    expect(dialogo).toHaveAccessibleDescription("Este link leva para exemplo.com.");

    const ancora = within(dialogo).getByRole("link", { name: "Abrir exemplo.com" });
    expect(ancora).toHaveAttribute("href", "https://exemplo.com/a");
    expect(ancora).toHaveAttribute("target", "_blank");
    expect(ancora).toHaveAttribute("rel", "noopener noreferrer nofollow ugc");

    const voltar = within(dialogo).getByRole("button", { name: "Voltar" });
    expect(voltar).toHaveFocus();

    await usuario.click(voltar);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Abrir link" })).toHaveFocus();
  });

  it("escFechaEDevolveFoco", async () => {
    const usuario = userEvent.setup();
    render(<Cenario />);

    const origem = screen.getByRole("button", { name: "Abrir link" });
    await usuario.click(origem);
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    await usuario.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(origem).toHaveFocus();
  });

  it("urlForaDeHttpNaoRenderizaLink", async () => {
    const usuario = userEvent.setup();
    function CenarioInseguro(): ReactElement {
      const [link, definirLink] = useState<{ url: string; dominio: string } | null>(null);
      return (
        <>
          <button
            type="button"
            onClick={() => {
              definirLink({ url: "javascript:alert(1)", dominio: "exemplo.com" });
            }}
          >
            Abrir inseguro
          </button>
          <AvisoDeSaida
            link={link}
            aoFechar={() => {
              definirLink(null);
            }}
          />
        </>
      );
    }
    render(<CenarioInseguro />);

    await usuario.click(screen.getByRole("button", { name: "Abrir inseguro" }));
    const dialogo = screen.getByRole("dialog", { name: "Você vai sair do Duora" });
    expect(within(dialogo).getByRole("button", { name: "Voltar" })).toBeVisible();
    expect(within(dialogo).queryByRole("link")).not.toBeInTheDocument();
  });

  it("denunciarLinkFechaAvisoEInvocaCallback", async () => {
    const usuario = userEvent.setup();
    const aoDenunciarLink = vi.fn();
    function CenarioComDenuncia(): ReactElement {
      const [link, definirLink] = useState<{ url: string; dominio: string } | null>(null);
      return (
        <>
          <button
            type="button"
            onClick={() => {
              definirLink({ url: "https://golpe.example/x", dominio: "golpe.example" });
            }}
          >
            Abrir link
          </button>
          <AvisoDeSaida
            link={link}
            aoFechar={() => {
              definirLink(null);
            }}
            aoDenunciarLink={aoDenunciarLink}
          />
        </>
      );
    }
    render(<CenarioComDenuncia />);

    await usuario.click(screen.getByRole("button", { name: "Abrir link" }));
    const dialogo = screen.getByRole("dialog", { name: "Você vai sair do Duora" });
    const botaoDenunciar = within(dialogo).getByRole("button", { name: "Denunciar link" });
    expect(botaoDenunciar).toBeVisible();

    await usuario.click(botaoDenunciar);
    expect(aoDenunciarLink).toHaveBeenCalledOnce();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});
