import "./estilos/app.css";
import { despachar } from "./despachar";
import { escreverEsqueleto } from "./esqueleto";
import { aplicarIdioma } from "./idioma/inicial";
import { iniciarApp } from "./inicio";
import { registrarServiceWorker } from "./pwa";

const raiz = document.getElementById("raiz");
if (raiz === null) {
  throw new Error("#raiz ausente no index.html");
}

// Sem await no topo: ele faria o Vite partir o JS inicial em vários arquivos, que comprimem pior.
void aplicarIdioma().then(() => {
  escreverEsqueleto(document);
  despachar(location, history, raiz, {
    iniciarTerraco: iniciarApp,
    // Fora do JS inicial: a sala completa de encontro carrega sob demanda.
    iniciarEncontro: (alvo) =>
      import("./encontro/iniciarEncontro").then(({ iniciarEncontro }) => iniciarEncontro(alvo)),
    // Fora do JS inicial: o terraço não baixa React Router nem TanStack Query (chunk casca-de-conta).
    carregarCasca: () => import("./rotas/montar"),
  });
});

registrarServiceWorker();
