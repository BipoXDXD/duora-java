import type { ReactElement } from "react";
import { DICA } from "../../componentes/estilos";

export function AvisoDoClipe(): ReactElement {
  return (
    <p className={DICA}>
      Para sua segurança, seu aparelho guarda só os últimos 60 segundos do áudio que você recebe. Nada sai dele, a não
      ser que você denuncie e escolha enviar.
    </p>
  );
}
