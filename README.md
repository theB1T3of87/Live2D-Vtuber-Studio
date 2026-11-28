# Live2D VTuber Studio

<p align="center">
  <strong>Um aplicativo Android de personagem Live2D flutuante e estúdio de rastreamento facial.</strong><br>
  Traga seu avatar Cubism para a tela como um personagem flutuante ou teste-o no Estúdio integrado.
</p>

<p align="center">
  <em>Criado e mantido por <strong>Fox Girl Supremacy</strong></em><br>
  <em>Código aberto · Android · Live2D Cubism · Rastreamento facial no próprio dispositivo</em>
</p>

> **Versão de desenvolvimento:** este repositório é o ambiente atual de desenvolvimento. Recursos e compatibilidade podem mudar durante os testes. O lançamento público e a página oficial de download serão anunciados separadamente.

---

## Visão geral

**Live2D VTuber Studio** é um aplicativo Android para carregar modelos Live2D Cubism, exibi-los em uma janela flutuante que pode ser movida e controlar suas expressões e movimentos de cabeça por meio do rastreamento facial realizado no próprio dispositivo.

O projeto combina um sistema nativo de personagem flutuante para Android, o renderizador Live2D Cubism e o mecanismo de rastreamento facial do [VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN).

O aplicativo oferece duas experiências principais:

- **Personagem flutuante:** mantenha um personagem Live2D visível sobre outros aplicativos Android, interaja com ele e permita que ele se movimente pela tela.
- **Estúdio:** visualize um modelo, inicie ou pare o rastreamento facial, confira o estado do rastreamento e o FPS, recalibre a posição neutra e teste manualmente os parâmetros compatíveis do modelo.

Este é um aplicativo Android. Ele não é um programa de VTubing para computador, um complemento do VTube Studio nem um serviço de transmissão ao vivo.

## Recursos

### Modelos Live2D

- Importe uma pasta de modelo usando o seletor de arquivos do Android.
- Detecte arquivos de configuração de modelos Cubism (`.model3.json`) na estrutura de pastas importada.
- Mantenha os arquivos dos modelos importados no armazenamento privado do aplicativo.
- Escolha entre os modelos incluídos e os modelos importados.
- Renderize modelos usando o renderizador Live2D Cubism integrado.
- Visualize o modelo selecionado no Estúdio e na janela flutuante.

**Compatibilidade dos modelos:** utilize um pacote Live2D Cubism completo, incluindo o arquivo `.model3.json`, MOC3, texturas, física, movimentos, expressões e os demais arquivos referenciados. Nem todo modelo utiliza todos os recursos opcionais. As condições de uso definidas pelos criadores dos modelos continuam válidas.

### Personagem flutuante

- Exiba o personagem selecionado sobre outros aplicativos usando a permissão de sobreposição do Android.
- Arraste o personagem pela tela.
- Salve e restaure sua última posição.
- Ajuste o tamanho do personagem.
- Ative ou desative o modo de personagem flutuante.
- Ative ou desative a movimentação automática.
- Ative ou desative as reações às interações.
- Abra um menu radial mantendo o toque pressionado.
- Entre e saia do modo carinho.
- Alimente o personagem usando a interação de petisco na tela.
- Execute movimentos e expressões disponíveis no modelo.
- Reproduza animações configuradas para o estado ocioso.

### Associação de animações e interações

O aplicativo identifica os movimentos e as expressões disponíveis no modelo selecionado e permite:

- Pré-visualizar um movimento ou uma expressão.
- Associá-los a uma ou mais ações do personagem.
- Configurar um peso relativo de seleção.
- Associar animações às ações **Ocioso**, **Carinho**, **Alimentar** e **Falar**.

Os movimentos e as expressões disponíveis dependem do modelo importado.

### Rastreamento facial

O mecanismo ativo de rastreamento facial é fornecido pelo **VirtualFaceCapture-MNN** e funciona localmente no dispositivo Android.

Sinais de rastreamento compatíveis:

- Rotação da cabeça: inclinação para frente/trás, esquerda/direita e rotação lateral.
- Abertura e piscadas dos olhos esquerdo e direito.
- Direção do olhar: horizontal e vertical.
- Abertura da boca.
- Sinais de sorriso e expressão de desagrado.
- Redução da abertura dos olhos associada ao sorriso.

O aplicativo associa esses sinais aos parâmetros compatíveis do Live2D Cubism. Para que cada movimento seja visível, o modelo precisa possuir os IDs de parâmetros correspondentes.

O adaptador do avatar utiliza normalização adaptativa dos ângulos da cabeça e suavização baseada no tempo para os movimentos da cabeça, dos olhos, do olhar e da boca. A redução da abertura dos olhos associada ao sorriso é aplicada aos controles de abertura dos olhos; ela não é um parâmetro de sorriso ocular separado.

### Estúdio

