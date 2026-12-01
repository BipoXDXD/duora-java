import { afterEach, describe, expect, it, vi } from "vitest";
import type { InscricaoDoNavegador } from "../api/push";
import { MENSAGEM_DE_CAPACIDADES } from "../sw/notificacao";
import {
  ativarAvisos,
  avisosAtivos,
  situacaoDosAvisos,
  desativarAvisos,
  ESPERA_DO_WORKER_MS,
  renovarAvisos,
  type AmbienteDosAvisos,
  type InscricaoNoNavegador,
} from "./avisos";

// Uma chave VAPID pública de 65 bytes em base64url (0x04 seguido de 64 bytes).
const CHAVE = "B" + "A".repeat(86);
const ENDPOINT = "https://fcm.googleapis.com/fcm/send/abc";

function inscricaoFalsa(endpoint = ENDPOINT) {
  return {
    endpoint,
    toJSON: () => ({ endpoint, keys: { p256dh: "chave-p256dh", auth: "chave-auth" } }),
    unsubscribe: vi.fn(() => Promise.resolve(true)),
  } satisfies InscricaoNoNavegador;
}

interface Opcoes {
  permissao?: NotificationPermission;
  resposta?: NotificationPermission;
  chave?: string | null;
  existente?: InscricaoNoNavegador | null;
  workerResponde?: boolean;
  inscreverFalha?: boolean;
}

/** Um navegador em memória: worker, PushManager, Notification, permissions e a API de push. */
function ambienteFalso({
  permissao = "default",
  resposta = "granted",
  chave = CHAVE,
  existente = null,
  workerResponde = true,
  inscreverFalha = false,
}: Opcoes = {}) {
  const nova = inscricaoFalsa("https://fcm.googleapis.com/fcm/send/nova");
  const ouvintes = new Set<() => void>();
  const status = { state: "prompt" as PermissionState };
  const notificacao = {
    permission: permissao,
    requestPermission: vi.fn(() => Promise.resolve(resposta)),
  };
  const pushManager = {
    getSubscription: vi.fn(() => Promise.resolve(existente)),
    subscribe: vi.fn((_opcoes: { userVisibleOnly: true; applicationServerKey: Uint8Array<ArrayBuffer> }) =>
      Promise.resolve<InscricaoNoNavegador>(nova),
    ),
  };
  const registro = {
    active: {
      postMessage: vi.fn((mensagem: unknown, transferir: Transferable[]) => {
        const porta = transferir[0] as MessagePort;
        if (workerResponde && mensagem === MENSAGEM_DE_CAPACIDADES) {
          porta.postMessage({ push: true });
        }
      }),
    },
    pushManager,
  };
  const api = {
    obterChavePublica: vi.fn(() => Promise.resolve(chave)),
    inscrever: vi.fn((_corpo: InscricaoDoNavegador) =>
      inscreverFalha ? Promise.reject(new Error("rede")) : Promise.resolve(),
    ),
    removerInscricao: vi.fn((_endpoint: string) => Promise.resolve()),
  };
  const ambiente: AmbienteDosAvisos = {
    trabalhador: { ready: Promise.resolve(registro), getRegistration: () => Promise.resolve(registro) },
    temPushManager: true,
    notificacao,
    permissoes: {
      query: () =>
        Promise.resolve({
          get state() {
            return status.state;
          },
          addEventListener: (_tipo: "change", fn: () => void) => {
            ouvintes.add(fn);
          },
          removeEventListener: (_tipo: "change", fn: () => void) => {
            ouvintes.delete(fn);
          },
        }),
    },
    api,
  };
  return {
    ambiente,
    api,
    notificacao,
    pushManager,
    nova,
    conceder: () => {
      status.state = "granted";
      notificacao.permission = "granted";
      for (const fn of [...ouvintes]) {
        fn();
      }
    },
  };
}

afterEach(() => {
  vi.useRealTimers();
});

