import js from "@eslint/js";
import { defineConfig, globalIgnores } from "eslint/config";
import reactHooks from "eslint-plugin-react-hooks";
import globals from "globals";
import tseslint from "typescript-eslint";

// Os clientes da API que validam respostas com valibot (Etapas 3, 4 e 5); nenhum importa a casca.
const CLIENTES_COM_VALIBOT = "src/api/{lerResposta,perfil,fila,encontros,push,chat,moderacao,decisao,conexoes}.ts";
const MENSAGEM_DO_VALIBOT = `Só src/cenario/ler.ts (cenário) e ${CLIENTES_COM_VALIBOT} (respostas da API) importam o valibot.`;
const VALIBOT = { name: "valibot", message: MENSAGEM_DO_VALIBOT };
const VALIBOT_SUBMODULOS = { group: ["valibot/*"], message: MENSAGEM_DO_VALIBOT };
const MENSAGEM_DA_CASCA =
  "React Router e TanStack Query só em src/rotas e src/telas (casca de conta, carregada sob demanda).";
const CASCA = ["react-router", "react-router-dom"].map((name) => ({
  name,
  message: MENSAGEM_DA_CASCA,
}));
const CASCA_SUBMODULOS = { group: ["react-router/*", "@tanstack/*"], message: MENSAGEM_DA_CASCA };
// Telas/hooks N6 entram por lazy routes: Query/Router continuam fora do JS inicial do terraço.
const CASCA_DE_CONEXOES = [
  "src/conexao/{ConexoesTela,ConversaTela,PerfilDaConexaoTela,useConversa}.{ts,tsx}",
  "src/conexao/{ConexoesTela,ConversaTela,PerfilDaConexaoTela,useConversa}.test.tsx",
  "src/conexao/PreferenciasDaConversa.test.tsx",
  "src/conexao/ProximoPassoCartao.tsx",
  "src/conexao/LinkParaConexoes.tsx",
  "src/conexao/ConvitesDaConversa.test.tsx",
  "src/teste/conexao.tsx",
];
const DETECTOR_AMPLIFY = "src/telas/verificacao/DetectorAmplify.tsx";
const MENSAGEM_DO_AMPLIFY = "Amplify só em src/telas/verificacao/DetectorAmplify.tsx (carregado sob demanda)";
// Import de tipo some no build e não puxa o Amplify para o chunk (os textos do detector usam o tipo).
const AMPLIFY = {
  group: ["aws-amplify", "aws-amplify/*", "@aws-amplify/*"],
  message: MENSAGEM_DO_AMPLIFY,
  allowTypeImports: true,
};
const THREE = {
  group: ["three", "three/*"],
  message: "Three.js só em src/motor3d/ (chunk lazy motor-3d fora do JS inicial).",
  allowTypeImports: true,
};

// Texto que a pessoa lê vem de um catálogo `emIdioma({ pt, en })` (src/idioma/idioma.ts). Erro de programação
// (throw new Error, ou o super de uma classe de erro) e diagnóstico no console não são lidos por ela. O painel de
// administração fica em português.
const FORA_DO_CATALOGO = [
  "CallExpression[callee.name='emIdioma'] *",
  "NewExpression *",
  "CallExpression[callee.type='Super'] *",
  "CallExpression[callee.object.name='console'] *",
]
  .map((dentroDe) => `:not(${dentroDe})`)
  .join("");
const MENSAGEM_DO_IDIOMA = "Texto só em um catálogo emIdioma({ pt, en }), em português e inglês.";
const TEXTO_SOLTO = [
  "JSXText[value=/\\p{L}{2,}/u]",
  `Literal[value=/[À-ÿ]/]${FORA_DO_CATALOGO}`,
  `TemplateElement[value.raw=/[À-ÿ]/]${FORA_DO_CATALOGO}`,
  "JSXAttribute[name.name=/^(aria-label|aria-description|alt|title|placeholder|label)$/] > Literal[value=/\\p{L}{2,}/u]",
].map((selector) => ({ selector, message: MENSAGEM_DO_IDIOMA }));
/**
 * O inglês do JS inicial é aplicado depois que os módulos carregam (src/idioma/inicial.ts): texto lido fora de
 * uma função ficaria em português.
 */
const TEXTO_CEDO_DEMAIS = {
  selector:
    ":matches(Program > VariableDeclaration, Program > ExportNamedDeclaration > VariableDeclaration) MemberExpression[object.name=/^(ACOES|APELIDO|CENA|COMUNS|CONVITE|DESPEDIDA|ENCERRADO|ENCONTRO|ENTRADA|ERRO_DE_CENARIO|ERROS|FALTA|INSTRUCAO|INVENTARIO|LINK_DA_CONTA|NOVIDADE|PAINEL|PAR|RESULTADO|RODAPE|SESSAO|TEXTOS|TOPO)$/]:not(:function *)",
  message: "Leia o texto dentro de uma função: no topo do módulo ele ainda está em português.",
};
/** Pastas ainda só em português. Cada frente apaga a sua linha ao traduzir. */
const PENDENTES = ["src/sw/**"];

