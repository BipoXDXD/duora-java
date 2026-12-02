import { render, screen, within } from "@testing-library/react";
import { expect, it } from "vitest";
import type { Visao } from "../dominio/visao";
import { Par } from "./Par";

const FOTO = "/api/fotos/0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e5f/borrada";

function visao(fotoBorradaUrl?: string | null): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: true, fotoBorradaUrl },
    convite: null,
    conviteDaSala: "resumo",
    pecas: [],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 4 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
  };
}

it("foto borrada no modo conta acompanha o parceiro certo e mantém nomes e conexão", () => {
  render(<Par visao={visao(FOTO)} acesso="conta" />);

  const [ana, bruno] = screen.getAllByRole("listitem");
  if (ana === undefined || bruno === undefined) throw new Error("O par não trouxe duas pessoas");
  expect(within(ana).queryByRole("img")).not.toBeInTheDocument();
  expect(within(bruno).getByRole("img", { name: "Foto de Bruno" })).toHaveAttribute("src", FOTO);
  expect(ana).toHaveTextContent("Ana (você)");
  expect(bruno).toHaveTextContent("Bruno");
  expect(screen.queryByText("· sem sinal")).not.toBeInTheDocument();
});

it.each([undefined, "legado"] as const)("modo %s preserva o par sem foto mesmo com campo novo", (acesso) => {
  render(<Par visao={visao(FOTO)} acesso={acesso} />);
  expect(screen.queryByRole("img")).not.toBeInTheDocument();
  expect(screen.getAllByRole("listitem")).toHaveLength(2);
  expect(screen.getByText("Ana")).toBeVisible();
  expect(screen.getByText("Bruno")).toBeVisible();
});

it.each([null, undefined])("campo %s no modo conta usa silhueta e mantém nome e conexão", (foto) => {
  const atual = visao(foto);
  if (atual.parceiro) atual.parceiro.conectado = false;
  render(<Par visao={atual} acesso="conta" />);
  expect(screen.getByRole("img", { name: "Sem foto" })).toBeVisible();
  expect(screen.getByText("Bruno")).toBeVisible();
  expect(screen.getByText("· sem sinal")).toBeVisible();
});

it("sem parceiro não cria foto nem silhueta fantasma", () => {
  render(<Par visao={{ ...visao(), parceiro: null }} acesso="conta" />);
  expect(screen.queryByRole("img")).not.toBeInTheDocument();
  expect(screen.getAllByRole("listitem")).toHaveLength(1);
});
