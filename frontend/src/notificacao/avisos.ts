// Os avisos no navegador (Web Push, Etapa 4): ativar só depois de um gesto da pessoa, saber se já
// estão ativos e desativar (também ao sair da conta). O servidor guarda só o endereço de entrega; o
// texto da notificação é fixo no service worker (sw/notificacao.ts).

import type { Conta } from "../api/estadoDaConta";
import { inscrever, obterChavePublica, removerInscricao, type InscricaoDoNavegador } from "../api/push";
import { corpoDaInscricao, MENSAGEM_DE_CAPACIDADES } from "../sw/notificacao";

export type ResultadoDosAvisos =
  "ativado" | "negado" | "adiado" | "indisponivel" | "telaDeInicio" | "desligado" | "atualizar" | "falhou";

export type SituacaoDosAvisos = "ativos" | "inativos" | "desligados";

/** Quanto o worker tem para dizer que trata push; sem resposta, é um worker antigo no controle. */
export const ESPERA_DO_WORKER_MS = 1000;

/** O pedaço da PushSubscription que usamos. */
export interface InscricaoNoNavegador {
  readonly endpoint: string;
  toJSON(): PushSubscriptionJSON;
  unsubscribe(): Promise<boolean>;
}

interface RegistroDoWorker {
  readonly active: { postMessage(mensagem: unknown, transferir: Transferable[]): void } | null;
  readonly pushManager: {
    getSubscription(): Promise<InscricaoNoNavegador | null>;
    subscribe(opcoes: {
      userVisibleOnly: true;
      applicationServerKey: Uint8Array<ArrayBuffer>;
    }): Promise<InscricaoNoNavegador>;
  };
}

interface EstadoDaPermissao {
  readonly state: PermissionState;
  addEventListener(tipo: "change", fn: () => void): void;
  removeEventListener(tipo: "change", fn: () => void): void;
}

/** O navegador visto pelos avisos; os testes passam um em memória. */
export interface AmbienteDosAvisos {
  /** null sem service worker. */
  trabalhador: {
    readonly ready: Promise<RegistroDoWorker>;
    getRegistration(): Promise<RegistroDoWorker | undefined>;
  } | null;
  temPushManager: boolean;
  iosForaDaTelaDeInicio?: boolean;
  /** null sem a API Notification. */
  notificacao: {
    readonly permission: NotificationPermission;
    requestPermission(): Promise<NotificationPermission>;
  } | null;
  /** null sem a Permissions API: aí uma concessão posterior só vale no próximo clique. */
  permissoes: { query(descritor: { name: "notifications" }): Promise<EstadoDaPermissao> } | null;
  api: {
    obterChavePublica(): Promise<string | null>;
    inscrever(corpo: InscricaoDoNavegador): Promise<void>;
    removerInscricao(endpoint: string): Promise<void>;
  };
}

function ambienteDoNavegador(): AmbienteDosAvisos {
  const temNavegador = typeof navigator !== "undefined";
  const trabalhador = temNavegador && "serviceWorker" in navigator ? navigator.serviceWorker : null;
  const permissoes = temNavegador && "permissions" in navigator ? navigator.permissions : null;
  return {
    trabalhador,
    iosForaDaTelaDeInicio:
      temNavegador &&
      (/iPad|iPhone|iPod/.test(navigator.userAgent) ||
        (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1)) &&
      !(typeof matchMedia !== "undefined" && matchMedia("(display-mode: standalone)").matches) &&
      !("standalone" in navigator && navigator.standalone === true),
    temPushManager: typeof PushManager !== "undefined",
    notificacao: typeof Notification === "undefined" ? null : Notification,
    permissoes: permissoes === null ? null : { query: (descritor) => permissoes.query(descritor) },
    api: { obterChavePublica, inscrever, removerInscricao },
  };
}

