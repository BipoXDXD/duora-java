import { afterEach, describe, expect, it, vi } from "vitest";
import {
  CHAVE,
  esquecerConvitePendente,
  guardarConvitePendente,
  haConvitePendente,
  lerConviteDoLink,
  lerConvitePendente,
  tomarConvitePendente,
  VALIDADE_MS,
} from "./convitePendente";

function enderecoCom(pathname: string, hash: string) {
  const local = { hash, pathname, search: "" } as Location;
  const replaceState = vi.fn<History["replaceState"]>();
  const historia = { replaceState } as unknown as History;
  return { local, historia, replaceState };
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe("lerConviteDoLink", () => {
  it("lerSoEmConvite", () => {
    const { local, historia, replaceState } = enderecoCom("/encontrar", "#convite=abc");

    expect(lerConviteDoLink(local, historia)).toBeNull();
    expect(replaceState).not.toHaveBeenCalled();
  });

  it("lerLimpaOFragmento", () => {
    const { local, historia, replaceState } = enderecoCom("/convite", "#convite=abc");

    expect(lerConviteDoLink(local, historia)).toBe("abc");
    expect(replaceState).toHaveBeenCalledExactlyOnceWith(null, "", "/convite");
  });

  it("conviteVazioDevolveNullMasLimpaOFragmento", () => {
    const { local, historia, replaceState } = enderecoCom("/convite", "#convite=");

    expect(lerConviteDoLink(local, historia)).toBeNull();
    expect(replaceState).toHaveBeenCalledOnce();
  });
});

describe("convite pendente", () => {
  it("tomarApagaDepoisDeLer", () => {
    guardarConvitePendente("abc", 1_000);

    expect(tomarConvitePendente(1_001)).toBe("abc");
    expect(tomarConvitePendente(1_002)).toBeNull();
    expect(localStorage.getItem(CHAVE)).toBeNull();
  });

  it("convitePendenteExpiraEm1h", () => {
    expect(VALIDADE_MS).toBe(3_600_000);
    guardarConvitePendente("abc", 1_000);
    expect(tomarConvitePendente(1_000 + 3_599_999)).toBe("abc");

    guardarConvitePendente("abc", 1_000);
    expect(tomarConvitePendente(1_000 + 3_600_000)).toBeNull();
    expect(localStorage.getItem(CHAVE)).toBeNull();
  });

  it("haConvitePendenteNaoGastaOConvite", () => {
    guardarConvitePendente("abc", 1_000);

    expect(haConvitePendente(1_001)).toBe(true);
    expect(tomarConvitePendente(1_002)).toBe("abc");
    expect(haConvitePendente(1_003)).toBe(false);
  });

  it("lerNaoGastaOConvite", () => {
    guardarConvitePendente("abc", 1_000);

    expect(lerConvitePendente(1_001)).toBe("abc");
    expect(lerConvitePendente(1_002)).toBe("abc");
    expect(lerConvitePendente(1_000 + 3_600_000)).toBeNull();
  });

  it("esquecerApagaOConvite", () => {
    guardarConvitePendente("abc", 1_000);

    esquecerConvitePendente();

    expect(localStorage.getItem(CHAVE)).toBeNull();
  });

  it("valorMalformadoViraNull", () => {
    localStorage.setItem(CHAVE, "{não é json");

    expect(tomarConvitePendente(1_000)).toBeNull();
    expect(haConvitePendente(1_000)).toBe(false);
  });

  it("storageQueLancaViraNull", () => {
    const negado = () => {
      throw new DOMException("bloqueado", "SecurityError");
    };
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(negado);
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(negado);
    vi.spyOn(Storage.prototype, "removeItem").mockImplementation(negado);

    expect(() => {
      guardarConvitePendente("abc", 1_000);
    }).not.toThrow();
    expect(tomarConvitePendente(1_001)).toBeNull();
    expect(haConvitePendente(1_001)).toBe(false);
    expect(() => {
      esquecerConvitePendente();
    }).not.toThrow();
  });
});
