import { QueryClient } from "@tanstack/react-query";
import { expect, it } from "vitest";
import { esquecerASessao } from "./consultas";

it("sairRemoveConversaPerfilFotoEResumosDaSessao", () => {
  const cliente = new QueryClient();
  cliente.setQueryData(["conexoes", "lista"], [{ apelido: "Lua", fotoUrl: "/api/fotos/privada/nitida" }]);
  cliente.setQueryData(["conexoes", "conexao", "mensagens"], [{ texto: "privado" }]);
  cliente.setQueryData(["conexoes", "conexao", "perfil"], { fotoUrl: "/api/fotos/privada/nitida" });
  esquecerASessao(cliente);
  expect(cliente.getQueriesData({ queryKey: ["conexoes"] })).toEqual([]);
});