/** A chave VAPID em base64url vira os bytes que o subscribe pede (nem todo navegador aceita a string). */
function bytesDaChave(chave: string): Uint8Array<ArrayBuffer> {
  const base64 = chave
    .replace(/-/g, "+")
    .replace(/_/g, "/")
    .padEnd(Math.ceil(chave.length / 4) * 4, "=");
  const binario = atob(base64);
  const bytes = new Uint8Array(binario.length);
  for (let i = 0; i < binario.length; i++) {
    bytes[i] = binario.charCodeAt(i);
  }
  return bytes;
}

/** O registro, se o worker ativo responder que trata push dentro do prazo; senão null. */
function workerQueTrataPush(
  trabalhador: NonNullable<AmbienteDosAvisos["trabalhador"]>,
): Promise<RegistroDoWorker | null> {
  return new Promise((resolver) => {
    const canal = new MessageChannel();
    const prazo = setTimeout(() => {
      canal.port1.close();
      resolver(null);
    }, ESPERA_DO_WORKER_MS);
    trabalhador.ready.then(
      (pronto) => {
        canal.port1.onmessage = (evento: MessageEvent<unknown>) => {
          clearTimeout(prazo);
          canal.port1.close();
          const dados = evento.data;
          const trata = typeof dados === "object" && dados !== null && "push" in dados && dados.push === true;
          resolver(trata ? pronto : null);
        };
        pronto.active?.postMessage(MENSAGEM_DE_CAPACIDADES, [canal.port2]);
      },
      () => undefined,
    );
  });
}

/** Reusa a inscrição do navegador ou cria uma, e grava no servidor; qualquer falha vira false. */
async function inscreverNoServidor(
  registro: RegistroDoWorker,
  chave: string,
  api: AmbienteDosAvisos["api"],
): Promise<boolean> {
  try {
    const inscricao =
      (await registro.pushManager.getSubscription()) ??
      (await registro.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: bytesDaChave(chave) }));
    const corpo = corpoDaInscricao(inscricao.toJSON());
    if (corpo === null) {
      return false;
    }
    await api.inscrever(corpo);
    return true;
  } catch {
    return false;
  }
}

/** O ouvinte da concessão posterior em vigor: um só por página, o do último "adiado". */
let pararDeOuvirAConcessao: (() => void) | null = null;

/**
 * A pessoa fechou o pedido sem responder: se conceder depois (nas configurações), a inscrição sai.
 * Um novo "adiado" troca o ouvinte anterior, para a concessão não inscrever uma vez por clique.
 */
function inscreverSeConcederDepois(
  ambiente: AmbienteDosAvisos,
  registro: RegistroDoWorker,
  chave: string,
  aoAtivarDepois: (() => void) | undefined,
) {
  pararDeOuvirAConcessao?.();
  let parado = false;
  let remover = () => {
    parado = true;
  };
  const parar = () => {
    remover();
    if (pararDeOuvirAConcessao === parar) {
      pararDeOuvirAConcessao = null;
    }
  };
  pararDeOuvirAConcessao = parar;
  ambiente.permissoes?.query({ name: "notifications" }).then(
    (estado) => {
      if (parado) {
        return;
      }
      const aoMudar = () => {
        if (estado.state === "prompt") {
          return;
        }
        parar();
        if (estado.state === "granted") {
          void inscreverNoServidor(registro, chave, ambiente.api).then((ok) => {
            if (ok) {
              aoAtivarDepois?.();
            }
          });
        }
      };
      remover = () => {
        estado.removeEventListener("change", aoMudar);
      };
      estado.addEventListener("change", aoMudar);
    },
    () => undefined,
  );
}

/**
 * Ativa os avisos. Chame só no clique: é ele que autoriza o pedido de permissão. A conferência do
 * worker e a leitura da chave correm juntas, para o pedido sair perto do gesto.
 */
