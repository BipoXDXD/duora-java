#!/usr/bin/env node
// Verifica uma chamada de voz (WebRTC/TURN) no Chrome do emulador Android (AVD duora-pixel).
//
// Uso: node scripts/android/voz-check.mjs --porta 8080 --sessao <arquivo-0600.json>
//        [--papel destinatario|iniciador] [--desktop-resumo <arquivo.json>] [--nome voz]
//
// Pré-requisito: emulador ligado (scripts/android/emulador.sh subir) e a aplicação servindo em
// localhost:<porta> nesta máquina. O arquivo de --sessao deve ter permissão 0600 (sem segredo em
// argumentos de linha de comando nem logs).
//
// Gera target/android/voz-relatorio.json apenas com agregados (relay selecionado, deltas de
// pacotes/bytes/energia e caminhos das capturas PNG; sem SDP, credenciais, áudio ou cookies).

import {
  existsSync, lstatSync, mkdirSync, readFileSync, realpathSync, writeFileSync,
} from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

import { cabecalhoDaCsp } from './conta-check.mjs';
import {
  Falha, PORTA_CDP, SAIDA, abrirNoChrome, capturarTela, criarAdb, exigirEmuladorPronto, lerTela,
  prepararChrome, resolverAdb, tocarNo,
} from './pwa-check.mjs';

const CHROME = 'com.android.chrome';
const CODIGOS_DOS_SINAIS = Object.freeze({ SIGINT: 130, SIGTERM: 143 });
const TIMEOUT_CHAMADA_MS = 30000;
const TIMEOUT_MIDIA_MS = 20000;

const esperar = (ms) => new Promise((r) => setTimeout(r, ms));
const log = (msg) => console.log(`==> ${msg}`);

/** Aguarda até {@code timeoutMs} pelo aparecimento de um arquivo auxiliar sem falhar se ausente. */
export async function esperarArquivo(caminho, { timeoutMs = 15000, intervaloMs = 200, existe = existsSync } = {}) {
  const limite = Date.now() + timeoutMs;
  while (Date.now() < limite) {
    if (existe(caminho)) return true;
    await esperar(intervaloMs);
  }
  return existe(caminho);
}

/** Ordem dos passos executados em uma rodada completa de voz no emulador. */
export const PASSOS = Object.freeze([
  'validarSessao',
  'prepararChromeVoz',
  'abrirVoz',
  'injetarSondaWebRtc',
  'aplicarCookiesSessao',
  'recarregarComSessao',
  'acionarChamada',
  'garantirReproducao',
  'coletarEstatisticas',
  'capturarTelaAndroid',
  'gravarRelatorio',
]);

/** Passos da rodada para o papel informado. */
export function passosDaRodada({ papel = 'destinatario' } = {}) {
  if (papel !== 'destinatario' && papel !== 'iniciador') {
    throw new Falha(`--papel inválido: ${papel} (use destinatario ou iniciador)`);
  }
  return [...PASSOS];
}

/**
 * Lê e valida o arquivo JSON de sessão com permissão estrita 0600 (ou 0400).
 * Nunca expõe valores de cookie em mensagens de erro.
 */
export function validarArquivoSessao0600(caminho, fsOps = { existsSync, lstatSync, readFileSync }) {
  if (!caminho) throw new Falha('informe --sessao <arquivo-0600.json>');
  if (!fsOps.existsSync(caminho)) throw new Falha(`arquivo de sessão ausente: ${caminho}`);
  const st = fsOps.lstatSync(caminho);
  if (typeof st.isSymbolicLink === 'function' && st.isSymbolicLink()) {
    throw new Falha(`arquivo de sessão não pode ser symlink: ${caminho}`);
  }
  if (typeof st.isFile === 'function' && !st.isFile()) {
    throw new Falha(`arquivo de sessão inválido: ${caminho}`);
  }
  if ((st.mode & 0o077) !== 0) {
    throw new Falha(`arquivo de sessão exige permissão 0600 (sem acesso de grupo/outros): ${caminho}`);
  }
  let dados;
  try {
    dados = JSON.parse(fsOps.readFileSync(caminho, 'utf8'));
  } catch {
    throw new Falha(`arquivo de sessão não é JSON válido: ${caminho}`);
  }
  if (!dados || typeof dados !== 'object' || typeof dados.caminho !== 'string' || !dados.caminho.startsWith('/')) {
    throw new Falha(`arquivo de sessão precisa de caminho iniciado por '/': ${caminho}`);
  }
  const temCookieUnico = typeof dados.cookie === 'string' && dados.cookie.includes('=');
  const temListaCookies = Array.isArray(dados.cookies) && dados.cookies.length > 0
    && dados.cookies.every((c) => c && typeof c.name === 'string' && c.name && typeof c.value === 'string');
  if (!temCookieUnico && !temListaCookies) {
    throw new Falha(`arquivo de sessão sem credenciais de cookie válidas: ${caminho}`);
  }
  return dados;
}

