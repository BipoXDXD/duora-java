import type { ReactElement } from "react";
import { DICA } from "../../componentes/estilos";
import { VOZ } from "../textos";

export function AvisoDoClipe(): ReactElement {
  return <p className={DICA}>{VOZ.clipe}</p>;
}
