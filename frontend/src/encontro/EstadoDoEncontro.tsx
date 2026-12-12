import type { EstadoDaTela } from "../sessao/tipos";
import { BOTAO_PRIMARIO, LINK_DE_ACAO, TELA, TEXTO_SECUNDARIO, TITULO_DE_RESULTADO } from "../componentes/estilos";
import { ENCONTRO } from "./textos";

export function EstadoDoEncontro({
  estado,
  aoTentarDeNovo,
}: {
  estado: Extract<EstadoDaTela, { tela: "encontro-indisponivel" }>;
  aoTentarDeNovo: () => void;
}) {
  return (
    <section className={TELA} aria-labelledby="encontro-titulo">
      <h2 className={TITULO_DE_RESULTADO} id="encontro-titulo" tabIndex={-1}>
        {estado.titulo}
      </h2>
      <p className={`${TEXTO_SECUNDARIO} max-w-[36ch]`}>{estado.texto}</p>
      {estado.motivo === "falha" ? (
        <button type="button" className={`${BOTAO_PRIMARIO} justify-self-start`} onClick={aoTentarDeNovo}>
          {ENCONTRO.tentarDeNovo}
        </button>
      ) : (
        <a href={estado.motivo === "sessao-expirada" ? "/entrar" : "/encontrar"} className={LINK_DE_ACAO}>
          {estado.motivo === "sessao-expirada" ? ENCONTRO.entrarDeNovo : ENCONTRO.encontrarPessoas}
        </a>
      )}
    </section>
  );
}
