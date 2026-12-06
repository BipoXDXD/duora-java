// Testes do voz-check sem emulador: node --test 'scripts/android/*.test.mjs'
import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  PASSOS, cookiesParaCdp, esperarArquivo, extrairResumoEstatisticas, passosDaRodada, prepararChromeVoz,
  sanitizarRelatorio, scriptSondaWebRtc, validarArquivoSessao0600,
} from './voz-check.mjs';
import { Falha } from './pwa-check.mjs';

function adbFalso({ sdk = 35 } = {}) {
  const comandos = [];
  return {
    comandos,
    shell(comando) {
      comandos.push(comando);
      return comando === 'getprop ro.build.version.sdk' ? `${sdk}\n` : '';
    },
  };
}

function fsFalso({ existe = true, symlink = false, arquivo = true, mode = 0o100600, conteudo = '{}' } = {}) {
  return {
    existsSync: () => existe,
    lstatSync: () => ({
      mode,
      isSymbolicLink: () => symlink,
      isFile: () => arquivo,
    }),
    readFileSync: () => conteudo,
  };
}

test('sessao0600AceitaArquivoValidoERecusaPermissaoAbertaOuSymlink', () => {
  const valido = JSON.stringify({ caminho: '/conexoes/123', cookie: 'duora_sessao=segredo-teste' });
  const lido = validarArquivoSessao0600('/tmp/sessao.json', fsFalso({ mode: 0o100600, conteudo: valido }));
  assert.equal(lido.caminho, '/conexoes/123');

  assert.throws(
    () => validarArquivoSessao0600('/tmp/sessao.json', fsFalso({ mode: 0o100644, conteudo: valido })),
    (e) => e instanceof Falha && /0600/.test(e.message),
  );
  assert.throws(
    () => validarArquivoSessao0600('/tmp/sessao.json', fsFalso({ symlink: true, conteudo: valido })),
    (e) => e instanceof Falha && /symlink/.test(e.message),
  );
  assert.throws(
    () => validarArquivoSessao0600('/tmp/sessao.json', fsFalso({ existe: false })),
    (e) => e instanceof Falha && /ausente/.test(e.message),
  );
});

test('cookiesParaCdpPreservaHttpOnlyESameSiteStrict', () => {
  const cookies = cookiesParaCdp(
    { caminho: '/encontros/abc', cookie: 'duora_sessao=tok123; Path=/' },
    'http://localhost:8080',
  );
  assert.deepEqual(cookies, [{
    name: 'duora_sessao',
    value: 'tok123',
    url: 'http://localhost:8080',
    path: '/',
    httpOnly: true,
    sameSite: 'Strict',
  }]);
});

test('prepararChromeVozConfiguraDispositivoFakeEPermissaoAudio', () => {
  const adb = adbFalso({ sdk: 35 });

  prepararChromeVoz(adb);

  assert.ok(adb.comandos.some((c) => c.includes('--use-fake-device-for-media-stream')));
  assert.ok(adb.comandos.includes('pm grant com.android.chrome android.permission.RECORD_AUDIO'));
});

test('ordemDosPassosInjetaSondaAntesDeNavegarParaVoz', () => {
  const passos = passosDaRodada({ papel: 'destinatario' });
  assert.ok(passos.indexOf('injetarSondaWebRtc') >= 0);
  assert.ok(passos.indexOf('injetarSondaWebRtc') < passos.indexOf('recarregarComSessao'));
  assert.deepEqual(passos, [...PASSOS]);
  assert.throws(() => passosDaRodada({ papel: 'invalido' }), Falha);
});

