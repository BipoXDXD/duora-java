import { describe, expect, it } from "vitest";
import { analisarCredenciaisTurn } from "./api";

const CORPO = {
  iceServers: [{ urls: ["turn:relay.exemplo:3478"], username: "u", credential: "c" }],
  ttlSegundos: 14400,
  somenteRelay: true,
};

describe("analisarCredenciaisTurn", () => {
  it.each([true, false])("guardaSomenteRelayComoVeioDoServidor: %s", (somenteRelay) => {
    expect(analisarCredenciaisTurn({ ...CORPO, somenteRelay })).toEqual({ ...CORPO, somenteRelay });
  });

  it.each([
    ["ausente", { iceServers: CORPO.iceServers, ttlSegundos: CORPO.ttlSegundos }],
    ["nulo", { ...CORPO, somenteRelay: null }],
    ["texto", { ...CORPO, somenteRelay: "true" }],
  ])("credencialSemSomenteRelayEhInvalida: %s", (_caso, corpo) => {
    expect(analisarCredenciaisTurn(corpo)).toBeNull();
  });
});
