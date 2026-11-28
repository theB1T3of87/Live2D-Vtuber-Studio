# Live2D VTuber Studio

<p align="center">
  <strong>Um estúdio Android de rastreamento facial e companion para modelos Live2D.</strong><br>
  Traga um avatar Cubism para sua tela como personagem flutuante ou teste-o no Estúdio integrado.
</p>

<p align="center">
  <em>Criado e mantido por <strong>theB1T3of87</strong></em><br>
  <em>Aplicativo de código aberto · Android · Live2D Cubism · Rastreamento facial no próprio dispositivo</em>
</p>

> **Versão de desenvolvimento:** este repositório é o ambiente atual de desenvolvimento. Recursos e compatibilidade podem mudar durante os testes. O lançamento público final e a página oficial de download serão anunciados separadamente.

---

## Visão geral

O **Live2D VTuber Studio** é um aplicativo Android para carregar modelos Live2D Cubism, exibi-los em uma sobreposição flutuante e controlar suas expressões e movimentos de cabeça por meio de rastreamento facial executado no próprio dispositivo.

O projeto combina um sistema nativo de companion/sobreposição para Android com o renderizador Live2D Cubism e o fluxo de rastreamento facial do [VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN).

O aplicativo oferece duas experiências principais:

- **Companion flutuante:** mantenha um personagem Live2D visível sobre outros aplicativos, interaja com ele e permita que se movimente pela tela.
- **Estúdio:** visualize um modelo, inicie ou interrompa o rastreamento facial, confira o estado do rastreamento e o FPS, calibre novamente e teste manualmente os parâmetros compatíveis do modelo.

Este é um aplicativo Android. Não é um programa de VTubing para computador, um plugin do VTube Studio ou um serviço de transmissão ao vivo.

## Recursos

### Modelos Live2D

- Importação de uma pasta de modelo usando o seletor de arquivos do Android.
- Identificação de arquivos de configuração Cubism (`.model3.json`) na estrutura de pastas importada.
- Armazenamento dos arquivos importados no espaço privado do aplicativo.
- Seleção entre modelos incluídos no aplicativo e modelos importados.
- Renderização de modelos pelo renderizador Live2D Cubism integrado.
- Pré-visualização do modelo selecionado no Estúdio e na sobreposição flutuante.

**Compatibilidade dos modelos:** use um pacote completo de modelo Live2D Cubism, incluindo o arquivo `.model3.json`, MOC3, texturas, física, movimentos, expressões e os demais arquivos referenciados. Nem todo modelo utiliza todos os recursos opcionais. As condições de uso definidas pelos criadores dos modelos continuam válidas.

### Companion flutuante

- Exibição do personagem sobre outros aplicativos usando a permissão de sobreposição do Android.
- Movimentação do personagem pela tela por meio de arraste.
- Salvamento e restauração da última posição na tela.
- Ajuste do tamanho do personagem.
- Ativação ou desativação do modo companion.
- Ativação ou desativação da movimentação automática.
- Ativação ou desativação das reações a interações.
- Menu radial de ações aberto com toque prolongado.
- Entrada e saída do modo de carinho.
- Alimentação do personagem por meio da interação de lanche na tela.
- Acionamento de movimentos e expressões compatíveis do modelo.
- Reprodução de animações de repouso configuradas.

### Mapeamento de animações e interações

O aplicativo lê os movimentos e as expressões disponíveis no modelo selecionado e permite:

- Pré-visualizar um movimento ou uma expressão.
- Atribuí-lo a uma ou mais ações do companion.
- Configurar um peso relativo de seleção.
- Associar animações às ações **Repouso**, **Carinho**, **Alimentar** e **Falar**.

As animações disponíveis dependem do modelo importado.

### Rastreamento facial

O fluxo de rastreamento facial utilizado atualmente é fornecido pelo **VirtualFaceCapture-MNN** e é executado localmente no dispositivo Android.

Os sinais de rastreamento compatíveis incluem:

