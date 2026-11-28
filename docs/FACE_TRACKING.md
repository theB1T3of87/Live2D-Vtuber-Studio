# Rastreamento facial

## Mecanismo ativo

`OverlayService.updateFaceTracking()` cria um `VirtualFaceCaptureController` quando a opção de rastreamento facial está ativada e a permissão da câmera foi concedida. O controlador utiliza o `PipelineFaceTracker` fixado no submódulo VirtualFaceCapture-MNN.

O caminho ativo dos dados é:

`Camera2 → quadros YUV diretos → detecção facial MNN → pontos faciais MNN (478 pontos) → formas ARKit-52 + pose da cabeça calibrada → Live2DAvatarAdapter → JNI → renderizador Cubism`

O mecanismo controla sua própria câmera Camera2, as etapas de processamento YUV, os trabalhadores de inferência, a calibração e o cálculo de FPS. Ele não utiliza a antiga implementação CameraX / MediaPipe.

## Associação dos sinais

| Sinal do VirtualFaceCapture | Parâmetro Cubism |
|---|---|
| Inclinação / rotação relativa e calibrada da cabeça | `ParamAngleX`, `ParamAngleY`, `ParamAngleZ` |
| `eyeBlinkLeft`, `eyeBlinkRight` | `ParamEyeLOpen`, `ParamEyeROpen` |
| `eyeLookIn/Out/Up/Down*` | `ParamEyeBallX`, `ParamEyeBallY` |
| `jawOpen` | `ParamMouthOpenY` |
| `mouthSmile*`, `mouthFrown*` | `ParamMouthForm` |

O `Live2DAvatarAdapter` normaliza os três eixos de rotação da cabeça e encaminha as atualizações dos parâmetros nativos para a thread OpenGL do renderizador. Para que cada movimento seja visível, o modelo precisa disponibilizar os IDs de parâmetros Cubism correspondentes.

## Renderizador e ciclo de vida

- `VirtualFaceCaptureRenderer` hospeda o renderizador Live2D do mesmo projeto de referência fixado no repositório.
- A visualização nativa `LAppView` é criada antes que o Cubism inicialize seus shaders OpenGL; isso evita o problema de ordem de inicialização existente no adaptador de atividade da demonstração de referência.
- O modelo é carregado pela ponte JNI de referência a partir dos recursos `live2d` do aplicativo ou dos arquivos importados para o armazenamento privado.
- A mesma implementação de renderizador é utilizada pela janela flutuante e pela `StudioActivity`.
- A prévia do Estúdio pode iniciar e parar o rastreamento, exibir FPS e estado da calibração, recalibrar a pose neutra e testar manualmente os parâmetros da cabeça, dos olhos, da boca e do olhar.
- Os quadros são processados no próprio dispositivo e não são enviados para servidores. O mecanismo original fixado no repositório salva atualmente o primeiro quadro de entrada no cache privado do aplicativo para depuração; o Android pode limpar esse cache.
- O Estúdio e a janela flutuante aplicam as mesmas configurações persistidas de suavização e taxa de quadros ao renderizador, mantendo a resposta visual consistente entre os dois modos.

## Validação

O APK de depuração passou pela compilação `:app:assembleDebug` no GitHub Actions. Isso confirma a compilação Kotlin e nativa, mas não confirma o comportamento no dispositivo. No celular Android de destino, ainda é necessário verificar:

1. Se o modelo selecionado ou importado aparece no Estúdio e na janela flutuante.
2. Se a janela flutuante permanece transparente e não bloqueia toques fora do personagem.
3. Se a permissão da câmera, a inicialização Camera2 e a inferência MNN funcionam no dispositivo.
4. Se os movimentos X/Y/Z da cabeça, piscadas, direção do olhar, abertura da boca e formato da boca controlam os parâmetros esperados do modelo.
5. Se sair do Estúdio ou encerrar a janela flutuante libera a câmera e o renderizador nativo corretamente.
6. Se a suavização e a resposta do rastreamento são equivalentes no Estúdio e na janela flutuante.
