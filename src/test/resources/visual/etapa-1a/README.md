# Referência histórica do terraço

Os 22 PNGs de `antes/` preservam a referência histórica do terraço autenticada pelo manifesto
`antes.sha256`. Os 18 PNGs das telas internas/do terraço permanecem inalterados desde a base
original de 27/11/2026; os 4 PNGs de entrada (`entrada-*.png` e `entrada-convite-*.png`) foram
atualizados em 06/12/2026 após inspeção do diff do CI para refletir a inclusão deliberada do link
`Segurança` (`/seguranca`) em `Rodape.tsx` (Etapa 9 Tarefa 4). São 11 estados em 1440×900 e
390×844, com DPR 1, movimento reduzido e o link de convite mascarado.

SHA-256 do manifesto autenticado:

```text
9af48124fa811cf4f65de5a036b91f1a5b3bc9972350a701a3ea3bf953bb2f47
```

O gate autentica o manifesto e cada PNG antes de comparar. A referência não é gerada nem
atualizada pelo build. As capturas novas ficam em `target/visual-capturas`, separadas desta
pasta. Uma divergência requer inspeção do diff e correção ou decisão humana; capturar o HEAD
por cima desta referência não é um procedimento de aprovação.

O limiar do comparador permanece: mesmas dimensões, mudança por canal maior que 32 conta
como pixel diferente, no máximo 0,1% de pixels diferentes por captura.
