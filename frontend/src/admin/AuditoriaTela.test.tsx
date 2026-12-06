import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { AuditoriaTela } from "./AuditoriaTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("AuditoriaTela", () => {
  it("listaRegistrosECarregaMaisAntigasPorCursor", async () => {
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/auditoria": {
        corpo: {
          itens: [
            {
              seq: 20,
              adminApelido: "Mod1",
              tipo: "DENUNCIA_CONFIRMADA",
              alvoApelido: "Bia",
              referencia: "den-1",
              nota: "Nota interna",
              criadaEm: "2026-12-06T02:00:00Z",
            },
          ],
          proximaAntesDe: 20,
        },
      },
      "/api/admin/auditoria?antesDe=20": {
        corpo: {
          itens: [
            {
              seq: 19,
              adminApelido: "Mod1",
              tipo: "CONTA_BANIDA",
              alvoApelido: "Bia",
              referencia: "conta-1",
              nota: null,
              criadaEm: "2026-12-06T01:00:00Z",
            },
          ],
          proximaAntesDe: null,
        },
      },
    });

    render(<AuditoriaTela />);

    expect(await screen.findAllByText("Denúncia confirmada")).not.toHaveLength(0);

    await userEvent.click(screen.getByRole("button", { name: "Carregar mais antigas" }));

    expect(await screen.findAllByText("Conta banida")).not.toHaveLength(0);
    expect(screen.queryByRole("button", { name: "Carregar mais antigas" })).not.toBeInTheDocument();
    expect(fetchFalso.mock.calls.map(([url]) => url)).toContain("/api/admin/auditoria?antesDe=20");
  });
});
