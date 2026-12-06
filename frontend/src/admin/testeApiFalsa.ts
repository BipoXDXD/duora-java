import { vi } from "vitest";
import { stubarFetch } from "../teste/fetchFalso";

export interface RespostaMock {
  status?: number;
  corpo?: unknown;
}

export function stubarFetchAdmin(mapa: Record<string, RespostaMock | ((url: string, init?: RequestInit) => Response)>) {
  return stubarFetch((entrada, init) => {
    const url = typeof entrada === "string" ? entrada : "";
    const handler = mapa[url];
    if (handler === undefined) {
      return Promise.resolve(new Response(JSON.stringify({ codigo: "NAO_ENCONTRADO" }), { status: 404 }));
    }
    if (typeof handler === "function") {
      return Promise.resolve(handler(url, init));
    }
    const status = handler.status ?? 200;
    const contentType = status >= 400 ? "application/problem+json" : "application/json";
    return Promise.resolve(
      handler.corpo === undefined
        ? new Response(null, { status })
        : new Response(JSON.stringify(handler.corpo), {
            status,
            headers: { "Content-Type": contentType },
          }),
    );
  });
}

export function limparStubsAdmin(): void {
  vi.unstubAllGlobals();
}
