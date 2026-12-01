import type { Parceiro } from "../dominio/visao";
import { FotoOuSilhueta } from "../componentes/FotoOuSilhueta";

const FOTO_BORRADA = /^\/api\/fotos\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\/borrada$/;

/** Só a variante eleita pelo servidor; um campo inválido não transforma a foto em pedido externo. */
export function FotoDoPar({ parceiro }: { parceiro: Parceiro }) {
  const recebida: unknown = parceiro.fotoBorradaUrl;
  const url =
    typeof recebida === "string" && recebida === recebida.trim() && FOTO_BORRADA.test(recebida) ? recebida : null;
  return <FotoOuSilhueta url={url} alt={`Foto de ${parceiro.nome}`} tamanho="pequeno" carregamento="eager" />;
}