describe("ativarAvisos", () => {
  it("semPushManagerIndisponivel", async () => {
    const { ambiente, notificacao, api } = ambienteFalso();

    const resultado = await ativarAvisos(undefined, { ...ambiente, temPushManager: false });

    expect(resultado).toBe("indisponivel");
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
    expect(api.inscrever).not.toHaveBeenCalled();
  });

  it("pushDesligadoNoServidorNaoPedePermissao", async () => {
    const { ambiente, notificacao } = ambienteFalso({ chave: null });

    expect(await ativarAvisos(undefined, ambiente)).toBe("desligado");
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
  });

  it("negadaAntesNaoPergunta", async () => {
    const { ambiente, notificacao } = ambienteFalso({ permissao: "denied" });

    expect(await ativarAvisos(undefined, ambiente)).toBe("negado");
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
  });

  it("negadaNoPedidoNaoFazPut", async () => {
    const { ambiente, api, pushManager } = ambienteFalso({ resposta: "denied" });

    expect(await ativarAvisos(undefined, ambiente)).toBe("negado");
    expect(pushManager.subscribe).not.toHaveBeenCalled();
    expect(api.inscrever).not.toHaveBeenCalled();
  });

  it("defaultViraAdiadoEFazPutSeConcederDepois", async () => {
    const falso = ambienteFalso({ resposta: "default" });
    const aoAtivarDepois = vi.fn();

    expect(await ativarAvisos(aoAtivarDepois, falso.ambiente)).toBe("adiado");
    expect(falso.api.inscrever).not.toHaveBeenCalled();

    falso.conceder();

    await vi.waitFor(() => {
      expect(aoAtivarDepois).toHaveBeenCalledOnce();
    });
    expect(falso.api.inscrever).toHaveBeenCalledWith({
      endpoint: falso.nova.endpoint,
      chaves: { p256dh: "chave-p256dh", auth: "chave-auth" },
    });
  });

  it("doisAdiadosSeguidosInscrevemUmaVezSoAoConceder", async () => {
    const falso = ambienteFalso({ resposta: "default" });
    const aoAtivarDepois = vi.fn();

    await ativarAvisos(aoAtivarDepois, falso.ambiente);
    await ativarAvisos(aoAtivarDepois, falso.ambiente);
    falso.conceder();

    await vi.waitFor(() => {
      expect(aoAtivarDepois).toHaveBeenCalled();
    });
    await new Promise((r) => setTimeout(r, 0));
    expect(falso.api.inscrever).toHaveBeenCalledOnce();
    expect(aoAtivarDepois).toHaveBeenCalledOnce();
  });

  it("workerSemRespostaEm1sPedeAtualizar", async () => {
    vi.useFakeTimers();
    const { ambiente, notificacao } = ambienteFalso({ workerResponde: false });
    let resultado: string | null = null;

    void ativarAvisos(undefined, ambiente).then((r) => (resultado = r));
    await vi.advanceTimersByTimeAsync(ESPERA_DO_WORKER_MS - 1);
    expect(resultado).toBeNull();

    await vi.advanceTimersByTimeAsync(1);
    expect(resultado).toBe("atualizar");
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
  });

  it("inscricaoExistenteEReusada", async () => {
    const existente = inscricaoFalsa();
    const { ambiente, api, pushManager } = ambienteFalso({ permissao: "granted", existente });

    expect(await ativarAvisos(undefined, ambiente)).toBe("ativado");
    expect(pushManager.subscribe).not.toHaveBeenCalled();
    expect(api.inscrever).toHaveBeenCalledWith({
      endpoint: ENDPOINT,
      chaves: { p256dh: "chave-p256dh", auth: "chave-auth" },
    });
  });

  it("novaInscricaoUsaAChavePublicaEOAvisoVisivel", async () => {
    const { ambiente, pushManager } = ambienteFalso();

    expect(await ativarAvisos(undefined, ambiente)).toBe("ativado");
    const opcoes = pushManager.subscribe.mock.calls[0]?.[0];
    expect(opcoes?.userVisibleOnly).toBe(true);
    expect(opcoes?.applicationServerKey).toHaveLength(65);
    expect(opcoes?.applicationServerKey[0]).toBe(4);
  });

  it("putQueFalhaDevolveFalhou", async () => {
    const { ambiente } = ambienteFalso({ inscreverFalha: true });

    expect(await ativarAvisos(undefined, ambiente)).toBe("falhou");
  });
});

describe("avisosAtivos", () => {
  it("concedidaComInscricaoEstaAtivo", async () => {
    const { ambiente } = ambienteFalso({ permissao: "granted", existente: inscricaoFalsa() });

    expect(await avisosAtivos(ambiente)).toBe(true);
  });

  it("concedidaSemInscricaoNaoEstaAtivo", async () => {
    const { ambiente } = ambienteFalso({ permissao: "granted" });

    expect(await avisosAtivos(ambiente)).toBe(false);
  });
});