/** Converte a sessão lida do arquivo 0600 em parâmetros para Network.setCookie no CDP. */
export function cookiesParaCdp(sessao, base) {
  const lista = [];
  if (typeof sessao.cookie === 'string' && sessao.cookie.includes('=')) {
    const par = sessao.cookie.split(';', 1)[0].trim();
    const sep = par.indexOf('=');
    if (sep > 0) {
      lista.push({ name: par.slice(0, sep).trim(), value: par.slice(sep + 1).trim() });
    }
  }
  if (Array.isArray(sessao.cookies)) {
    for (const item of sessao.cookies) {
      lista.push({ name: item.name, value: item.value, path: item.path ?? '/', httpOnly: item.httpOnly ?? true });
    }
  }
  return lista.map((c) => ({
    name: c.name,
    value: c.value,
    url: base,
    path: c.path ?? '/',
    httpOnly: c.httpOnly ?? true,
    sameSite: 'Strict',
  }));
}

/** Configura o Chrome no emulador com captura de áudio sintética para o emulador sem microfone físico. */
export function prepararChromeVoz(adb) {
  prepararChrome(adb, true);
  adb.shell(
    'echo "_ --disable-fre --no-default-browser-check --no-first-run --disable-features=Translate '
    + '--use-fake-device-for-media-stream" > /data/local/tmp/chrome-command-line',
  );
  adb.shell(`pm grant ${CHROME} android.permission.RECORD_AUDIO`);
  adb.shell(`am force-stop ${CHROME}`);
}

/**
 * Instrumentação em memória via Page.addScriptToEvaluateOnNewDocument.
 * Expõe apenas o par selecionado (tipos local/remoto e relayProtocol) e contadores agregados
 * de áudio recebido, nunca SDP, candidatos ICE, IPs ou credenciais.
 */
export function scriptSondaWebRtc() {
  return `(() => {
    if (window.__duoraVozSondaInstalada) return;
    window.__duoraVozSondaInstalada = true;
    const Orig = window.RTCPeerConnection;
    if (!Orig) return;
    const conexoes = [];
    function Envoltorio(config) {
      const pc = new Orig(config);
      conexoes.push(pc);
      return pc;
    }
    Envoltorio.prototype = Orig.prototype;
    Object.setPrototypeOf(Envoltorio, Orig);
    window.RTCPeerConnection = Envoltorio;
    window.__duoraVozConectada = () => conexoes.some((c) => c.connectionState === 'connected' && c.signalingState === 'stable');
    window.__duoraVozAmostrar = async () => {
      const pc = [...conexoes].reverse().find((c) => c.connectionState !== 'closed');
      if (!pc) return null;
      const stats = await pc.getStats();
      let selectedPairId = null;
      stats.forEach((r) => {
        if (r.type === 'transport' && r.selectedCandidatePairId) selectedPairId = r.selectedCandidatePairId;
      });
      const par = selectedPairId ? stats.get(selectedPairId) : null;
      const local = par ? stats.get(par.localCandidateId) : null;
      const remoto = par ? stats.get(par.remoteCandidateId) : null;
      let packetsReceived = 0;
      let bytesReceived = 0;
      let totalAudioEnergy = 0;
      stats.forEach((r) => {
        if (r.type === 'inbound-rtp' && r.kind === 'audio') {
          packetsReceived += Number(r.packetsReceived ?? 0);
          bytesReceived += Number(r.bytesReceived ?? 0);
          totalAudioEnergy += Number(r.totalAudioEnergy ?? 0);
        }
      });
      return {
        parEstado: par?.state ?? null,
        localCandidateType: local?.candidateType ?? null,
        remoteCandidateType: remoto?.candidateType ?? null,
        relayProtocol: local?.relayProtocol ?? remoto?.relayProtocol ?? null,
        packetsReceived,
        bytesReceived,
        totalAudioEnergy,
      };
    };
  })();`;
}