test('extrairResumoEstatisticasExigeRelayEPacotesEEnergiaCrescentes', () => {
  const antes = {
    localCandidateType: 'relay',
    remoteCandidateType: 'relay',
    relayProtocol: 'udp',
    packetsReceived: 10,
    bytesReceived: 1000,
    totalAudioEnergy: 0.001,
  };
  const depois = {
    ...antes,
    packetsReceived: 45,
    bytesReceived: 4200,
    totalAudioEnergy: 0.015,
  };

  const resumo = extrairResumoEstatisticas(antes, depois);
  assert.equal(resumo.relaySelecionado, true);
  assert.equal(resumo.pacotesRecebidosDelta, 35);
  assert.equal(resumo.bytesRecebidosDelta, 3200);
  assert.ok(resumo.energiaAudioDelta > 0);

  assert.throws(
    () => extrairResumoEstatisticas(antes, { ...depois, localCandidateType: 'host', remoteCandidateType: 'srflx' }),
    (e) => e instanceof Falha && /sem relay/.test(e.message),
  );
  assert.throws(
    () => extrairResumoEstatisticas(antes, { ...depois, packetsReceived: 10 }),
    (e) => e instanceof Falha && /crescente/.test(e.message),
  );
  assert.throws(
    () => extrairResumoEstatisticas(antes, { ...depois, totalAudioEnergy: 0.001 }),
    (e) => e instanceof Falha && /energia/.test(e.message),
  );
});

test('sanitizarRelatorioRemoveQualquerSdpCredencialAudioOuCookie', () => {
  const limpo = sanitizarRelatorio({
    ok: true,
    serial: 'emulator-5580',
    base: 'http://localhost:8080',
    papel: 'destinatario',
    cookie: 'duora_sessao=VAZAMENTO',
    sdp: 'v=0...',
    android: {
      relaySelecionado: true,
      localCandidateType: 'relay',
      remoteCandidateType: 'relay',
      relayProtocol: 'udp',
      pacotesRecebidosDelta: 30,
      bytesRecebidosDelta: 2400,
      energiaAudioDelta: 0.01,
      captura: 'target/android/voz-android.png',
      sdp: 'v=0',
      credential: 'segredo',
      username: '123:abc',
      candidate: 'candidate:1 1 UDP 1 127.0.0.1 49160 typ relay',
      audio: 'RIFF...',
    },
    desktop: {
      relaySelecionado: true,
      localCandidateType: 'relay',
      remoteCandidateType: 'relay',
      pacotesRecebidosDelta: 28,
      bytesRecebidosDelta: 2200,
      energiaAudioDelta: 0.0,
      captura: 'target/android/voz-desktop.png',
      cookie: 'segredo',
    },
    capturas: {
      android: 'target/android/voz-android.png',
      desktop: 'target/android/voz-desktop.png',
      har: 'nao-deve-ir',
    },
  });

  const texto = JSON.stringify(limpo);
  assert.doesNotMatch(texto, /VAZAMENTO|segredo|v=0|RIFF|candidate:|123:abc|nao-deve-ir/);
  assert.equal(limpo.android.relaySelecionado, true);
  assert.equal(limpo.desktop.pacotesRecebidosDelta, 28);
  assert.equal(limpo.capturas.android, 'target/android/voz-android.png');
});

test('scriptSondaWebRtcNaoSerializaSdpOuCandidato', () => {
  const src = scriptSondaWebRtc();
  assert.match(src, /selectedCandidatePairId/);
  assert.match(src, /totalAudioEnergy/);
  assert.match(src, /__duoraVozConectada/);
  assert.doesNotMatch(src, /localDescription|remoteDescription|credential/);
});

test('esperarArquivoAguardaResumoDesktopAntesDeTimeout', async () => {
  let chamadas = 0;
  const apareceu = await esperarArquivo('/tmp/resumo.json', {
    timeoutMs: 200,
    intervaloMs: 5,
    existe: () => ++chamadas >= 3,
  });
  assert.equal(apareceu, true);
  assert.equal(chamadas, 3);

  const expirou = await esperarArquivo('/tmp/ausente.json', {
    timeoutMs: 20,
    intervaloMs: 5,
    existe: () => false,
  });
  assert.equal(expirou, false);
});
