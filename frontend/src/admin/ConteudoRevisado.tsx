import { useState, type ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM } from "../componentes/estilos";
import { urlImagemDenuncia, type ConteudoParaRevisao, type SegmentoVisao } from "./api";
import { formatarDataHora } from "./formatacao";

function renderizarSegmento(segmento: SegmentoVisao, indice: number): ReactElement {
  if (segmento.tipo !== "LINK") {
    return <span key={indice}>{segmento.texto}</span>;
  }

  const dominio = segmento.dominio?.trim() ?? "";
  if (dominio === "") {
    return <span key={indice}>{segmento.texto}</span>;
  }

  const pos = segmento.texto.lastIndexOf(dominio);
  if (pos >= 0) {
    const antes = segmento.texto.slice(0, pos);
    const depois = segmento.texto.slice(pos + dominio.length);
    return (
      <span key={indice} className="rounded bg-noite-950 px-1.5 py-0.5 border border-ceu-600 text-texto-2">
        {antes}
        <strong className="text-ambar font-semibold">{dominio}</strong>
        {depois}
      </span>
    );
  }

  return (
    <span key={indice} className="rounded bg-noite-950 px-1.5 py-0.5 border border-ceu-600 text-texto-2">
      {segmento.texto} (<strong className="text-ambar font-semibold">{dominio}</strong>)
    </span>
  );
}

/**
 * Renderiza exclusivamente o conteúdo produzido pela pessoa denunciada. Links são exibidos como
 * texto inerte com o domínio real em `<strong>` (nunca `<a>`); imagens chegam borradas até o
 * clique explícito em `"Ver imagem"`.
 */
export function ConteudoRevisado({
  denunciaId,
  conteudo,
}: {
  denunciaId: string;
  conteudo: ConteudoParaRevisao;
}): ReactElement {
  const [reveladas, definirReveladas] = useState<Record<string, boolean>>({});

  if (!conteudo.disponivel) {
    return (
      <div className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-950">
        <p className="m-0 text-texto-2">Conteúdo indisponível (expirou ou foi apagado).</p>
      </div>
    );
  }

  return (
    <div className="grid gap-(--e-3)">
      <div className="flex flex-wrap items-center gap-(--e-2) text-[0.875rem] text-texto-3">
        <span>Contexto: {conteudo.contexto}</span>
        {conteudo.cenario !== null && <span>· Cenário: {conteudo.cenario}</span>}
      </div>
      {conteudo.itens.length === 0 ? (
        <p className="m-0 text-texto-2">Nenhum item capturado na evidência.</p>
      ) : (
        <ul role="list" className="m-0 p-0 list-none grid gap-(--e-3)">
          {conteudo.itens.map((item) => {
            const nitida = reveladas[item.id] === true;
            return (
              <li
                key={item.id}
                className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-950 grid gap-(--e-3)"
              >
                <div className="flex flex-wrap items-center justify-between gap-(--e-2) text-[0.8125rem] text-texto-3">
                  <span className="font-semibold text-texto-2">{item.tipo}</span>
                  <span>{formatarDataHora(item.criadoEm)}</span>
                </div>
                {item.segmentos.length > 0 && (
                  <p className="m-0 text-marfim leading-[1.5] break-words">
                    {item.segmentos.map((segmento, indice) => renderizarSegmento(segmento, indice))}
                  </p>
                )}
                {item.imagemId !== null && (
                  <div className="grid gap-(--e-2) justify-items-start">
                    <img
                      src={urlImagemDenuncia(denunciaId, item.imagemId, nitida ? "nitida" : "borrada")}
                      alt={nitida ? "Imagem da evidência sem desfoque" : "Imagem da evidência borrada"}
                      className="max-w-full max-h-80 rounded-(--raio) border border-ceu-600 object-contain bg-noite-900"
                    />
                    <button
                      type="button"
                      className={BOTAO_SECUNDARIO_SEM_MARGEM}
                      aria-pressed={nitida}
                      onClick={() => {
                        definirReveladas((atual) => ({ ...atual, [item.id]: !nitida }));
                      }}
                    >
                      {nitida ? "Ocultar imagem" : "Ver imagem"}
                    </button>
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