/** Resume e valida deltas positivos entre duas amostras do mesmo peer WebRTC. */
export function extrairResumoEstatisticas(antes, depois, { exigirEnergia = true } = {}) {
  if (!antes || !depois) {
    throw new Falha('estatísticas WebRTC ausentes para comparar duas amostras');
  }
  const localType = depois.localCandidateType ?? null;
  const remoteType = depois.remoteCandidateType ?? null;
  const relaySelecionado = localType === 'relay' || remoteType === 'relay';
  const pacotesRecebidosDelta = Number(depois.packetsReceived ?? 0) - Number(antes.packetsReceived ?? 0);
  const bytesRecebidosDelta = Number(depois.bytesReceived ?? 0) - Number(antes.bytesReceived ?? 0);
  const energiaAudioDelta = Number(depois.totalAudioEnergy ?? 0) - Number(antes.totalAudioEnergy ?? 0);

  if (!relaySelecionado) {
    throw new Falha(`par selecionado sem relay (local=${localType}, remoto=${remoteType})`);
  }
  if (pacotesRecebidosDelta <= 0 || bytesRecebidosDelta <= 0) {
    throw new Falha(`sem tráfego crescente de áudio recebido (Δpacotes=${pacotesRecebidosDelta}, Δbytes=${bytesRecebidosDelta})`);
  }
  if (exigirEnergia && energiaAudioDelta <= 0) {
    throw new Falha(`energia de áudio recebido não cresceu (Δenergia=${energiaAudioDelta})`);
  }

  return {
    relaySelecionado,
    localCandidateType: localType,
    remoteCandidateType: remoteType,
    relayProtocol: depois.relayProtocol ?? null,
    pacotesRecebidosDelta,
    bytesRecebidosDelta,
    energiaAudioDelta,
  };
}

function sanitizarPonta(ponta) {
  if (!ponta || typeof ponta !== 'object') return undefined;
  return {
    relaySelecionado: Boolean(ponta.relaySelecionado),
    localCandidateType: typeof ponta.localCandidateType === 'string' ? ponta.localCandidateType : null,
    remoteCandidateType: typeof ponta.remoteCandidateType === 'string' ? ponta.remoteCandidateType : null,
    relayProtocol: typeof ponta.relayProtocol === 'string' ? ponta.relayProtocol : null,
    pacotesRecebidosDelta: Number(ponta.pacotesRecebidosDelta ?? 0),
    bytesRecebidosDelta: Number(ponta.bytesRecebidosDelta ?? 0),
    energiaAudioDelta: Number(ponta.energiaAudioDelta ?? 0),
    captura: typeof ponta.captura === 'string' ? ponta.captura : null,
  };
}

/** Garante whitelist estrita de agregados no relatório gravado em disco. */
export function sanitizarRelatorio(bruto) {
  const saida = {
    ok: Boolean(bruto.ok),
    serial: typeof bruto.serial === 'string' ? bruto.serial : null,
    base: typeof bruto.base === 'string' ? bruto.base : null,
    papel: typeof bruto.papel === 'string' ? bruto.papel : null,
    android: sanitizarPonta(bruto.android),
    desktop: sanitizarPonta(bruto.desktop),
    capturas: bruto.capturas && typeof bruto.capturas === 'object'
      ? {
          android: typeof bruto.capturas.android === 'string' ? bruto.capturas.android : null,
          desktop: typeof bruto.capturas.desktop === 'string' ? bruto.capturas.desktop : null,
        }
      : undefined,
  };
  if (typeof bruto.erro === 'string' && bruto.erro.length > 0) {
    saida.erro = bruto.erro;
  }
  return Object.fromEntries(Object.entries(saida).filter(([, v]) => v !== undefined));
}

function lerArgumentos() {
  const { values } = parseArgs({
    options: {
      porta: { type: 'string' },
      sessao: { type: 'string' },
      papel: { type: 'string', default: 'destinatario' },
      'desktop-resumo': { type: 'string' },
      nome: { type: 'string', default: 'voz' },
    },
  });
  const porta = Number(values.porta);
  if (!Number.isInteger(porta) || porta <= 0 || porta > 65535 || !values.sessao) {
    console.error('uso: node scripts/android/voz-check.mjs --porta <n> --sessao <arquivo-0600.json> '
      + '[--papel destinatario|iniciador] [--desktop-resumo <arquivo.json>] [--nome voz]');
    process.exit(2);
  }
  if (!/^[\w.-]+$/.test(values.nome)) throw new Falha(`--nome inválido: ${values.nome}`);
  return { ...values, porta };
}

async function avaliar(cdp, expressao) {
  const { result, exceptionDetails } = await cdp.enviar('Runtime.evaluate', {
    expression: expressao,
    awaitPromise: true,
    returnByValue: true,
  });
  if (exceptionDetails) {
    throw new Falha(`JS falhou: ${exceptionDetails.exception?.description ?? exceptionDetails.text}`);
  }
  return result.value;
}

