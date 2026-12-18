# LiveOn — APK Android com Janela Flutuante Real

Este projeto gera um **APK nativo do Android** com a permissão **"Exibir sobre outros apps" (`SYSTEM_ALERT_WINDOW`)** para o chat do LiveOn flutuar pequeno **por cima de jogos, PRISM Live Studio e qualquer outro aplicativo**.

## Como gerar o `.apk` grátis no GitHub (sem precisar de PC)
1. Crie um repositório novo no **GitHub** (ex: `liveon-apk`).
2. Envie **todos os arquivos e pastas** deste ZIP (incluindo a pasta oculta `.github/workflows/build-apk.yml`).
3. Abra a aba **Actions** no seu repositório.
4. Aguarde ~2 a 3 minutos o build **Build LiveOn APK** ficar verde.
5. Clique no build → role até **Artifacts** → baixe **LiveOn-APK** (contém `app-debug.apk`).
6. Instale no celular (permitindo fontes desconhecidas).

## Como usar
1. Primeiro, suba o servidor `liveon-completo.zip` no **Render.com** para ter seu link `https://seu-app.onrender.com`.
2. Abra o **LiveOn** no celular e cole esse link quando pedir.
3. Conecte no seu arroba ao vivo.
4. Toque em **Flutuante** → na primeira vez o Android abre a tela para você ativar **"Exibir sobre outros apps"**.
5. Volte e toque em **Flutuante** de novo: o app minimiza e a janelinha flutuante aparece **por cima dos jogos e outros apps**, com:
   - **Casinha vermelha** (volta para o app normal)
   - **Controle de transparência** ao lado (35% a 100%)
   - **Alça ⤡ no canto inferior direito** para aumentar/diminuir o tamanho
   - Barra superior arrastável para posicionar onde quiser na tela
