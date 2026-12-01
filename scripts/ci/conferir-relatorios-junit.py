"""Confere os relatórios produzidos pelos comandos completos dos gates."""

import argparse
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def conferir(pasta):
    arquivos = sorted(pasta.glob("TEST-*.xml"))
    if not arquivos:
        raise ValueError(f"nenhum XML JUnit TEST-*.xml em {pasta}")
    total = 0
    for arquivo in arquivos:
        suite = ET.parse(arquivo).getroot()
        if suite.tag != "testsuite":
            raise ValueError(f"raiz testsuite ausente em {arquivo}")
        contadores = {}
        for atributo in ["tests", "skipped", "failures", "errors"]:
            valor = suite.get(atributo, "")
            if not re.fullmatch(r"[0-9]+", valor):
                raise ValueError(f"contador {atributo} ausente ou inválido em {arquivo}")
            contadores[atributo] = int(valor)
        for atributo in ["skipped", "failures", "errors"]:
            if contadores[atributo] != 0:
                raise ValueError(f"{atributo}={contadores[atributo]} em {arquivo}")
        casos = suite.findall("testcase")
        if len(casos) != contadores["tests"]:
            raise ValueError(f"contagem tests diverge dos elementos testcase em {arquivo}")
        for caso in casos:
            for elemento in ["skipped", "failure", "error"]:
                if caso.find(elemento) is not None:
                    raise ValueError(f"caso com {elemento} em {arquivo}")
        total += contadores["tests"]
    if total == 0:
        raise ValueError(f"zero testes nos relatórios de {pasta}")
    print(f"{pasta}: {len(arquivos)} XMLs, {total} testes; skipped=0, failures=0, errors=0")
    return len(arquivos), total


def main():
    argumentos = argparse.ArgumentParser(description=__doc__)
    argumentos.add_argument("pastas", type=Path, nargs="+")
    entrada = argumentos.parse_args()
    arquivos = testes = 0
    try:
        for pasta in entrada.pastas:
            quantidade, total = conferir(pasta)
            arquivos += quantidade
            testes += total
    except (OSError, ValueError, ET.ParseError) as falha:
        print(f"Evidência JUnit reprovada: {falha}", file=sys.stderr)
        return 1
    print(f"Evidência completa: {arquivos} XMLs, {testes} testes; zero skips/falhas/erros")
    return 0


if __name__ == "__main__":
    sys.exit(main())