async function esperarCondicao(cdp, expressao, descricao, timeoutMs = TIMEOUT_CHAMADA_MS) {
  const limite = Date.now() + timeoutMs;
  while (Date.now() < limite) {
    if (await avaliar(cdp, expressao)) return;
    await esperar(500);
  }
  throw new Falha(`tempo esgotado esperando ${descricao}`);
}

async function clicarBotaoPorTexto(cdp, textos) {
  return avaliar(cdp, `(() => {
    const alvos = ${JSON.stringify(textos)};
    const botoes = [...document.querySelectorAll('button')];
    const b = botoes.find((el) => alvos.includes((el.textContent ?? '').trim()));
    if (!b) return false;
    b.click();
    return true;
  })()`);
}

async function concederMicrofoneSePromptAparecer(adb) {
  for (let i = 0; i < 3; i++) {
    const nos = await lerTela(adb);
    const prompt = nos.find((n) => n.package === CHROME && /microfone|microphone|record audio/i.test(n.texto));
    const permitir = nos.find((n) => n.package === CHROME && /^(allow|permitir|while using the app)$/i.test(n.texto.trim()));
    if (prompt && permitir) {
      tocarNo(adb, permitir);
      await esperar(800);
      return;
    }
    await esperar(500);
  }
}

const EXECUTORES = {
  validarSessao({ args }) {
    const sessao = validarArquivoSessao0600(args.sessao);
    return { sessao };
  },
  prepararChromeVoz({ adb }) {
    prepararChromeVoz(adb);
  },
  async abrirVoz({ adb, base, sessao, resultado }) {
    const cdp = await abrirNoChrome(adb, `${base}/`, base);
    await cdp.enviar('Page.enable');
    await cdp.enviar('Runtime.enable');
    await cdp.enviar('Network.enable');
    let documentoVisto = false;
    cdp.ouvir('Network.responseReceived', (p) => {
      if (p.type === 'Document' && !documentoVisto && p.response?.url?.startsWith(base)) {
        documentoVisto = true;
        if (!cabecalhoDaCsp(p.response.headers)) {
          resultado.cspAusente = true;
        }
      }
    });
    const origem = new URL(base).origin;
    await cdp.enviar('Browser.grantPermissions', { origin: origem, permissions: ['audioCapture'] }).catch(() => undefined);
    return { cdp, urlAlvo: `${base}${sessao.caminho}` };
  },
  async injetarSondaWebRtc({ cdp }) {
    await cdp.enviar('Page.addScriptToEvaluateOnNewDocument', { source: scriptSondaWebRtc() });
  },
  async aplicarCookiesSessao({ cdp, sessao, base }) {
    const cookies = cookiesParaCdp(sessao, base);
    for (const cookie of cookies) {
      const res = await cdp.enviar('Network.setCookie', cookie);
      if (!res?.success) throw new Falha('falha ao injetar cookie de sessão via CDP');
    }
  },
  async recarregarComSessao({ cdp, urlAlvo, resultado }) {
    await cdp.enviar('Page.navigate', { url: urlAlvo });
    await esperarCondicao(cdp, "document.readyState === 'complete'", 'carregamento da tela de voz');
    if (resultado.cspAusente) {
      throw new Falha('documento sem Content-Security-Policy');
    }
  },
  async acionarChamada({ cdp, adb, args }) {
    if (args.papel === 'iniciador') {
      await esperarCondicao(
        cdp,
        "[...document.querySelectorAll('button')].some((b) => ['Ligar por voz', 'Entrar na voz'].includes((b.textContent ?? '').trim()))",
        'botão iniciar voz',
      );
      await clicarBotaoPorTexto(cdp, ['Ligar por voz', 'Entrar na voz']);
    } else {
      await esperarCondicao(
        cdp,
        "[...document.querySelectorAll('button')].some((b) => ['Aceitar', 'Ligar microfone', 'Desligar microfone'].includes((b.textContent ?? '').trim()))",
        'chamada recebida ou ativa',
      );
      await clicarBotaoPorTexto(cdp, ['Aceitar']);
    }
    await esperarCondicao(
      cdp,
      "Boolean(window.__duoraVozConectada?.()) && [...document.querySelectorAll('button')].some((b) => ['Ligar microfone', 'Desligar microfone'].includes((b.textContent ?? '').trim()))",
      'chamada ativa e conectada no aparelho',
    );
    for (let tentativa = 0; tentativa < 3; tentativa++) {
      const jaLigado = await avaliar(
        cdp,
        "[...document.querySelectorAll('button')].some((b) => (b.textContent ?? '').trim() === 'Desligar microfone')",
      );
      if (jaLigado) break;
      const ligouMic = await clicarBotaoPorTexto(cdp, ['Ligar microfone']);
      if (ligouMic) {
        await concederMicrofoneSePromptAparecer(adb);
      }
      await esperar(500);
    }
    await esperarCondicao(
      cdp,
      "[...document.querySelectorAll('button')].some((b) => (b.textContent ?? '').trim() === 'Desligar microfone')",
      'microfone ligado no aparelho',
      10000,
    );
  },
  async garantirReproducao({ cdp }) {
    await esperar(1000);
    await clicarBotaoPorTexto(cdp, ['Ouvir áudio']);
    await esperar(300);
  },
  async coletarEstatisticas({ cdp, args, resultado }) {
    await esperarCondicao(
      cdp,
      `window.__duoraVozAmostrar().then((a) => Boolean(a && a.parEstado === 'succeeded' && a.packetsReceived > 0))`,
      'par WebRTC conectado com pacotes recebidos',
      TIMEOUT_MIDIA_MS,
    );
    const amostra1 = await avaliar(cdp, 'window.__duoraVozAmostrar()');
    await esperar(2500);
    const amostra2 = await avaliar(cdp, 'window.__duoraVozAmostrar()');
    const resumoAndroid = extrairResumoEstatisticas(amostra1, amostra2, { exigirEnergia: true });
    resultado.android = resumoAndroid;
    if (args['desktop-resumo'] && await esperarArquivo(args['desktop-resumo'])) {
      const desktopBruto = JSON.parse(readFileSync(args['desktop-resumo'], 'utf8'));
      resultado.desktop = desktopBruto;
    }
  },
  async capturarTelaAndroid({ adb, args, resultado }) {
    const caminho = capturarTela(adb, join(SAIDA, `${args.nome}-android.png`));
    resultado.android = { ...resultado.android, captura: caminho };
    resultado.capturas = {
      android: caminho,
      desktop: resultado.desktop?.captura ?? null,
    };
    log(`captura Android: ${caminho}`);
  },
  gravarRelatorio({ resultado }) {
    resultado.ok = true;
  },
};

