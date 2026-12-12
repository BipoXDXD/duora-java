import { type ReactElement, useState } from "react";
import type { ImagemMensagem } from "../api/chat";
import { BOTAO_SECUNDARIO_SEM_MARGEM, BOTAO_TEXTO } from "../componentes/estilos";
import { IMAGENS } from "./textosDaConversa";

export interface PropsImagemBorrada {
  imagem: ImagemMensagem;
  minha?: boolean;
  aoDenunciar?: (imagemId: string) => void;
}

/** Imagem do encontro que sempre chega borrada; o participante decide abrir a versão nítida ou denunciar. */
export function ImagemBorrada({ imagem, minha = false, aoDenunciar }: PropsImagemBorrada): ReactElement {
  const [nitida, definirNitida] = useState(false);

  return (
    <div className="grid gap-(--e-2)">
      <img
        src={nitida ? imagem.urlNitida : imagem.urlBorrada}
        width={imagem.largura}
        height={imagem.altura}
        alt={nitida ? IMAGENS.descricao : IMAGENS.descricaoBorrada}
        className="max-w-full h-auto rounded-(--raio)"
      />
      <div className="flex flex-wrap items-center gap-(--e-3)">
        {!nitida && (
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            onClick={() => {
              definirNitida(true);
            }}
          >
            {IMAGENS.ver}
          </button>
        )}
        {!minha && aoDenunciar !== undefined && (
          <button
            type="button"
            className={BOTAO_TEXTO}
            onClick={() => {
              aoDenunciar(imagem.id);
            }}
          >
            {IMAGENS.denunciar}
          </button>
        )}
      </div>
    </div>
  );
}
