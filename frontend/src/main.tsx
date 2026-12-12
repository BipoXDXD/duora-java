import "./estilos/app.css";
import { despachar } from "./despachar";
import { idiomaDaPagina, localeDe } from "./idioma/idioma";
import { iniciarApp } from "./inicio";
import { registrarServiceWorker } from "./pwa";

document.documentElement.lang = localeDe(idiomaDaPagina);

const raiz = document.getElementById("raiz");
if (raiz === null) {
  throw new Error("#raiz ausente no index.html");
}

despachar(location, history, raiz, {
  iniciarTerraco: iniciarApp,
  // Fora do JS inicial: a sala completa de encontro carrega sob demanda.
  iniciarEncontro: (alvo) => import("./encontro/iniciarEncontro").then(({ iniciarEncontro }) => iniciarEncontro(alvo)),
  // Fora do JS inicial: o terraço não baixa React Router nem TanStack Query (chunk casca-de-conta).
  carregarCasca: () => import("./rotas/montar"),
});

registrarServiceWorker();
