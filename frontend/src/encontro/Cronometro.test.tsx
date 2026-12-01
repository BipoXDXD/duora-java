import { act, render, screen } from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { VisaoEncontro } from "../dominio/visao";
import { Cronometro } from "./Cronometro";

const ENCONTRO: VisaoEncontro = {
  id: "enc-tempo",
  terminaEm: "2026-12-01T15:05:00Z",
  avisoFinal: true,
  pedidoDeEncerrar: null,
};

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-01T15:00:00Z"));
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.useRealTimers();
});

it.each([undefined, null])("metadados ausentes %s não criam DOM, anúncio ou intervalo", (encontro) => {
  const avisar = vi.fn();
  const { container } = render(<Cronometro encontro={encontro} aoAvisar={avisar} />);
  expect(container).toBeEmptyDOMElement();
  expect(avisar).not.toHaveBeenCalled();
  expect(vi.getTimerCount()).toBe(0);
});

it("avisoFinal do servidor controla a janela, sem inferi-la só pelo relógio", () => {
  const avisar = vi.fn();
  const { rerender } = render(<Cronometro encontro={{ ...ENCONTRO, avisoFinal: false }} aoAvisar={avisar} />);
  expect(screen.queryByRole("timer")).not.toBeInTheDocument();
  expect(avisar).not.toHaveBeenCalled();
  expect(vi.getTimerCount()).toBe(0);

  rerender(<Cronometro encontro={ENCONTRO} aoAvisar={avisar} />);

  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 5 min");
  expect(avisar).toHaveBeenCalledExactlyOnceWith("Faltam 5 minutos.");
});

it("mostra 5, 4 e 0 minutos sem reanunciar nos ticks ou decidir o encerramento", async () => {
  const avisar = vi.fn();
  render(<Cronometro encontro={ENCONTRO} aoAvisar={avisar} />);
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 5 min");
  expect(screen.getByRole("timer")).toHaveAttribute("aria-live", "off");

  await act(async () => vi.advanceTimersByTimeAsync(60_000));
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 4 min");
  await act(async () => vi.advanceTimersByTimeAsync(240_000));
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 0 min");
  await act(async () => vi.advanceTimersByTimeAsync(60_000));
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 0 min");
  expect(avisar).toHaveBeenCalledOnce();
});

it.each([
  ["2026-12-01T14:00:00Z", "Faltam 5 min"],
  ["2026-12-01T16:00:00Z", "Faltam 0 min"],
])("clock local divergente %s mantém a leitura entre zero e cinco", (agora, texto) => {
  vi.setSystemTime(new Date(agora));
  render(<Cronometro encontro={ENCONTRO} aoAvisar={vi.fn()} />);
  expect(screen.getByRole("timer")).toHaveTextContent(texto);
});

it.each([null, "3", "2026-12-01", "2026-02-30T15:00:00Z", "2026-12-01T25:00:00Z", "2026-12-01T15:60:00Z"])(
  "hora inválida %s não cria timer, anúncio ou recurso de tempo",
  (terminaEm) => {
    const avisar = vi.fn();
    render(<Cronometro encontro={{ ...ENCONTRO, terminaEm }} aoAvisar={avisar} />);
    expect(screen.queryByRole("timer")).not.toBeInTheDocument();
    expect(avisar).not.toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
  },
);

it("Instant com fração de nanossegundos é aceito sem prometer precisão abaixo de milissegundo", () => {
  render(<Cronometro encontro={{ ...ENCONTRO, terminaEm: "2026-12-01T15:04:59.123456789Z" }} aoAvisar={vi.fn()} />);
  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 5 min");
});

it("recalcula pelo deadline ao voltar à aba, sem descontar ticks perdidos", () => {
  const avisar = vi.fn();
  render(<Cronometro encontro={ENCONTRO} aoAvisar={avisar} />);

  act(() => {
    vi.setSystemTime(new Date("2026-12-01T15:03:20Z"));
    document.dispatchEvent(new Event("visibilitychange"));
  });

  expect(screen.getByRole("timer")).toHaveTextContent("Faltam 2 min");
  expect(avisar).toHaveBeenCalledOnce();
});

it("StrictMode e polling repetido mantêm só um intervalo e uma notificação; unmount invalida callback tardio", () => {
  const avisar = vi.fn();
  const intervalo = vi.spyOn(globalThis, "setInterval");
  const erro = vi.spyOn(console, "error");
  const { rerender, unmount } = render(
    <StrictMode>
      <Cronometro encontro={ENCONTRO} aoAvisar={avisar} />
    </StrictMode>,
  );
  const criados = intervalo.mock.calls.length;
  expect(vi.getTimerCount()).toBe(1);
  expect(avisar).toHaveBeenCalledOnce();

  rerender(
    <StrictMode>
      <Cronometro encontro={{ ...ENCONTRO }} aoAvisar={avisar} />
    </StrictMode>,
  );
  expect(intervalo).toHaveBeenCalledTimes(criados);
  expect(vi.getTimerCount()).toBe(1);
  const tardio = intervalo.mock.calls.at(-1)?.[0];
  unmount();
  expect(vi.getTimerCount()).toBe(0);
  act(() => {
    if (typeof tardio === "function") (tardio as () => void)();
    document.dispatchEvent(new Event("visibilitychange"));
  });
  expect(vi.getTimerCount()).toBe(0);
  expect(avisar).toHaveBeenCalledOnce();
  expect(erro).not.toHaveBeenCalled();
});

it("campo temporariamente ausente não reanuncia o mesmo encontro; novo encontro tem escopo novo", () => {
  const avisar = vi.fn();
  const { rerender } = render(<Cronometro encontro={ENCONTRO} aoAvisar={avisar} />);
  rerender(<Cronometro encontro={undefined} aoAvisar={avisar} />);
  expect(screen.queryByRole("timer")).not.toBeInTheDocument();
  expect(vi.getTimerCount()).toBe(0);
  rerender(<Cronometro encontro={{ ...ENCONTRO }} aoAvisar={avisar} />);
  expect(avisar).toHaveBeenCalledOnce();
  rerender(<Cronometro encontro={{ ...ENCONTRO, id: "outro-encontro" }} aoAvisar={avisar} />);
  expect(avisar).toHaveBeenCalledTimes(2);
  expect(vi.getTimerCount()).toBe(1);
});