- Pré-visualize o modelo Live2D selecionado.
- Inicie e pare o rastreamento facial.
- Consulte o estado do rastreamento.
- Consulte a taxa de quadros (FPS) informada pelo rastreador.
- Consulte o estado da calibração.
- Recalibre a posição neutra da cabeça.
- Teste manualmente os ângulos da cabeça X/Y/Z.
- Teste manualmente a abertura dos olhos esquerdo e direito.
- Teste manualmente o formato e a abertura da boca.
- Teste manualmente a direção horizontal e vertical do olhar.

O Estúdio também ajuda a verificar se o modelo possui os parâmetros necessários para o adaptador de rastreamento.

## Funcionamento do rastreamento facial

A integração atual segue este fluxo geral:

```text
Câmera Android (Camera2)
          |
          v
VirtualFaceCapture-MNN
          |
          +--> Detecção facial MNN
          +--> Pontos de referência faciais (478 pontos)
          +--> Estimativa da pose da cabeça e calibração
          +--> Sinais ARKit-52 (formas de expressão)
          |
          v
Live2DAvatarAdapter
          |
          +--> Normalização adaptativa dos ângulos
          +--> Suavização baseada no tempo
          +--> Associação aos parâmetros Cubism
          |
          v
Renderizador Cubism do VirtualFaceCapture
          |
          +--> Personagem flutuante
          +--> Prévia do Estúdio
```

A janela flutuante e o Estúdio utilizam a mesma implementação integrada do renderizador e o mesmo adaptador de avatar. As operações nativas do Cubism são encaminhadas para a thread OpenGL do renderizador. Os dois modos também utilizam as mesmas configurações persistidas de suavização e taxa de quadros.

Para detalhes de implementação e da associação atual de parâmetros, consulte a [documentação de rastreamento facial](docs/FACE_TRACKING.md).

## Integrações e tecnologias