describe("desativarAvisos", () => {
  it("desativarApagaNoServidorEDesinscreve", async () => {
    const existente = inscricaoFalsa();
    const { ambiente, api } = ambienteFalso({ permissao: "granted", existente });

    await desativarAvisos(ambiente);

    expect(api.removerInscricao).toHaveBeenCalledWith(ENDPOINT);
    expect(existente.unsubscribe).toHaveBeenCalledOnce();
  });

  it("deleteQueFalhaAindaDesinscreveELanca", async () => {
    const existente = inscricaoFalsa();
    const { ambiente, api } = ambienteFalso({ permissao: "granted", existente });
    api.removerInscricao.mockRejectedValueOnce(new Error("rede"));

    await expect(desativarAvisos(ambiente)).rejects.toThrow("rede");
    expect(existente.unsubscribe).toHaveBeenCalledOnce();
  });

  it("semNavegadorCompativelNaoFazNada", async () => {
    const { ambiente, api } = ambienteFalso();

    await desativarAvisos({ ...ambiente, trabalhador: null });

    expect(api.removerInscricao).not.toHaveBeenCalled();
  });
});

describe("renovarAvisos", () => {
  const ATIVA = { estado: "ATIVA" } as const;

  it("ativaConcedidaComInscricaoRenovaNoServidor", async () => {
    const { ambiente, api } = ambienteFalso({ permissao: "granted", existente: inscricaoFalsa() });

    await renovarAvisos(ATIVA, ambiente);

    expect(api.inscrever).toHaveBeenCalledWith({
      endpoint: ENDPOINT,
      chaves: { p256dh: "chave-p256dh", auth: "chave-auth" },
    });
  });

  it("semInscricaoNaoRenova", async () => {
    const { ambiente, api, pushManager } = ambienteFalso({ permissao: "granted" });

    await renovarAvisos(ATIVA, ambiente);

    expect(api.inscrever).not.toHaveBeenCalled();
    expect(pushManager.subscribe).not.toHaveBeenCalled();
  });

  it.each<NotificationPermission>(["denied", "default"])("permissao %s nao renova", async (permissao) => {
    const { ambiente, api, notificacao } = ambienteFalso({ permissao, existente: inscricaoFalsa() });

    await renovarAvisos(ATIVA, ambiente);

    expect(api.inscrever).not.toHaveBeenCalled();
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
  });

  it("chaveNullNaoRenova", async () => {
    const { ambiente, api } = ambienteFalso({ permissao: "granted", existente: inscricaoFalsa(), chave: null });

    await renovarAvisos(ATIVA, ambiente);

    expect(api.inscrever).not.toHaveBeenCalled();
  });

  it("contaQueNaoEstaAtivaNaoRenova", async () => {
    const { ambiente, api } = ambienteFalso({ permissao: "granted", existente: inscricaoFalsa() });

    await renovarAvisos({ estado: "AGUARDANDO_VERIFICACAO" }, ambiente);
    await renovarAvisos(null, ambiente);

    expect(api.inscrever).not.toHaveBeenCalled();
  });

  it("putQueFalhaNaoQuebraNada", async () => {
    const { ambiente, api } = ambienteFalso({
      permissao: "granted",
      existente: inscricaoFalsa(),
      inscreverFalha: true,
    });

    await expect(renovarAvisos(ATIVA, ambiente)).resolves.toBeUndefined();
    expect(api.inscrever).toHaveBeenCalledOnce();
  });
});

describe("situação dos avisos", () => {
  it("servidorDesligadoMesmoComInscricaoAntiga", async () => {
    const { ambiente } = ambienteFalso({ chave: null, permissao: "granted", existente: inscricaoFalsa() });
    expect(await situacaoDosAvisos(ambiente)).toBe("desligados");
  });
  it("servidorLigadoSemInscricao", async () => {
    const { ambiente, notificacao } = ambienteFalso();
    expect(await situacaoDosAvisos(ambiente)).toBe("inativos");
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
  });
  it("servidorLigadoComInscricao", async () => {
    const { ambiente } = ambienteFalso({ permissao: "granted", existente: inscricaoFalsa() });
    expect(await situacaoDosAvisos(ambiente)).toBe("ativos");
  });
  it("falhaTransitoriaNaoViraServidorDesligado", async () => {
    const { ambiente } = ambienteFalso();
    ambiente.api.obterChavePublica = () => Promise.reject(new Error("rede"));
    await expect(situacaoDosAvisos(ambiente)).rejects.toThrow("rede");
  });
  it("iosForaDaTelaDeInicioRecebeInstrucaoPropria", async () => {
    const { ambiente, notificacao } = ambienteFalso();
    expect(await ativarAvisos(undefined, { ...ambiente, iosForaDaTelaDeInicio: true })).toBe("telaDeInicio");
    expect(notificacao.requestPermission).not.toHaveBeenCalled();
  });
});
