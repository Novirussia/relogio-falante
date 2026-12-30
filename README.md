# Relógio Falante

App Android (8.0 ou mais novo) que bipa e fala a hora no intervalo escolhido, sem abrir tela e sem pausar outros sons.

## Gerar o APK
Envie o projeto para um repositório no GitHub. A cada envio, a aba **Actions** roda os testes e gera o arquivo `relogio-falante-apk`.

## No celular
1. Instale o APK e abra o app.
2. Toque em **Ligar** e depois em **Testar agora**.
3. Em **Mais opções**, toque em **Liberar bateria**. Em Xiaomi, ligue também **Início automático**.

## Observações
- O app não usa internet, microfone nem localização. Os dados de passos ficam só no celular.
- Passos: sensor de passos do aparelho, com filtro de veículo pelos serviços do Google. Calorias: equação "Full-ht" de Moore et al., 2021 (PMC7896743).
- `app/teste.keystore` é uma chave só de teste, para atualizar sem desinstalar. Se for publicar o app, crie outra e guarde em segredo.
- As regras de horário estão em `Rules.kt` e os testes em `RulesTest.kt`.