export default defineConfig([
  // O frontend-maven-plugin instala o Node em node/; nada ali é código do projeto.
  globalIgnores(["node/", "node_modules/", "pnpm-lock.yaml"]),
  {
    files: ["**/*.{ts,tsx}"],
    extends: [js.configs.recommended, tseslint.configs.strictTypeChecked, reactHooks.configs.flat.recommended],
    languageOptions: {
      globals: globals.browser,
      parserOptions: {
        projectService: true,
        tsconfigRootDir: import.meta.dirname,
      },
    },
    rules: {
      "@typescript-eslint/switch-exhaustiveness-check": "error",
      // Parâmetro com _ é parte da assinatura de um contrato e não tem uso (ex.: o fetch falso que
      // ignora a URL, o caso nomeado de um it.each).
      "@typescript-eslint/no-unused-vars": ["error", { argsIgnorePattern: "^_" }],
      // Avisos e confirmações são do próprio app, acessíveis; nunca a caixa do navegador.
      "no-alert": "error",
    },
  },
  {
    // O formato dos JSON do cenário é conhecido só por ler.ts; o resto do front usa o CenarioFront (R12).
    // React Router e TanStack Query ficam na casca de conta, fora do JS inicial do terraço.
    files: ["**/*.{ts,tsx}"],
    // Os clientes de perfil (Etapa 3) e de fila, encontros e push (Etapa 4) leem as respostas com
    // valibot; não importam a casca.
    ignores: ["src/cenario/ler.ts", CLIENTES_COM_VALIBOT, "src/rotas/**", "src/telas/**", ...CASCA_DE_CONEXOES],
    rules: {
      "no-restricted-imports": [
        "error",
        { paths: [VALIBOT, ...CASCA], patterns: [VALIBOT_SUBMODULOS, CASCA_SUBMODULOS] },
      ],
    },
  },
  {
    // Esses clientes podem o valibot, mas seguem fora da casca: só a regra do React Router e do TanStack.
    files: [CLIENTES_COM_VALIBOT],
    rules: {
      "no-restricted-imports": ["error", { paths: CASCA, patterns: [CASCA_SUBMODULOS] }],
    },
  },
  {
    // Na casca vale só a regra do valibot.
    files: ["src/rotas/**/*.{ts,tsx}", "src/telas/**/*.{ts,tsx}", ...CASCA_DE_CONEXOES],
    rules: {
      "no-restricted-imports": ["error", { paths: [VALIBOT], patterns: [VALIBOT_SUBMODULOS] }],
    },
  },
  {
    // O Amplify (vários MB) só no detector (import dinâmico) e Three.js só em src/motor3d/ (chunk lazy).
    files: ["**/*.{ts,tsx}"],
    ignores: [DETECTOR_AMPLIFY, "src/motor3d/**/*.{ts,tsx}"],
    rules: {
      "@typescript-eslint/no-restricted-imports": ["error", { patterns: [AMPLIFY, THREE] }],
    },
  },
  {
    files: [DETECTOR_AMPLIFY],
    rules: {
      "@typescript-eslint/no-restricted-imports": ["error", { patterns: [THREE] }],
    },
  },
  {
    files: ["src/motor3d/**/*.{ts,tsx}"],
    rules: {
      "@typescript-eslint/no-restricted-imports": ["error", { patterns: [AMPLIFY] }],
    },
  },
  {
    // Só os loaders das rotas redirecionam, e o React Router faz isso lançando a Response de redirect().
    files: ["src/rotas/**/*.{ts,tsx}"],
    rules: {
      "@typescript-eslint/only-throw-error": ["error", { allow: [{ from: "lib", name: "Response" }] }],
    },
  },
  {
    files: ["src/**/*.{ts,tsx}"],
    ignores: ["src/admin/**", "src/teste/**", "**/*.test.{ts,tsx}", ...PENDENTES],
    rules: { "no-restricted-syntax": ["error", ...TEXTO_SOLTO] },
  },
  {
    files: ["src/*.{ts,tsx}", "src/{cena,cenario,componentes,dominio,encontro,sessao}/**/*.{ts,tsx}"],
    ignores: ["**/*.test.{ts,tsx}"],
    rules: { "no-restricted-syntax": ["error", ...TEXTO_SOLTO, TEXTO_CEDO_DEMAIS] },
  },
  {
    // Os catálogos do JS inicial têm um arquivo por idioma; o tipo cobra o inglês em textos.en.ts.
    files: ["src/{cena,componentes,dominio,encontro,sessao}/textos.ts"],
    rules: { "no-restricted-syntax": "off" },
  },
  {
    files: ["**/*.js"],
    extends: [js.configs.recommended],
    languageOptions: { globals: globals.node },
  },
]);
