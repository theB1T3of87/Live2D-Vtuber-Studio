# Auditoria do repositório-base e decisões de migração

Este documento registra o que foi revisado e por que cada parte foi migrada, corrigida ou excluída intencionalmente. O repositório-base é somente para leitura; todas as alterações são feitas em `repo-final`.

## Código do aplicativo migrado

- Atividade Android, configurações, importação de modelos, associação de animações, controlador do personagem, menu radial e serviço de sobreposição.
- Renderizador Live2D, ponte JNI e fontes nativas do aplicativo Cubism.
- Metadados do modelo de exemplo Hiyori, dados de movimentos, binário do modelo e identidade visual.
- Recursos Android, manifesto, configuração Gradle e tarefa de download de modelos.
- Controlador de rastreamento facial e documentação.

Cada adição ou correção de arquivo é registrada separadamente no repositório de destino.

## Correção da arquitetura de rastreamento

O repositório-base continha dois caminhos concorrentes de rastreamento facial:

- O `OverlayService` instanciava `MnnFaceTrackingController`.
- O caminho documentado e mantido era `FaceTrackingController`, utilizando CameraX e MediaPipe Tasks Vision.

A integração experimental MNN/VirtualFaceCapture dependia de uma árvore de integração nativa separada e de um submódulo MNN. Ela não era uma substituição confiável para o caminho MediaPipe Tasks Vision e, por isso, foi excluída do destino limpo. O overlay passou a utilizar o controlador MediaPipe associado ao ciclo de vida de `LifecycleService`.

## Correções de renderização nativa

- Inicializar a largura e a altura da superfície EGL antes de carregar um modelo Cubism.
- Adiar o primeiro carregamento do modelo até que `OnSurfaceChanged` forneça dimensões válidas.
- Rejeitar configurações de modelo ausentes e arquivos `.moc3` inexistentes antes da análise.
- Ignorar texturas ausentes ou inválidas em vez de acessar dados nulos.
- Proteger operações de movimento, teste de toque e desenho quando o modelo ou renderizador não estiver disponível.
- Liberar referências JNI locais após leituras de recursos e arquivos.
- Enfileirar comandos do renderizador recebidos antes de a superfície TextureView estar pronta.
- Registrar falhas de inicialização, troca de quadros e renderização nativa EGL em vez de ignorá-las silenciosamente.

## Correções do sistema de compilação

- Remover conjuntos de fontes MNN e alvos nativos do destino.
- Remover diretórios duplicados de shaders; os dois shaders necessários para sprites ficam no diretório de recursos do aplicativo.
- Configurar o backend OpenGL do Cubism Framework antes de adicionar seu projeto CMake.
- Adicionar um script fixado de provisionamento de recursos. Ele baixa o arquivo SDK e copia as texturas do modelo de exemplo Hiyori desse arquivo. Ele não clona o repositório-base.

## Conteúdo do repositório-base excluído intencionalmente

- `tracking-integration/` e `ThirdParty/MNN/`: integração experimental MNN/VirtualFaceCapture, não utilizada pelo mecanismo MediaPipe selecionado naquela etapa.
- `.github/workflows/import-flope.yml`: fluxo de trabalho que importa outro projeto e pode substituir a árvore de trabalho; inseguro para esta migração.
- `FoxGirlSupremacy/app/`: projeto de aplicativo legado, não utilizado pelo aplicativo de destino.
- `cubismFramework/`: módulo separado e não utilizado, não incluído nas configurações Gradle da raiz.
- Documentos antigos de estado e transferência que descreviam configurações de compilação anteriores; substituídos pela documentação atual do projeto.

O Live2D Native SDK e os recursos do modelo de exemplo Hiyori mantêm os termos de licença próprios da Live2D. A licença MIT do repositório não substitui esses termos.

## Estado da validação

O fluxo de trabalho já provisionou o arquivo SDK e chegou à configuração do Gradle. Execuções anteriores revelaram e corrigiram shaders duplicados e uma variável CMake ausente do Cubism OpenGL. Uma compilação limpa do commit mais recente ainda precisa ser confirmada; nenhum APK deve ser descrito como verificado até que essa execução seja concluída com sucesso.
