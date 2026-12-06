import { useCallback, useState, type ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, TITULO_DA_CASCA, seDisponivel } from "../componentes/estilos";
import { listarAuditoriaAdmin } from "./api";
import { formatarDataHora, rotuloAcao } from "./formatacao";
import { EstadoDeCarregamento, EstadoDeErro, EstadoVazio } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

export function AuditoriaTela(): ReactElement {
  const buscarInicial = useCallback(() => listarAuditoriaAdmin(null), []);
  const { dados: paginaInicial, carregando, erro, recarregar, atualizarDados } = useConsultaAdmin(buscarInicial);

  const [carregandoMais, definirCarregandoMais] = useState(false);
  const [erroMais, definirErroMais] = useState<string | null>(null);

  const itens = paginaInicial?.itens ?? [];
  const proximaAntesDe = paginaInicial?.proximaAntesDe ?? null;

  async function carregarMaisAntigas(): Promise<void> {
    if (proximaAntesDe === null || carregandoMais) {
      return;
    }
    definirCarregandoMais(true);
    definirErroMais(null);
    try {
      const proxima = await listarAuditoriaAdmin(proximaAntesDe);
      atualizarDados((atual) => ({
        itens: [...(atual?.itens ?? []), ...proxima.itens],
        proximaAntesDe: proxima.proximaAntesDe,
      }));
    } catch {
      definirErroMais("Não foi possível carregar registros mais antigos.");
    } finally {
      definirCarregandoMais(false);
    }
  }

  return (
    <section aria-labelledby="titulo-auditoria" className="grid gap-(--e-5)">
      <title>Auditoria · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-auditoria" className={TITULO_DA_CASCA}>
            Trilha de auditoria
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Registro cronológico imutável das ações administrativas.</p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
          Atualizar
        </button>
      </div>

      {carregando && paginaInicial === null && <EstadoDeCarregamento texto="Carregando auditoria…" />}
      {(erro !== null || erroMais !== null) && (
        <EstadoDeErro
          mensagem={erroMais ?? "Não foi possível carregar a trilha de auditoria."}
          aoTentarDeNovo={recarregar}
        />
      )}
      {paginaInicial !== null && erro === null && itens.length === 0 && (
        <EstadoVazio texto="Nenhum registro de auditoria." />
      )}

      {itens.length > 0 && (
        <>
          <div className="hidden md:block overflow-x-auto rounded-(--raio) border border-ceu-600 bg-noite-800">
            <table className="w-full border-collapse text-left text-[0.875rem]">
              <thead className="bg-noite-950 text-texto-3 border-b border-ceu-600">
                <tr>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Seq
                  </th>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Data
                  </th>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Admin
                  </th>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Ação
                  </th>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Alvo
                  </th>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Referência
                  </th>
                  <th scope="col" className="p-(--e-3) font-semibold">
                    Nota interna
                  </th>
                </tr>
              </thead>
              <tbody>
                {itens.map((item) => (
                  <tr key={item.seq} className="border-b border-ceu-600/60 last:border-b-0 align-top">
                    <td className="p-(--e-3) text-texto-3 tabular-nums">#{String(item.seq)}</td>
                    <td className="p-(--e-3) text-texto-2 whitespace-nowrap">{formatarDataHora(item.criadaEm)}</td>
                    <td className="p-(--e-3) text-marfim font-semibold">{item.adminApelido}</td>
                    <td className="p-(--e-3) text-marfim">{rotuloAcao(item.tipo)}</td>
                    <td className="p-(--e-3) text-texto-2">{item.alvoApelido ?? "—"}</td>
                    <td className="p-(--e-3) text-texto-3 break-all">{item.referencia ?? "—"}</td>
                    <td className="p-(--e-3) text-texto-2 break-words">{item.nota ?? "—"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <ul role="list" className="md:hidden m-0 p-0 list-none grid gap-(--e-3)">
            {itens.map((item) => (
              <li
                key={item.seq}
                className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-2)"
              >
                <div className="flex flex-wrap items-center justify-between gap-(--e-2)">
                  <strong className="text-marfim">{rotuloAcao(item.tipo)}</strong>
                  <span className="text-[0.8125rem] text-texto-3 tabular-nums">#{String(item.seq)}</span>
                </div>
                <p className="m-0 text-[0.875rem] text-texto-2">
                  Admin: <strong className="text-marfim">{item.adminApelido}</strong> ·{" "}
                  {formatarDataHora(item.criadaEm)}
                </p>
                {item.alvoApelido !== null && (
                  <p className="m-0 text-[0.875rem] text-texto-2">Alvo: {item.alvoApelido}</p>
                )}
                {item.referencia !== null && (
                  <p className="m-0 text-[0.8125rem] text-texto-3 break-all">Referência: {item.referencia}</p>
                )}
                {item.nota !== null && (
                  <p className="m-0 text-[0.875rem] text-texto-2 break-words">Nota: {item.nota}</p>
                )}
              </li>
            ))}
          </ul>

          {proximaAntesDe !== null && (
            <div className="justify-self-start">
              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                aria-disabled={carregandoMais ? true : undefined}
                onClick={seDisponivel(carregandoMais, () => {
                  void carregarMaisAntigas();
                })}
              >
                {carregandoMais ? "Carregando…" : "Carregar mais antigas"}
              </button>
            </div>
          )}
        </>
      )}
    </section>
  );
}