async function main() {
  const args = lerArgumentos();
  const adb = criarAdb(resolverAdb());
  const base = `http://localhost:${args.porta}`;
  mkdirSync(SAIDA, { recursive: true });
  const resultado = { ok: false, serial: `emulator-${process.env.DUORA_AVD_PORTA ?? '5580'}`, base, papel: args.papel };
  let contexto = { args, adb, base, resultado, cdp: undefined };

  exigirEmuladorPronto(adb);

  let limpo = false;
  const limpar = () => {
    if (limpo) return;
    limpo = true;
    contexto.cdp?.fechar();
    try { adb.executar(['forward', '--remove', `tcp:${PORTA_CDP}`]); } catch { /* já removido */ }
    try { adb.executar(['reverse', '--remove', `tcp:${args.porta}`]); } catch { /* já removido */ }
    const caminhoRelatorio = join(SAIDA, 'voz-relatorio.json');
    writeFileSync(caminhoRelatorio, `${JSON.stringify(sanitizarRelatorio(resultado), null, 2)}\n`);
    log(`relatório: ${caminhoRelatorio}`);
  };

  for (const [sinal, codigo] of Object.entries(CODIGOS_DOS_SINAIS)) {
    process.once(sinal, () => {
      resultado.ok = false;
      resultado.erro = `interrompido por ${sinal}`;
      limpar();
      process.exit(codigo);
    });
  }

  try {
    adb.executar(['reverse', `tcp:${args.porta}`, `tcp:${args.porta}`]);
    for (const passo of passosDaRodada(args)) {
      log(`passo: ${passo}`);
      contexto = { ...contexto, ...(await EXECUTORES[passo](contexto)) };
    }
  } catch (e) {
    resultado.ok = false;
    resultado.erro = e.message;
    try {
      resultado.capturas = {
        ...resultado.capturas,
        android: capturarTela(adb, join(SAIDA, `${args.nome}-android-falha.png`)),
      };
    } catch { /* sem tela */ }
    throw e;
  } finally {
    limpar();
  }
}

if (process.argv[1] && realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((e) => {
    console.error(`erro: ${e instanceof Falha ? e.message : e.stack}`);
    process.exit(1);
  });
}
