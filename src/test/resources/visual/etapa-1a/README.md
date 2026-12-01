# Referência histórica do terraço

Os 22 PNGs de `antes/` são uma cópia byte a byte da referência histórica preservada do terraço,
conferida com o manifesto original `antes.sha256` em 30/11/2026. O pacote de origem estava
preservado desde 27/11/2026. As capturas foram produzidas no macOS; são 11 estados em 1440×900
e 390×844, com DPR 1, movimento reduzido e o link de convite mascarado.

SHA-256 do manifesto original:

```text
1d9f6bb59ce8019186131ba579adc4b84effb02f27aa22849dccc1354b1a5d51
```

O gate autentica o manifesto e cada PNG antes de comparar. A referência não é gerada nem
atualizada pelo build. As capturas novas ficam em `target/visual-capturas`, separadas desta
pasta. Uma divergência requer inspeção do diff e correção ou decisão humana; capturar o HEAD
por cima desta referência não é um procedimento de aprovação.

O limiar do comparador permanece: mesmas dimensões, mudança por canal maior que 32 conta
como pixel diferente, no máximo 0,1% de pixels diferentes por captura.