export async function ativarAvisos(
  aoAtivarDepois?: () => void,
  ambiente: AmbienteDosAvisos = ambienteDoNavegador(),
): Promise<ResultadoDosAvisos> {
  const { trabalhador, notificacao } = ambiente;
  if (ambiente.iosForaDaTelaDeInicio) {
    return "telaDeInicio";
  }
  if (trabalhador === null || notificacao === null || !ambiente.temPushManager) {
    return "indisponivel";
  }
  const worker = workerQueTrataPush(trabalhador);
  let chave: string | null;
  try {
    chave = await ambiente.api.obterChavePublica();
  } catch {
    return "falhou";
  }
  if (chave === null) {
    return "desligado";
  }
  if (notificacao.permission === "denied") {
    return "negado";
  }
  const registro = await worker;
  if (registro === null) {
    return "atualizar";
  }
  let permissao: NotificationPermission;
  try {
    permissao = notificacao.permission === "granted" ? "granted" : await notificacao.requestPermission();
  } catch {
    return "falhou";
  }
  if (permissao === "denied") {
    return "negado";
  }
  if (permissao === "default") {
    inscreverSeConcederDepois(ambiente, registro, chave, aoAtivarDepois);
    return "adiado";
  }
  return (await inscreverNoServidor(registro, chave, ambiente.api)) ? "ativado" : "falhou";
}

async function inscricaoAtual(ambiente: AmbienteDosAvisos): Promise<InscricaoNoNavegador | null> {
  if (ambiente.trabalhador === null || !ambiente.temPushManager) {
    return null;
  }
  // getRegistration, e não ready: sem worker registrado ele responde undefined em vez de esperar.
  const registro = await ambiente.trabalhador.getRegistration();
  return (await registro?.pushManager.getSubscription()) ?? null;
}

/** Ativos = permissão concedida e uma inscrição neste navegador. */
export async function avisosAtivos(ambiente: AmbienteDosAvisos = ambienteDoNavegador()): Promise<boolean> {
  if (ambiente.notificacao?.permission !== "granted") {
    return false;
  }
  return (await inscricaoAtual(ambiente)) !== null;
}

/** Sem chave o servidor desligou os avisos, mesmo que exista uma inscrição antiga no aparelho. */
export async function situacaoDosAvisos(
  ambiente: AmbienteDosAvisos = ambienteDoNavegador(),
): Promise<SituacaoDosAvisos> {
  if ((await ambiente.api.obterChavePublica()) === null) {
    return "desligados";
  }
  return (await avisosAtivos(ambiente)) ? "ativos" : "inativos";
}

/**
 * Apaga a inscrição no servidor e desinscreve o navegador. A desinscrição acontece mesmo se o DELETE
 * falhar: o endereço morto some do servidor no próximo envio. A falha do DELETE ainda é lançada.
 */
export async function desativarAvisos(ambiente: AmbienteDosAvisos = ambienteDoNavegador()): Promise<void> {
  const inscricao = await inscricaoAtual(ambiente);
  if (inscricao === null) {
    return;
  }
  try {
    await ambiente.api.removerInscricao(inscricao.endpoint);
  } finally {
    await inscricao.unsubscribe();
  }
}

/**
 * Renova no servidor a inscrição que este navegador já tem (o PUT regrava o endereço para esta conta
 * e conta de novo os 180 dias da retenção). Roda uma vez por carga da casca, sem pedir permissão nem
 * mostrar nada: só com a conta ATIVA, a permissão concedida, uma inscrição e o push ligado (chave).
 * Nunca rejeita.
 */
export async function renovarAvisos(
  conta: Pick<Conta, "estado"> | null | undefined,
  ambiente: AmbienteDosAvisos = ambienteDoNavegador(),
): Promise<void> {
  try {
    if (conta?.estado !== "ATIVA" || ambiente.notificacao?.permission !== "granted") {
      return;
    }
    const inscricao = await inscricaoAtual(ambiente);
    if (inscricao === null || (await ambiente.api.obterChavePublica()) === null) {
      return;
    }
    const corpo = corpoDaInscricao(inscricao.toJSON());
    if (corpo !== null) {
      await ambiente.api.inscrever(corpo);
    }
  } catch {
    // Sem rede ou sem sessão: a próxima carga tenta de novo.
  }
}