| Componente | Função neste projeto |
|---|---|
| [VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN) | Mecanismo integrado de rastreamento facial para Android, processamento da câmera, pontos faciais, pose da cabeça, calibração e saída de formas de expressão ARKit-52. |
| [Alibaba MNN](https://github.com/alibaba/MNN) | Mecanismo de inferência de redes neurais utilizado pelo projeto original de rastreamento facial. |
| [Live2D Cubism SDK](https://www.live2d.com/en/sdk/) | Execução de modelos Live2D, framework Cubism e integração de renderização. |
| [AndroidX](https://developer.android.com/jetpack/androidx) | Bibliotecas de compatibilidade e suporte ao aplicativo Android. |
| [Material Components for Android](https://github.com/material-components/material-components-android) | Componentes visuais utilizados na interface nativa do Android. |
| APIs Android Camera2 e de sobreposição | Acesso à câmera e criação da janela flutuante. |
| OpenGL ES 2.0 | Superfície nativa de renderização Live2D. |

### Referências relacionadas

O VirtualFaceCapture-MNN reconhece e utiliza como referência trabalhos de:

- [OpenSeeFace](https://github.com/emilianavt/OpenSeeFace) — referência para abordagens de pós-processamento de rastreamento facial.
- [Google MediaPipe](https://github.com/google/mediapipe) — referência do projeto original para a abordagem de pontos de referência faciais.

**Importante:** o mecanismo ativo neste repositório é o VirtualFaceCapture-MNN. O aplicativo não utiliza a antiga implementação MediaPipe Tasks Vision como mecanismo ativo de rastreamento facial.

## Compatibilidade com dispositivos

| Requisito | Suporte |
|---|---|
| Plataforma | Somente Android |
| Versão mínima do Android | Android 8.0 (API 26) |
| Arquitetura de CPU | ARM64 (`arm64-v8a`) |
| Gráficos | Dispositivo compatível com OpenGL ES 2.0 |
| Câmera | Acesso à câmera necessário para o rastreamento facial |
| Personagem flutuante | Permissão do Android para exibir sobre outros aplicativos |
| Notificações | A permissão pode ser necessária no Android 13 ou superior |

A configuração atual do Gradle compila o aplicativo para **ARM64**. Dispositivos e emuladores x86 e x86_64 não estão incluídos nos filtros de ABI configurados.

### Recursos ainda não compatíveis

- Computadores com Windows, macOS ou Linux.
- iOS ou iPadOS.
- Compilações Android x86 / x86_64.
- Transmissão direta para Twitch, YouTube ou outras plataformas.
- Saída de webcam virtual para programas de transmissão no computador.

É necessário utilizar um dispositivo Android compatível. O desempenho e a qualidade do rastreamento dependem da câmera, do processador, do hardware gráfico, da iluminação e do modelo Live2D selecionado.

## Permissões

O aplicativo pode solicitar:

- **Câmera:** necessária para executar o rastreamento facial.
- **Exibir sobre outros aplicativos:** necessária para mostrar o personagem flutuante.
- **Notificações:** utilizada pela notificação persistente do serviço em primeiro plano nas versões compatíveis do Android.

O rastreamento facial é processado no próprio dispositivo. O aplicativo não implementa um serviço de rastreamento facial na nuvem nem envia a imagem ao vivo da câmera para um servidor do projeto. O rastreador integrado pode salvar um quadro de depuração no cache privado do aplicativo, conforme documentado pelo projeto original; o Android pode limpar esse cache.

## Compilar a partir do código-fonte

### Requisitos

- JDK 17
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- Gradle wrapper 8.14.3
- CMake 3.22.1 (e qualquer versão adicional exigida pelos módulos originais fixados)
- Git com suporte a submódulos

### Clonar o repositório

Clone o repositório com os submódulos habilitados. O submódulo VirtualFaceCapture-MNN é necessário para a integração de rastreamento facial e Live2D.

```bash
git clone --recurse-submodules https://github.com/theB1T3of87/repo-final.git
cd repo-final
```

Se o repositório foi clonado sem os submódulos, inicialize-os com:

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

O APK gerado normalmente fica em:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Abra o projeto no Android Studio para inspecionar, compilar ou instalar o aplicativo em um dispositivo Android compatível conectado.

## Créditos e agradecimentos

**Fox Girl Supremacy** é a identidade criadora e mantenedora do Live2D VTuber Studio. O código específico do aplicativo, a interface Android, os recursos do personagem flutuante e o trabalho de integração são desenvolvidos como parte deste projeto.

Este projeto também utiliza o trabalho de outros desenvolvedores e organizações. Os softwares, SDKs, modelos e licenças de terceiros continuam pertencendo aos respectivos titulares.

| Projeto / criador | Contribuição |
|---|---|
| **Fox Girl Supremacy** | Projeto original do aplicativo, desenvolvimento Android, interface, sistema de personagem flutuante e integrações. |
| [Voine — VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN) | Mecanismo original de captura facial para Android e referência de integração do renderizador Live2D. |
| [Alibaba — MNN](https://github.com/alibaba/MNN) | Mecanismo de inferência de redes neurais utilizado pelo VirtualFaceCapture-MNN. |
| [Live2D Inc.](https://www.live2d.com/) | Live2D Cubism SDK, Core, framework e recursos de exemplo oficiais. |
| [EmilianAvt — OpenSeeFace](https://github.com/emilianavt/OpenSeeFace) | Referência original reconhecida pelo VirtualFaceCapture-MNN. |
| [Google — MediaPipe](https://github.com/google/mediapipe) | Referência original reconhecida pelo VirtualFaceCapture-MNN; não é o mecanismo ativo em tempo de execução neste projeto. |

Agradecemos aos mantenedores e colaboradores desses projetos por disponibilizarem seus trabalhos.

### Recursos de terceiros

O repositório inclui ou referencia modelos de exemplo Live2D, incluindo o modelo Hiyori. Esses recursos não são ilustrações originais deste aplicativo e continuam sujeitos às condições de uso de amostras da Live2D.

Ao importar um modelo de terceiros, você é responsável por cumprir a licença e as condições de uso definidas pelo criador.

## Licença

O código-fonte criado especificamente para o aplicativo é distribuído sob a [Licença MIT](LICENSE), exceto por componentes de terceiros, SDKs, recursos de exemplo e arquivos que possuam seus próprios avisos de licença ou direitos autorais.

Em particular:

- VirtualFaceCapture-MNN é distribuído sob a [Licença Apache 2.0](https://github.com/Voine/VirtualFaceCapture-MNN/blob/main/LICENSE) do projeto original.
- O Live2D Cubism SDK e o Core são regidos pelo [Contrato de Licença de Software Aberto da Live2D](https://www.live2d.com/eula/live2d-open-software-license-agreement_en.html) e pelos termos relacionados do SDK.
- MNN e todas as demais dependências de terceiros continuam sujeitos às respectivas licenças.
- Modelos de exemplo e conteúdo Live2D importado continuam sujeitos às próprias permissões de uso.

A licença MIT deste repositório **não** substitui nem anula licenças de terceiros. Consulte os arquivos de licença e avisos originais antes de redistribuir compilações ou recursos incluídos.

## Estado do projeto

Este repositório é um ambiente de desenvolvimento ativo. Os recursos, modelos compatíveis, dispositivos suportados e o processo de lançamento podem mudar conforme os testes avançam.

O repositório final será preparado após a conclusão do desenvolvimento e da validação.

## Download

**Download oficial: em breve.**

O link oficial será adicionado aqui quando o aplicativo estiver pronto para distribuição pública. Até lá, os APKs gerados por este repositório devem ser considerados versões de desenvolvimento.

## Contribuições e relatos de problemas

Relatos de erros, informações de compatibilidade e sugestões são bem-vindos na área de [Issues](https://github.com/theB1T3of87/repo-final/issues) do repositório.

Ao relatar um problema, inclua:

- Modelo do dispositivo e versão do Android.
- Se o problema ocorre no Estúdio, na janela flutuante ou em ambos.
- O modelo Live2D utilizado, se for relevante.
- Etapas para reproduzir o problema.
- Registros de compilação ou execução relevantes, se disponíveis.

---

<p align="center">
  Feito com carinho para a comunidade Live2D e VTuber.
</p>
