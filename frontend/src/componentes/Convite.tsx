import { useRef } from "react";
import { ehToque as ehToqueDoDispositivo } from "../dispositivo";
import { BOTAO_SECUNDARIO_SEM_MARGEM, CAMPO, DICA, ENTRADA_DE_TEXTO, ROTULO, SUBTITULO, TELA } from "./estilos";
import { CONVITE } from "./textos";

interface PropsConvite {
  link: string;
  /** Chamado depois de cada tentativa de cópia, com o aviso a anunciar no #aviso. */
  aoCopiar: (aviso: string) => void;
  /** No toque não há "outra janela anônima" à mão: a dica e o aviso falam só do convite. */
  ehToque?: boolean;
  /** Encontro privado: quem recebe precisa de conta, então não há teste em janela anônima. */
  privado?: boolean;
}

/**
 * Copia pela Clipboard API; sem ela (ou sem permissão), seleciona o campo e tenta o execCommand,
 * que é o único caminho em navegadores antigos e em páginas sem contexto seguro.
 */
async function copiar(
  link: string,
  campo: HTMLInputElement | null,
  ehToque: boolean,
  privado: boolean,
): Promise<string> {
  try {
    await navigator.clipboard.writeText(link);
    return ehToque || privado ? CONVITE.copiado : CONVITE.copiadoParaTestar;
  } catch {
    // Cai para a seleção do campo.
  }
  campo?.focus();
  campo?.select();
  let copiou: boolean;
  try {
    // eslint-disable-next-line @typescript-eslint/no-deprecated -- recurso de quem não tem a Clipboard API
    copiou = document.execCommand("copy");
  } catch {
    copiou = false;
  }
  if (copiou) {
    return CONVITE.copiado;
  }
  return ehToque ? CONVITE.selecionadoNoToque : CONVITE.selecionado;
}

export function Convite({ link, aoCopiar, ehToque = ehToqueDoDispositivo(), privado = false }: PropsConvite) {
  const refLink = useRef<HTMLInputElement>(null);
  return (
    <section className={`convite ${TELA}`} id="convite" aria-labelledby="convite-titulo">
      <h2 id="convite-titulo" className={SUBTITULO}>
        {CONVITE.titulo}
      </h2>
      <div className={CAMPO}>
        <label className={ROTULO} htmlFor="link-convite">
          {CONVITE.rotuloDoLink}
        </label>
        <input
          ref={refLink}
          className={ENTRADA_DE_TEXTO}
          id="link-convite"
          type="text"
          readOnly
          spellCheck={false}
          aria-describedby="convite-dica"
          value={link}
        />
      </div>
      <button
        type="button"
        className={BOTAO_SECUNDARIO_SEM_MARGEM}
        id="copiar"
        onClick={() => {
          void copiar(link, refLink.current, ehToque, privado).then(aoCopiar);
        }}
      >
        {CONVITE.copiar}
      </button>
      <p className={DICA} id="convite-dica">
        {privado ? CONVITE.dicaPrivado : ehToque ? CONVITE.dicaNoToque : CONVITE.dicaParaTestar}
      </p>
    </section>
  );
}
