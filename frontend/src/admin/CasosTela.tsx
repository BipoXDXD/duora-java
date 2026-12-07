import { useCallback, useId, useState, type ReactElement, type SubmitEvent } from "react";
import { ErroHttp } from "../api/http";
import {
  BOTAO_PERIGO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  CAMPO,
  ENTRADA_DE_TEXTO,
  ERRO_DE_CAMPO,
  LINK_DE_ACAO,
  ROTULO,
  TITULO_DA_CASCA,
} from "../componentes/estilos";
import { TITULO_DE_SECAO } from "../componentes/estilosDaCasca";
import { abrirCasoAdmin, listarCasosAdmin, type OrigemCasoAbuso } from "./api";
import { formatarDataHora } from "./formatacao";
import { AdminLink, useAdminNavegar } from "./navegacao";
import { EstadoDeCarregamento, EstadoDeErro, EstadoVazio, PaginacaoDaFila, SeloDeSeveridade } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

const TAMANHO_ESPERADO_PAGINA = 20;

export function CasosTela(): ReactElement {
  const navegar = useAdminNavegar();
  const [pagina, definirPagina] = useState(0);
  const buscar = useCallback(() => listarCasosAdmin(pagina), [pagina]);
  const { dados, carregando, erro, recarregar } = useConsultaAdmin(buscar);
  const casos = dados ?? [];

  const [imagemId, definirImagemId] = useState("");
  const [origem, definirOrigem] = useState<OrigemCasoAbuso>("ADMIN");
  const [contaSuspeita, definirContaSuspeita] = useState("");
  const [abrindo, definirAbrindo] = useState(false);
  const [erroAbertura, definirErroAbertura] = useState<string | null>(null);

  const idImagem = useId();
  const idOrigem = useId();
  const idConta = useId();

  async function abrirManualmente(evento: SubmitEvent<HTMLFormElement>): Promise<void> {
    evento.preventDefault();
    const img = imagemId.trim();
    if (img === "" || abrindo) {
      definirErroAbertura("Informe o UUID da imagem.");
      return;
    }
    definirAbrindo(true);
    definirErroAbertura(null);
    try {
      const conta = contaSuspeita.trim();
      const resposta = await abrirCasoAdmin({
        imagemId: img,
        origem,
        ...(conta !== "" ? { contaSuspeita: conta } : {}),
      });
      navegar(`/admin/casos/${encodeURIComponent(resposta.id)}`);
    } catch (causa: unknown) {
      definirErroAbertura(
        causa instanceof ErroHttp && causa.mensagem !== null ? causa.mensagem : "Não foi possível abrir o caso.",
      );
    } finally {
      definirAbrindo(false);
    }
  }

  return (
    <section aria-labelledby="titulo-casos" className="grid gap-(--e-5)">
      <title>Casos · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-casos" className={TITULO_DA_CASCA}>
            Casos de abuso infantil
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">
            Preservação restrita P0 para reporte manual às autoridades e descarte pós-protocolo.
          </p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
          Atualizar
        </button>
      </div>

      {carregando && dados === null && <EstadoDeCarregamento texto="Carregando casos…" />}
      {erro !== null && <EstadoDeErro mensagem="Não foi possível carregar os casos." aoTentarDeNovo={recarregar} />}
      {dados !== null && erro === null && casos.length === 0 && <EstadoVazio texto="Nenhum caso aberto." />}

      {casos.length > 0 && (
        <ul role="list" className="m-0 p-0 list-none grid gap-(--e-3)">
          {casos.map((caso) => (
            <li
              key={caso.id}
              className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 flex flex-wrap items-center justify-between gap-(--e-4)"
            >
              <div className="grid gap-(--e-1) min-w-0">
                <div className="flex flex-wrap items-center gap-(--e-2)">
                  <SeloDeSeveridade severidade="P0" />
                  <strong className="text-marfim">Origem: {caso.origem}</strong>
                  <span className="text-[0.875rem] text-texto-3">
                    {caso.reportadoEm !== null ? `Protocolo: ${caso.protocolo ?? ""}` : "Aguardando reporte"}
                  </span>
                </div>
                <p className="m-0 text-[0.875rem] text-texto-2 break-all">
                  Imagem: {caso.imagemId} · Criado: {formatarDataHora(caso.criadoEm)}
                </p>
                {caso.materialApagadoEm !== null && (
                  <p className="m-0 text-[0.875rem] text-verde-agua">
                    Material apagado em {formatarDataHora(caso.materialApagadoEm)}
                  </p>
                )}
              </div>
              <AdminLink to={`/admin/casos/${encodeURIComponent(caso.id)}`} className={LINK_DE_ACAO}>
                Abrir caso
              </AdminLink>
            </li>
          ))}
        </ul>
      )}

      {(pagina > 0 || casos.length >= TAMANHO_ESPERADO_PAGINA) && (
        <PaginacaoDaFila
          pagina={pagina}
          temProxima={casos.length >= TAMANHO_ESPERADO_PAGINA}
          carregando={carregando}
          aoMudarPagina={(novaPagina) => {
            definirPagina(novaPagina);
          }}
        />
      )}

      <form
        onSubmit={(evento) => {
          void abrirManualmente(evento);
        }}
        className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-950 grid gap-(--e-4) max-w-xl"
      >
        <h2 className={TITULO_DE_SECAO}>Abrir caso manual</h2>
        <div className={CAMPO}>
          <label htmlFor={idImagem} className={ROTULO}>
            ID da imagem
          </label>
          <input
            id={idImagem}
            type="text"
            value={imagemId}
            className={ENTRADA_DE_TEXTO}
            placeholder="UUID da imagem"
            onChange={(evento) => {
              definirImagemId(evento.target.value);
            }}
          />
        </div>
        <div className={CAMPO}>
          <label htmlFor={idOrigem} className={ROTULO}>
            Origem do sinal
          </label>
          <select
            id={idOrigem}
            value={origem}
            className={ENTRADA_DE_TEXTO}
            onChange={(evento) => {
              definirOrigem(evento.target.value as OrigemCasoAbuso);
            }}
          >
            <option value="ADMIN">ADMIN</option>
            <option value="CLOUDFLARE">CLOUDFLARE</option>
            <option value="DENUNCIA">DENUNCIA</option>
          </select>
        </div>
        <div className={CAMPO}>
          <label htmlFor={idConta} className={ROTULO}>
            ID da conta suspeita (opcional)
          </label>
          <input
            id={idConta}
            type="text"
            value={contaSuspeita}
            className={ENTRADA_DE_TEXTO}
            placeholder="UUID da conta (se aplicável)"
            onChange={(evento) => {
              definirContaSuspeita(evento.target.value);
            }}
          />
        </div>
        {erroAbertura !== null && (
          <p role="alert" className={ERRO_DE_CAMPO}>
            {erroAbertura}
          </p>
        )}
        <div className="justify-self-start">
          <button type="submit" className={BOTAO_PERIGO} aria-disabled={abrindo ? true : undefined}>
            {abrindo ? "Abrindo caso…" : "Abrir caso P0"}
          </button>
        </div>
      </form>
    </section>
  );
}
