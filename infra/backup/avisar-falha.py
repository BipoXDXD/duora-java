#!/usr/bin/env python3
"""Publica no Slack que uma unidade do systemd falhou. Nunca inclui trecho de log nem dado pessoal."""

import json
import os
import socket
import sys
import urllib.request


def main() -> int:
    if len(sys.argv) != 2:
        print(f"Uso: {sys.argv[0]} <unidade>", file=sys.stderr)
        return 2
    unidade = sys.argv[1]
    if unidade == "TESTE":
        texto = f"Duora: aviso de teste em {socket.gethostname()}. Nada falhou."
    else:
        texto = f"Duora: {unidade} falhou em {socket.gethostname()}. Ver o log: `journalctl -u {unidade} -n 50`"
    pedido = urllib.request.Request(
        os.environ.get("SLACK_API", "https://slack.com/api/chat.postMessage"),
        data=json.dumps({"channel": os.environ["SLACK_CHANNEL"], "text": texto}).encode(),
        headers={
            "Authorization": f"Bearer {os.environ['SLACK_BOT_TOKEN']}",
            "Content-Type": "application/json; charset=utf-8",
        },
    )
    try:
        with urllib.request.urlopen(pedido, timeout=15) as resposta:
            retorno = json.load(resposta)
    except (OSError, ValueError) as erro:
        print(f"Slack inacessível: {type(erro).__name__}", file=sys.stderr)
        return 1
    if not retorno.get("ok"):
        print(f"Slack recusou o aviso: {retorno.get('error', 'sem motivo')}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
