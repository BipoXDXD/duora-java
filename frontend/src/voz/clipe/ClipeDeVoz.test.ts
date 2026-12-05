import { describe, expect, it, vi } from "vitest";
import { criarClipeDeVoz } from "./ClipeDeVoz";
import { ReamostradorMono16k } from "./gravadorCircular.worklet";

describe("ClipeDeVoz e redução para 16k mono", () => {
  it("reduz48kEstereoPara16kMonoSemPerderDuracao", () => {
    const reamostrador = new ReamostradorMono16k(48_000);
    // 1 segundo a 48kHz estéreo (canal E = +0.5, canal D = +0.5 -> média +0.5).
    const esquerda = new Float32Array(48_000).fill(0.5);
    const direita = new Float32Array(48_000).fill(0.5);
    const saida = reamostrador.processar([esquerda, direita]);

    expect(saida).toHaveLength(16_000);
    expect(saida[0]).toBeGreaterThan(16_000);
  });

  it("reduz44100Para16kMantendoUmSegundoEm16000Amostras", () => {
    const reamostrador = new ReamostradorMono16k(44_100);
    // Processa em quanta de 128 frames como AudioWorklet real.
    let total = 0;
    for (let i = 0; i < 44_100; i += 128) {
      const tamanho = Math.min(128, 44_100 - i);
      const bloco = new Float32Array(tamanho).fill(0.25);
      total += reamostrador.processar([bloco]).length;
    }
    expect(total).toBeGreaterThanOrEqual(15_999);
    expect(total).toBeLessThanOrEqual(16_001);
  });

  it("naoOfereceAntesDeMilMsEOfereceEmMilMsEDescartaAoEncerrar", async () => {
    const portState: { onmessage: ((ev: MessageEvent) => void) | null } = { onmessage: null };
    const mensagensEnviadas: unknown[] = [];
    const ctxFechar = vi.fn(() => Promise.resolve());
    const destino = {};
    const ganho = { gain: { value: 1 }, connect: vi.fn(), disconnect: vi.fn() };
    const fonte = { connect: vi.fn(), disconnect: vi.fn() };
    const worklet = {
      port: {
        postMessage: vi.fn((msg: unknown) => {
          mensagensEnviadas.push(msg);
          const pedido = msg as { tipo: string; pedidoId?: number };
          if (pedido.tipo === "snapshot" && pedido.pedidoId !== undefined) {
            portState.onmessage?.(
              new MessageEvent("message", {
                data: {
                  tipo: "snapshot",
                  pedidoId: pedido.pedidoId,
                  amostras: new Int16Array(16_000).fill(100),
                },
              }),
            );
          }
        }),
        set onmessage(fn: ((ev: MessageEvent) => void) | null) {
          portState.onmessage = fn;
        },
        get onmessage() {
          return portState.onmessage;
        },
      },
      connect: vi.fn(),
      disconnect: vi.fn(),
    };

    const clipe = criarClipeDeVoz({
      criarAudioContext: () =>
        ({
          state: "running",
          sampleRate: 16_000,
          destination: destino,
          audioWorklet: { addModule: vi.fn(() => Promise.resolve()) },
          createMediaStreamSource: vi.fn(() => fonte),
          createGain: vi.fn(() => ganho),
          close: ctxFechar,
          resume: vi.fn(() => Promise.resolve()),
        }) as unknown as AudioContext,
      criarWorkletNode: () => worklet as unknown as AudioWorkletNode,
    });

    await clipe.ligar({ getAudioTracks: () => [{ id: "r1" }] } as unknown as MediaStream);
    expect(ganho.gain.value).toBe(0);
    expect(clipe.temAudio()).toBe(false);

    // 999ms (< 16_000 amostras): temAudio continua false.
    portState.onmessage?.(new MessageEvent("message", { data: { tipo: "disponibilidade", temAudio: false } }));
    expect(clipe.temAudio()).toBe(false);

    // 1000ms (>= 16_000 amostras): passa a oferecer.
    portState.onmessage?.(new MessageEvent("message", { data: { tipo: "disponibilidade", temAudio: true } }));
    expect(clipe.temAudio()).toBe(true);

    const wav = await clipe.exportarWav();
    expect(wav.size).toBe(32_044);
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    clipe.descartar();
    expect(clipe.temAudio()).toBe(false);
    expect(mensagensEnviadas).toContainEqual({ tipo: "descartar" });
    expect(ctxFechar).toHaveBeenCalledOnce();
  });

  it("suspensaoNotificaEResumirReativaContexto", async () => {
    const aoSuspender = vi.fn<(suspenso: boolean) => void>();
    const ctx = {
      state: "suspended" as AudioContextState,
      sampleRate: 16_000,
      destination: {},
      audioWorklet: { addModule: vi.fn(() => Promise.resolve()) },
      createMediaStreamSource: vi.fn(() => ({ connect: vi.fn(), disconnect: vi.fn() })),
      createGain: vi.fn(() => ({ gain: { value: 1 }, connect: vi.fn(), disconnect: vi.fn() })),
      close: vi.fn(() => Promise.resolve()),
      resume: vi.fn(() => {
        ctx.state = "running";
        return Promise.resolve();
      }),
    };
    const clipe = criarClipeDeVoz({
      aoSuspender,
      criarAudioContext: () => ctx as unknown as AudioContext,
      criarWorkletNode: () =>
        ({
          port: { postMessage: vi.fn(), onmessage: null },
          connect: vi.fn(),
          disconnect: vi.fn(),
        }) as unknown as AudioWorkletNode,
    });

    await clipe.ligar({ getAudioTracks: () => [{ id: "r1" }] } as unknown as MediaStream);
    expect(aoSuspender).toHaveBeenLastCalledWith(true);

    await clipe.resumir();
    expect(ctx.resume).toHaveBeenCalledOnce();
    expect(aoSuspender).toHaveBeenLastCalledWith(false);
    clipe.descartar();
  });
});