- Rotação da cabeça: inclinação, giro horizontal e rotação lateral.
- Piscar e abertura dos olhos esquerdo e direito.
- Direção do olhar: horizontal e vertical.
- Abertura da boca.
- Sinais de expressão de sorriso e franzimento da testa.
- Contração dos olhos relacionada ao sorriso.

O aplicativo mapeia esses sinais para os parâmetros Live2D Cubism compatíveis. Para que cada movimento seja visível, o modelo precisa conter IDs de parâmetros correspondentes.

O adaptador do avatar inclui normalização adaptativa dos ângulos da cabeça e suavização baseada em tempo para movimentos da cabeça, dos olhos, direção do olhar e sinais da boca. A contração dos olhos relacionada ao sorriso é aplicada por meio dos controles de abertura dos olhos; ela não é um parâmetro de sorriso dos olhos separado e exposto individualmente.

### Estúdio

- Pré-visualização do modelo Live2D selecionado.
- Início e interrupção do rastreamento facial.
- Visualização do estado do rastreamento.
- Visualização do FPS informado pelo rastreador.
- Consulta do estado da calibração.
- Nova calibração da posição neutra da cabeça.
- Teste manual dos ângulos da cabeça X/Y/Z.
- Teste manual da abertura dos olhos esquerdo e direito.
- Teste manual do formato e da abertura da boca.
- Teste manual da direção horizontal e vertical do olhar.

O Estúdio também ajuda a verificar se um modelo oferece os parâmetros necessários para o adaptador de rastreamento.

## Fluxo do rastreamento facial

A integração atual utiliza o seguinte fluxo de alto nível:

```text
Câmera Android (Camera2)
      |
      v
VirtualFaceCapture-MNN
      |
      +--> Detecção facial com MNN
      +--> Pontos de referência faciais (478 pontos)
      +--> Estimativa da pose da cabeça e calibração
      +--> Sinais de blendshapes ARKit-52
      |
      v
Live2DAvatarAdapter
      |
      +--> Normalização adaptativa dos ângulos da cabeça
      +--> Suavização baseada em tempo
      +--> Mapeamento dos parâmetros Cubism
      |
      v
Renderizador Cubism do VirtualFaceCapture
      |
      +--> Sobreposição do Companion flutuante
      +--> Pré-visualização do Estúdio
```

A sobreposição e o Estúdio utilizam a mesma implementação integrada do renderizador. As operações nativas do Cubism são encaminhadas para a thread OpenGL do renderizador.

Para detalhes de implementação e o mapeamento atual de parâmetros, consulte a [documentação de rastreamento facial](docs/FACE_TRACKING.md).

## Integrações e tecnologias

