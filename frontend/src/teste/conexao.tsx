import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router";
import type { MensagemDaConexao, PerfilDaConexao } from "../api/conexoes";
import type { Canal } from "../eventos/canal";

export const CONEXAO_ID = "11111111-1111-4111-8111-111111111111";
export const PERFIL_DA_CONEXAO: PerfilDaConexao = {
  apelido: "Lua",
  idade: 28,
  intencao: ["AMIZADE"],
  bio: "Gosto de caminhar.",
  fotoUrl: "/api/fotos/foto-lua/nitida",
  pronomes: "elu/delu",
  orientacao: null,
  verificado: true,
};

export function mensagemDaConexao(seq: number, minha = false): MensagemDaConexao {
  return {
    id: `00000000-0000-4000-8000-${String(seq).padStart(12, "0")}`,
    seq,
    minha,
    tipo: "TEXTO",
    segmentos: [{ tipo: "TEXTO", texto: `mensagem ${String(seq)}`, url: null, dominio: null }],
    encontroId: null,
    criadaEm: "2026-12-04T12:00:00Z",
  };
}

export function jsonDaConexao(dados: unknown, status = 200): Response {
  return new Response(JSON.stringify(dados), { status, headers: { "Content-Type": "application/json" } });
}

export function urlDoPedido(entrada: Parameters<typeof fetch>[0]): string {
  return typeof entrada === "string" ? entrada : entrada instanceof URL ? entrada.href : entrada.url;
}

export function canalDaConexao() {
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const reconexoes = new Set<() => void>();
  const canal: Canal = {
    assinar: (nome, fn) => {
      const conjunto = assinantes.get(nome) ?? new Set();
      conjunto.add(fn as (dados: unknown) => void);
      assinantes.set(nome, conjunto);
      return () => {
        conjunto.delete(fn as (dados: unknown) => void);
      };
    },
    aoReconectar: (fn) => {
      reconexoes.add(fn);
      return () => {
        reconexoes.delete(fn);
      };
    },
    aoMudarEstado: () => () => undefined,
    estado: () => "conectado",
    retomar: () => undefined,
  };
  return {
    canal,
    emitir(nome: string, dados: unknown) {
      for (const fn of assinantes.get(nome) ?? []) fn(dados);
    },
    reconectar() {
      for (const fn of reconexoes) fn();
    },
  };
}

export function ambienteDaConexao() {
  const cliente = new QueryClient({
    defaultOptions: { queries: { retry: false, gcTime: 0 }, mutations: { retry: false } },
  });
  function wrapper({ children }: { children: ReactNode }) {
    return (
      <QueryClientProvider client={cliente}>
        <MemoryRouter>{children}</MemoryRouter>
      </QueryClientProvider>
    );
  }
  return { cliente, wrapper };
}
