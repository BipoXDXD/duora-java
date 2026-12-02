import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import type { Parceiro } from "../dominio/visao";
import { FotoDoPar } from "./FotoDoPar";

const FOTO = "/api/fotos/0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e5f/borrada";
const OUTRA_FOTO = "/api/fotos/0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e50/borrada";
const parceiro = (foto: unknown): Parceiro => ({
  assento: "B",
  nome: "Bruno",
  conectado: true,
  // O transporte recebe JSON: valores desconhecidos precisam ser recusados também em runtime.
  fotoBorradaUrl: foto as string | null | undefined,
});

it.each([
  { caso: "ausente", valor: undefined },
  { caso: "null", valor: null },
  { caso: "objeto", valor: { url: FOTO } },
  { caso: "array", valor: [FOTO] },
  { caso: "numero", valor: 1 },
  { caso: "nítida", valor: "/api/fotos/0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e5f/nitida" },
  { caso: "externa", valor: "https://externo.invalid" + FOTO },
  { caso: "absoluta", valor: "http://localhost" + FOTO },
  { caso: "esquema de dados", valor: "data:image/png;base64,AA==" },
  { caso: "query", valor: FOTO + "?variante=nitida" },
  { caso: "fragmento", valor: FOTO + "#nitida" },
  { caso: "espaço", valor: " " + FOTO },
  { caso: "quebra de linha", valor: FOTO + "\n" },
  { caso: "UUID malformado", valor: "/api/fotos/abc/borrada" },
  { caso: "escape", valor: "/api/fotos/%2e%2e/borrada" },
])("$caso vira silhueta sem declarar URL de imagem", ({ valor }) => {
  const { container } = render(<FotoDoPar parceiro={parceiro(valor)} />);
  expect(screen.getByRole("img", { name: "Sem foto" })).toBeInTheDocument();
  expect(container.querySelector("img")).toBeNull();
  expect(screen.queryByRole("link")).not.toBeInTheDocument();
});

it("foto eleita usa o caminho recebido e o nome acessível do parceiro", () => {
  render(<FotoDoPar parceiro={parceiro(FOTO)} />);
  const foto = screen.getByRole("img", { name: "Foto de Bruno" });
  expect(foto).toHaveAttribute("src", FOTO);
  expect(foto).toHaveAttribute("loading", "eager");
  expect(foto).not.toHaveAttribute("tabindex");
});

it("erro mantém foco e silhueta até receber outra URL eleita, sem recriar a imagem", () => {
  const { rerender } = render(
    <>
      <button>Sair</button>
      <FotoDoPar parceiro={parceiro(FOTO)} />
    </>,
  );
  screen.getByRole("button", { name: "Sair" }).focus();
  fireEvent.error(screen.getByRole("img", { name: "Foto de Bruno" }));
  expect(screen.getByRole("img", { name: "Sem foto" })).toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Sair" })).toHaveFocus();

  rerender(
    <>
      <button>Sair</button>
      <FotoDoPar parceiro={parceiro(FOTO)} />
    </>,
  );
  expect(screen.getByRole("img", { name: "Sem foto" })).toBeInTheDocument();
  expect(screen.queryByRole("img", { name: "Foto de Bruno" })).not.toBeInTheDocument();
  rerender(
    <>
      <button>Sair</button>
      <FotoDoPar parceiro={parceiro(OUTRA_FOTO)} />
    </>,
  );
  expect(screen.getByRole("img", { name: "Foto de Bruno" })).toHaveAttribute("src", OUTRA_FOTO);
  expect(screen.getByRole("button", { name: "Sair" })).toHaveFocus();
});