| Componente | Função no projeto |
|---|---|
| [VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN) | Fluxo integrado de rastreamento facial para Android, processamento da câmera, pontos de referência faciais, pose da cabeça, calibração e saída de blendshapes ARKit-52. |
| [Alibaba MNN](https://github.com/alibaba/MNN) | Mecanismo de inferência de redes neurais utilizado pelo projeto upstream de rastreamento facial. |
| [Live2D Cubism SDK](https://www.live2d.com/en/sdk/) | Ambiente de execução de modelos Live2D, framework Cubism e integração de renderização. |
| [AndroidX](https://developer.android.com/jetpack/androidx) | Bibliotecas de compatibilidade e suporte ao aplicativo Android. |
| [Material Components for Android](https://github.com/material-components/material-components-android) | Componentes Material utilizados na interface nativa do Android. |
| APIs Android Camera2 e de sobreposição | Acesso à câmera e janela flutuante do personagem. |
| OpenGL ES 2.0 | Superfície nativa de renderização Live2D. |

### Referências relacionadas

O VirtualFaceCapture-MNN reconhece e utiliza como referência trabalhos de:

- [OpenSeeFace](https://github.com/emilianavt/OpenSeeFace) — referência para abordagens de pós-processamento de rastreamento facial.
- [Google MediaPipe](https://github.com/google/mediapipe) — referência upstream para a abordagem de pontos de referência faciais.

**Importante:** o fluxo ativo neste repositório é o VirtualFaceCapture-MNN. O aplicativo não utiliza a antiga implementação MediaPipe Tasks Vision como mecanismo ativo de rastreamento facial.

## Compatibilidade com dispositivos

| Requisito | Suporte |
|---|---|
| Plataforma | Somente Android |
| Versão mínima do Android | Android 8.0 (API 26) |
| Arquitetura da CPU | ARM64 (`arm64-v8a`) |
| Gráficos | Dispositivo compatível com OpenGL ES 2.0 |
| Câmera | Acesso à câmera necessário para o rastreamento facial |
| Personagem flutuante | É necessária a permissão do Android para exibir sobre outros aplicativos |
| Notificações | A permissão de notificações pode ser necessária no Android 13 ou mais recente |

A configuração atual do Gradle compila o aplicativo para **ARM64**. Dispositivos e emuladores x86 e x86_64 não estão incluídos nos filtros de ABI configurados.

### Ainda não compatível

- Computadores com Windows, macOS ou Linux.
- iOS ou iPadOS.
- Versões Android para x86 / x86_64.
- Transmissão direta para Twitch, YouTube ou outras plataformas.
- Saída de webcam virtual para programas de transmissão no computador.

É necessário um dispositivo Android compatível. O desempenho e a qualidade do rastreamento dependem da câmera, do processador, do hardware gráfico, da iluminação e do modelo Live2D selecionado.

## Permissões

O aplicativo pode solicitar:

- **Câmera:** necessária para executar o rastreamento facial.
- **Exibir sobre outros aplicativos:** necessária para mostrar o companion flutuante.
- **Notificações:** utilizada pela notificação persistente do serviço em primeiro plano nas versões compatíveis do Android.

O rastreamento facial é processado no próprio dispositivo. O aplicativo não implementa um serviço de rastreamento facial na nuvem nem envia uma transmissão ao vivo da câmera para um servidor do projeto. O rastreador upstream integrado pode salvar um quadro de depuração no cache privado do aplicativo, conforme documentado pelo projeto upstream; o Android pode limpar esse cache.

## Compilação a partir do código-fonte

### Requisitos

- JDK 17
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- Gradle Wrapper 8.14.3
- CMake 3.22.1 (e qualquer versão adicional exigida pelos módulos upstream fixados)
- Git com suporte a submódulos

### Clonar o repositório

Clone o repositório com os submódulos habilitados. O submódulo VirtualFaceCapture-MNN é necessário para a integração com rastreamento facial e Live2D.

```bash
git clone --recurse-submodules https://github.com/theB1T3of87/Live2D-Vtuber-Studio.git
cd Live2D-Vtuber-Studio
```

Se o repositório tiver sido clonado sem os submódulos, inicialize-os com:

```bash
git submodule update --init --recursive
```

### Gerar um APK de depuração

No macOS ou Linux:

```bash
./gradlew :app:assembleDebug
```

No Windows:

```bat
gradlew.bat :app:assembleDebug
```

O APK gerado normalmente estará em:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Abra o projeto no Android Studio para inspecionar, compilar ou instalar o aplicativo em um dispositivo Android compatível conectado.

## Créditos e agradecimentos

**theB1T3of87** é o criador e responsável pelo Live2D VTuber Studio. O código específico do aplicativo, a interface Android, os recursos do companion e o trabalho de integração fazem parte deste projeto.

Este projeto também utiliza o trabalho de outros desenvolvedores e organizações. Seus softwares, SDKs, modelos e licenças continuam pertencendo aos respectivos criadores.

| Projeto / criador | Contribuição |
|---|---|
| **theB1T3of87** | Projeto original do aplicativo, desenvolvimento Android, interface, sistema companion e trabalho de integração. |
| [Voine — VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN) | Fluxo upstream de captura facial para Android e referência do renderizador Live2D integrado. |
| [Alibaba — MNN](https://github.com/alibaba/MNN) | Mecanismo de inferência de redes neurais utilizado pelo VirtualFaceCapture-MNN. |
| [Live2D Inc.](https://www.live2d.com/) | SDK Live2D Cubism, Core, framework e recursos de exemplos oficiais. |
| [EmilianAvt — OpenSeeFace](https://github.com/emilianavt/OpenSeeFace) | Referência upstream reconhecida pelo VirtualFaceCapture-MNN. |
| [Google — MediaPipe](https://github.com/google/mediapipe) | Referência upstream reconhecida pelo VirtualFaceCapture-MNN; não é o fluxo ativo de execução neste projeto. |

Agradecemos aos mantenedores e colaboradores desses projetos por disponibilizarem seus trabalhos.

### Recursos de terceiros

O repositório inclui ou faz referência a recursos de modelos de exemplo Live2D, incluindo o modelo de exemplo Hiyori. Esses recursos não são artes originais deste aplicativo e continuam sujeitos aos termos aplicáveis aos materiais de exemplo da Live2D.

Ao importar um modelo de terceiros, você é responsável por cumprir a licença e as condições de uso definidas pelo criador.

## Licença

O código-fonte criado especificamente para o aplicativo é distribuído sob a [Licença MIT](LICENSE), exceto por componentes, SDKs, recursos de exemplo e arquivos de terceiros que tenham suas próprias licenças ou avisos de direitos autorais.

Em particular:

- O VirtualFaceCapture-MNN é distribuído sob a [Licença Apache 2.0](https://github.com/Voine/VirtualFaceCapture-MNN/blob/main/LICENSE) upstream.
- O Live2D Cubism SDK e o Core são regidos pelo [Contrato de Licença de Software Aberto da Live2D](https://www.live2d.com/eula/live2d-open-software-license-agreement_en.html) e pelos termos relacionados do SDK.
- O MNN e todas as demais dependências de terceiros continuam sujeitos aos respectivos termos de licença.
- Modelos de exemplo e conteúdo Live2D importado continuam sujeitos às próprias permissões de uso.

A licença MIT deste repositório **não** substitui nem prevalece sobre as licenças de terceiros. Consulte os arquivos de licença e avisos originais antes de redistribuir compilações ou recursos incluídos.

## Estado do projeto

Este repositório é um ambiente ativo de desenvolvimento. Os recursos, modelos compatíveis, dispositivos suportados e processo de lançamento podem mudar conforme os testes avançam.

O repositório final será preparado após a conclusão do desenvolvimento e da validação.

## Download

**APK de desenvolvimento mais recente:** [Abrir a compilação corrigida (APK)](https://github.com/theB1T3of87/Live2D-Vtuber-Studio/actions/runs/46197403083)

Esta compilação inclui correções no rastreamento e renderização, restauração do controle de FPS mínimo e sincronização do estado do gravador. Quando o GitHub Actions concluir com sucesso, baixe o artefato **`Live2D-Vtuber-Studio-debug`** na seção **Artifacts** da página; o arquivo ZIP contém `app-debug.apk`. Extraia o APK e instale-o em um dispositivo Android ARM64 compatível.

> Esta é uma versão de desenvolvimento (debug), não um lançamento estável.
## Contribuições e relatos de bugs

Relatos de bugs, comentários sobre compatibilidade e sugestões são bem-vindos pela seção de [Issues](https://github.com/theB1T3of87/Live2D-Vtuber-Studio/issues) do repositório.

Ao relatar um problema, inclua:

- Modelo do dispositivo e versão do Android.
- Se o problema ocorre no Estúdio, na sobreposição flutuante ou em ambos.
- O modelo Live2D utilizado, se relevante.
- Etapas para reproduzir o problema.
- Registros relevantes da compilação ou da execução, se disponíveis.

## Contato

Tem dúvidas, sugestões ou encontrou algum problema? Entre em contato:

- **E-mail:** [av3rytheB1T3@gmail.com](mailto:av3rytheB1T3@gmail.com)
- **Discord:** [av3rytheb1t3](https://discord.com/users/av3rytheb1t3)
- **GitHub:** [theB1T3of87](https://github.com/theB1T3of87)

---

<p align="center">
  Feito com carinho para a comunidade Live2D e VTuber. 💜
</p>
