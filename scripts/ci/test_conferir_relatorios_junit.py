"""Contrato da CLI de evidência JUnit; não inicia Maven, Spring ou navegador."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


SCRIPT = Path(__file__).with_name("conferir-relatorios-junit.py")
VERDE = """<testsuite tests="2" skipped="0" failures="0" errors="0">
<testcase name="primeiro"/><testcase name="segundo"/>
</testsuite>"""


class ConferenciaDosRelatoriosTest(unittest.TestCase):
    def setUp(self):
        self.temporaria = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporaria.cleanup)
        self.pasta = Path(self.temporaria.name)

    def executar(self, *pastas):
        return subprocess.run(
            [sys.executable, str(SCRIPT), *map(str, pastas)],
            capture_output=True,
            text=True,
            check=False,
        )

    def gravar(self, xml, nome="surefire"):
        pasta = self.pasta / nome
        pasta.mkdir(exist_ok=True)
        (pasta / "TEST-exemplo.xml").write_text(xml, encoding="utf-8")
        return pasta

    def test_aceita_todos_os_relatorios_e_soma_casos(self):
        unidade = self.gravar(VERDE)
        api = self.gravar(VERDE, "api")

        resultado = self.executar(unidade, api)

        self.assertEqual(0, resultado.returncode, resultado.stderr)
        self.assertIn("4 testes", resultado.stdout)
        self.assertIn("2 XMLs", resultado.stdout)

    def test_rejeita_pasta_ausente(self):
        self.assertNotEqual(0, self.executar(self.pasta / "ausente").returncode)

    def test_rejeita_pasta_sem_xmls(self):
        self.assertNotEqual(0, self.executar(self.pasta).returncode)

    def test_rejeita_xml_malformado(self):
        self.assertNotEqual(0, self.executar(self.gravar("<testsuite")).returncode)

    def test_rejeita_contadores_ausentes_ou_invalidos(self):
        for xml in [
            VERDE.replace(' skipped="0"', ""),
            VERDE.replace('tests="2"', 'tests="-1"'),
            VERDE.replace('tests="2"', 'tests="desconhecido"'),
        ]:
            with self.subTest(xml=xml):
                self.assertNotEqual(0, self.executar(self.gravar(xml)).returncode)

    def test_rejeita_skip_falha_ou_erro_no_resumo(self):
        for atributo in ["skipped", "failures", "errors"]:
            with self.subTest(atributo=atributo):
                xml = VERDE.replace(f'{atributo}="0"', f'{atributo}="1"')
                resultado = self.executar(self.gravar(xml))
                self.assertNotEqual(0, resultado.returncode)
                self.assertIn(atributo, resultado.stderr)

    def test_rejeita_caso_omitido_mesmo_com_resumo_zerado(self):
        for elemento in ["skipped", "failure", "error"]:
            with self.subTest(elemento=elemento):
                xml = VERDE.replace(
                    '<testcase name="segundo"/>',
                    f'<testcase name="segundo"><{elemento}/></testcase>',
                )
                self.assertNotEqual(0, self.executar(self.gravar(xml)).returncode)

    def test_rejeita_contagem_que_nao_corresponde_aos_casos(self):
        xml = VERDE.replace('tests="2"', 'tests="3"')
        self.assertNotEqual(0, self.executar(self.gravar(xml)).returncode)

    def test_rejeita_pasta_com_zero_testes(self):
        xml = '<testsuite tests="0" skipped="0" failures="0" errors="0"/>'
        self.assertNotEqual(0, self.executar(self.gravar(xml)).returncode)

    def test_nao_ignora_segunda_pasta_invalida(self):
        unidade = self.gravar(VERDE)
        self.assertNotEqual(0, self.executar(unidade, self.pasta / "ausente").returncode)


if __name__ == "__main__":
    unittest.main()
