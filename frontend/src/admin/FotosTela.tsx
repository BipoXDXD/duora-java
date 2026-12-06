import { useCallback, useState, type ReactElement } from "react";
import { ErroHttp } from "../api/http";
import {
  BOTAO_PERIGO,
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  TITULO_DA_CASCA,
  seDisponivel,
} from "../componentes/estilos";
import {
  aprovarFotoAdmin,
  listarFotosAdmin,
  recusarEBanirFotoAdmin,
  recusarFotoAdmin,
  urlFotoNitidaAdmin,
  type FotoNaFilaAdmin,
} from "./api";
import { DialogoDeDecisao } from "./DialogoDeDecisao";
import { formatarDataHora } from "./formatacao";
import { EstadoDeCarregamento, EstadoDeErro, EstadoVazio, PaginacaoDaFila, SeloVencida } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

const TAMANHO_ESPERADO_PAGINA = 20;

interface AcaoFotoPendente {
  foto: FotoNaFilaAdmin;
  tipo: "recusar" | "recusar-e-banir";
}

export function FotosTela(): ReactElement {
  const [pagina, definirPagina] = useState(0);
  const buscar = useCallback(() => listarFotosAdmin(pagina), [pagina]);
  const { dados, carregando, erro, recarregar, atualizarDados } = useConsultaAdmin(buscar);
  const fotos = dados ?? [];

  const [aviso, definirAviso] = useState<string | null>(null);
  const [aprovandoId, definirAprovandoId] = useState<string | null>(null);
  const [acaoAberta, definirAcaoAberta] = useState<AcaoFotoPendente | null>(null);
  const [enviandoDialogo, definirEnviandoDialogo] = useState(false);
  const [erroDialogo, definirErroDialogo] = useState<string | null>(null);

  async function aprovar(foto: FotoNaFilaAdmin): Promise<void> {
    if (aprovandoId !== null) {
      return;
    }
    definirAprovandoId(foto.id);
    definirAviso(null);
    try {
      await aprovarFotoAdmin(foto.id);
      atualizarDados((atual) => (atual ?? []).filter((item) => item.id !== foto.id));
      definirAviso(`Foto de ${foto.apelido} aprovada.`);
    } catch (causa: unknown) {
      definirAviso(
        causa instanceof ErroHttp && causa.mensagem !== null ? causa.mensagem : "Não foi possível aprovar a foto.",
      );
    } finally {
      definirAprovandoId(null);
    }
  }

  async function confirmarRecusa(nota?: string): Promise<void> {
    if (acaoAberta === null || enviandoDialogo) {
      return;
    }
    definirEnviandoDialogo(true);
    definirErroDialogo(null);
    try {
      if (acaoAberta.tipo === "recusar") {
        await recusarFotoAdmin(acaoAberta.foto.id, nota);
        definirAviso(`Foto de ${acaoAberta.foto.apelido} recusada.`);
      } else {
        await recusarEBanirFotoAdmin(acaoAberta.foto.id, nota);
        definirAviso(`Foto recusada e conta de ${acaoAberta.foto.apelido} banida.`);
      }
      const idRemovido = acaoAberta.foto.id;
      atualizarDados((atual) => (atual ?? []).filter((item) => item.id !== idRemovido));
      definirAcaoAberta(null);
    } catch (causa: unknown) {
      definirErroDialogo(
        causa instanceof ErroHttp && causa.mensagem !== null ? causa.mensagem : "Não foi possível concluir a ação.",
      );
    } finally {
      definirEnviandoDialogo(false);
    }
  }

  return (
    <section aria-labelledby="titulo-fotos" className="grid gap-(--e-5)">
      <title>Fotos · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-fotos" className={TITULO_DA_CASCA}>
            Fila de fotos
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Fotos de perfil enviadas aguardando aprovação.</p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
          Atualizar
        </button>
      </div>

      {aviso !== null && (
        <div role="status" className="p-(--e-4) rounded-(--raio) border border-verde-agua bg-noite-950 text-verde-agua">
          {aviso}
        </div>
      )}

      {carregando && dados === null && <EstadoDeCarregamento texto="Carregando fotos…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar a fila de fotos." aoTentarDeNovo={recarregar} />
      )}
      {dados !== null && erro === null && fotos.length === 0 && (
        <EstadoVazio texto="Nenhuma foto aguardando análise." />
      )}

      {fotos.length > 0 && (
        <ul role="list" className="m-0 p-0 list-none grid gap-(--e-4) sm:grid-cols-2 lg:grid-cols-3">
          {fotos.map((foto) => {
            const ocupada = aprovandoId === foto.id;
            return (
              <li
                key={foto.id}
                className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-3)"
              >
                <img
                  src={urlFotoNitidaAdmin(foto.id)}
                  alt={`Foto enviada por ${foto.apelido}`}
                  className="w-full h-56 rounded-(--raio) border border-ceu-600 object-cover bg-noite-950"
                />
                <div className="grid gap-(--e-1)">
                  <div className="flex flex-wrap items-center justify-between gap-(--e-2)">
                    <strong className="text-marfim">{foto.apelido}</strong>
                    {foto.vencida && <SeloVencida />}
                  </div>
                  <span className="text-[0.875rem] text-texto-3">Enviada: {formatarDataHora(foto.enviadaEm)}</span>
                  <span className="text-[0.875rem] text-texto-3">Prazo: {formatarDataHora(foto.prazo)}</span>
                </div>
                <div className="grid gap-(--e-2)">
                  <button
                    type="button"
                    className={BOTAO_PRIMARIO}
                    aria-disabled={ocupada ? true : undefined}
                    onClick={seDisponivel(ocupada, () => {
                      void aprovar(foto);
                    })}
                  >
                    {ocupada ? "Aprovando…" : "Aprovar"}
                  </button>
                  <button
                    type="button"
                    className={BOTAO_SECUNDARIO_SEM_MARGEM}
                    aria-disabled={ocupada ? true : undefined}
                    onClick={seDisponivel(ocupada, () => {
                      definirErroDialogo(null);
                      definirAcaoAberta({ foto, tipo: "recusar" });
                    })}
                  >
                    Recusar
                  </button>
                  <button
                    type="button"
                    className={BOTAO_PERIGO}
                    aria-disabled={ocupada ? true : undefined}
                    onClick={seDisponivel(ocupada, () => {
                      definirErroDialogo(null);
                      definirAcaoAberta({ foto, tipo: "recusar-e-banir" });
                    })}
                  >
                    Recusar e banir
                  </button>
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {(pagina > 0 || fotos.length >= TAMANHO_ESPERADO_PAGINA) && (
        <PaginacaoDaFila
          pagina={pagina}
          temProxima={fotos.length >= TAMANHO_ESPERADO_PAGINA}
          carregando={carregando}
          aoMudarPagina={(novaPagina) => {
            definirPagina(novaPagina);
          }}
        />
      )}

      {acaoAberta !== null && (
        <DialogoDeDecisao
          aberto
          titulo={acaoAberta.tipo === "recusar" ? "Recusar foto" : "Recusar foto e banir conta"}
          texto={
            acaoAberta.tipo === "recusar"
              ? `Recusar a foto enviada por ${acaoAberta.foto.apelido}? A pessoa precisará enviar outra.`
              : `Recusar a foto e banir ${acaoAberta.foto.apelido} na hora?`
          }
          acao={enviandoDialogo ? "Enviando…" : acaoAberta.tipo === "recusar" ? "Recusar" : "Recusar e banir"}
          perigosa={acaoAberta.tipo === "recusar-e-banir"}
          enviando={enviandoDialogo}
          erro={erroDialogo}
          aoCancelar={() => {
            definirAcaoAberta(null);
            definirErroDialogo(null);
          }}
          aoConfirmar={(nota) => {
            void confirmarRecusa(nota);
          }}
        />
      )}
    </section>
  );
}
