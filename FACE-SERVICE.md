# face-service

Microsserviço **interno** do BioCaptureAPI que faz o trabalho de visão computacional que a API Java não faz. É chamado só pela API, nunca diretamente pelo app ou por clientes externos. Código em [face-service/](face-service/).

Ele tem dois papéis:

1. **Reconhecimento facial**: gera o *embedding* (vetor de 512 números) de um rosto e calcula a **prova de vida passiva** da mesma imagem.
2. **Conversão de digitais para WSQ**: trata uma foto de dedo tirada por câmera e a codifica no formato WSQ.

Os fluxos completos, com a API e o banco, estão em [FLUXOS.md](FLUXOS.md).

## Linguagem e bibliotecas

**Linguagem**: Python. Exige `>=3.10`. O servidor de desenvolvimento usa 3.10 e o `Dockerfile`, 3.12. O empacotamento usa `hatchling` ([pyproject.toml](face-service/pyproject.toml)).

| Biblioteca | Versão exigida | Para que serve |
| --- | --- | --- |
| **FastAPI** | `>=0.116,<1` | framework web, validação e rotas |
| **Uvicorn** (`[standard]`) | `>=0.35,<1` | servidor ASGI |
| **pydantic-settings** | `>=2.10,<3` | configuração por variáveis de ambiente `FACE_*` e modelos de resposta |
| **python-multipart** | `>=0.0.20,<1` | recebe a imagem por upload (`multipart/form-data`) |
| **InsightFace** | `>=2.0,<3` | detecção de rosto e embedding (modelo `buffalo_l`) |
| **onnxruntime** | `>=1.22,<2` | executa os modelos ONNX; usa `onnxruntime-gpu` quando há CUDA (o `start.sh` escolhe) |
| **opencv-python-headless** | `>=4.12,<5` | decodificar imagens, recortes, filtros, detector RetinaFace (módulo `dnn`). **Precisa ser a série 4**: o OpenCV 5 removeu o leitor de modelos Caffe (`readNetFromCaffe`) e a prova de vida não funcionaria |
| **NumPy** | `>=2,<3` | arrays de imagem e vetores |
| **Pillow** | `>=10.0,<13` | ler o cabeçalho da imagem (limite de pixels) e gravar WSQ |
| **wsq** | `>=0.8` | plugin do Pillow que codifica o formato WSQ |
| **fingerprint-enhancer** | `>=0.0.14` | realce de cristas com filtros de Gabor (WSQ v2) |
| **Neurotechnology SDK** (opcional) | n/a | só o WSQ v3 (VeriFinger); não vem no pacote, ver abaixo |

Só para testes (`pip install -e ".[test]"`): `pytest`, `pytest-cov` e `httpx`.

**Modelos de IA** (arquivos, não bibliotecas):

| Modelo | Origem | Função |
| --- | --- | --- |
| `det_10g.onnx` (SCRFD) | pacote `buffalo_l` do InsightFace | detecta o rosto |
| `w600k_r50.onnx` (ArcFace ResNet-50) | pacote `buffalo_l` | gera o embedding de 512 dimensões |
| `minifasnet_v2_scale2.7_80x80.onnx` | Silent-Face-Anti-Spoofing (Minivision, Apache-2.0), convertido para ONNX | prova de vida, recorte com escala 2,7 |
| `minifasnet_v1se_scale4.0_80x80.onnx` | idem | prova de vida, recorte com escala 4,0 |
| `deploy.prototxt` + `Widerface-RetinaFace.caffemodel` | idem | localiza o rosto para a prova de vida |
| `1k3d68.onnx` (68 pontos 3D) | pacote `buffalo_l` | pose da cabeça (yaw, pitch, roll) |

O `buffalo_l` tem outros dois modelos (`2d106det`, `genderage`) que o serviço não carrega. Sem o `1k3d68`, o serviço não sobe.

> **Licença do `buffalo_l`**: os modelos pré-treinados do InsightFace são de uso não comercial. Para uso comercial, é preciso trocá-los por um modelo licenciado (configuração `FACE_MODEL_*`). O serviço verifica o SHA-256 do arquivo antes de subir.

## Estrutura do código

```
face-service/
  pyproject.toml            dependências e metadados
  Dockerfile                imagem python:3.12-slim, usuário sem privilégios, porta 8000
  .env.example              variáveis de ambiente (FACE_*)
  src/biocapture_face/
    main.py                 cria o app: create_app(Settings())
    app.py                  rotas, autenticação, limites e tratamento de erros
    config.py               Settings (pydantic-settings, prefixo FACE_)
    engine.py               InsightFaceEngine: carrega os modelos e extrai o embedding
    liveness.py             PassiveLivenessDetector: prova de vida (MiniFASNet)
    quality.py              pose, métricas de qualidade e rosto normalizado
    models.py               modelos de resposta (EmbeddingResponse, HealthResponse, ProblemDetails)
    fingerprint.py          WSQ v1: pré-processamento por limiar adaptativo
    fingerprint_v2.py       WSQ v2: pré-processamento com filtros de Gabor
    fingerprint_v3.py       WSQ v3: SDK Neurotechnology (opcional)
  tools/antispoof/          conversor dos modelos de prova de vida (.pth para ONNX)
  tests/                    pytest: test_api.py e test_liveness.py
  mock_server.py            servidor falso para desenvolvimento sem os modelos
```

## Endpoints

| Rota | Autenticação | Função |
| --- | --- | --- |
| `GET /health` | não | 200 com `status: ready`, o modelo e o modelo de vivacidade; 503 enquanto os modelos não carregam |
| `POST /v1/embeddings` | Bearer | embedding + prova de vida de um rosto |
| `POST /v1/wsq/encode` | Bearer | digital para WSQ, versão 1 |
| `POST /v2/wsq/encode` | Bearer | digital para WSQ, versão 2 |
| `POST /v3/wsq/encode` | Bearer | digital para WSQ, versão 3 (SDK Neurotechnology) |

Todas as rotas autenticadas recebem a imagem em `multipart/form-data`, no campo `image`, e exigem `Authorization: Bearer <FACE_API_KEY>`. Os erros seguem o formato `ProblemDetails` (`type`, `title`, `status`, `detail`, `instance`). O `X-Correlation-ID` enviado pela API é aceito, mas não é usado no serviço.

### `POST /v1/embeddings`

Resposta (200):

```json
{
  "embedding": [0.012, -0.044, "... 512 valores ..."],
  "dimension": 512,
  "detection_score": 0.99,
  "model_id": "buffalo_l",
  "model_digest": "4c06341c...",
  "preprocessing_version": "v1",
  "liveness_score": 0.93,
  "liveness_model": "minifasnet-v2+v1se-80x80",
  "quality": {
    "face_box": {"x": 212, "y": 180, "width": 312, "height": 457},
    "image_width": 848,
    "image_height": 848,
    "pose": {"yaw": 3.1, "pitch": -4.2, "roll": 1.0},
    "sharpness": 379.3,
    "brightness": 115.9
  },
  "aligned_face": "iVBORw0KGgo... (PNG em base64)"
}
```

Passos internos:

1. Lê a imagem com limite de bytes (`FACE_MAX_IMAGE_BYTES`, padrão 5 MB): acima disso, **413**.
2. Lê só o cabeçalho com Pillow e confere o limite de pixels (`FACE_MAX_IMAGE_PIXELS`, padrão 40 milhões), o que barra bombas de descompressão antes de alocar o bitmap: **400**.
3. Decodifica com OpenCV. Imagem inválida: **400**.
4. O InsightFace detecta os rostos (entrada de detecção 640×640). Se não houver **exatamente um**, responde **400** `Expected exactly one face, found N`.
5. Gera o embedding de 512 dimensões, já normalizado (L2). Confere que a dimensão bate, que os valores são finitos e que a norma é 1 (tolerância de 0,002).
6. Mede pose e qualidade e gera o rosto normalizado (abaixo).
7. Calcula a prova de vida passiva (abaixo). Se o detector de vivacidade não achar o rosto: **422**.

O `model_digest` (SHA-256 do arquivo do modelo) e o `preprocessing_version` fazem parte do **contrato do modelo**: a API só aceita o embedding se eles baterem com os configurados e com o contrato ativo no banco. Trocar de modelo exige um novo contrato e reprocessar os rostos já cadastrados.

### Pose, qualidade e rosto normalizado

Feitos pelo [quality.py](face-service/src/biocapture_face/quality.py) sobre a face já detectada:

- **Pose**: o modelo `landmark_3d_68` estima 68 pontos 3D, e o InsightFace converte em ângulos (pitch, yaw, roll) em graus. O serviço leva cada ângulo para a faixa de −90° a 90°, porque a decomposição pode devolver uma rotação equivalente somada a 180°.
- **Rosto normalizado**: `face_align.norm_crop` alinha o rosto pelos 5 pontos de referência no gabarito do ArcFace (olhos, nariz e boca sempre nas mesmas posições). É a mesma normalização que o reconhecimento usa. Ele é devolvido em PNG com `FACE_ALIGNED_FACE_SIZE` pixels de lado (padrão 224).
- **Métricas**, sempre no rosto normalizado de 112×112, para não dependerem do tamanho configurado:
  - `sharpness`: variância do Laplaciano em tons de cinza (desfoque derruba o valor);
  - `brightness`: média de cinza (0 a 255).
- **Caixa do rosto** e tamanho da imagem, em pixels.

Como na prova de vida, o serviço só mede: quem recusa é a API, com limites configuráveis (seção "Pose, qualidade e rosto normalizado" do [README.md](README.md)). Cada medida vai para o log (`face detection=... yaw=... sharpness=... brightness=...`).

### Prova de vida passiva

Calculada junto com o embedding, em um único frame, pelo [liveness.py](face-service/src/biocapture_face/liveness.py):

1. O detector **RetinaFace** (OpenCV `dnn`, Caffe) localiza o rosto. Confiança mínima 0,6.
2. Para cada modelo MiniFASNet, recorta o rosto ampliado pela escala do modelo (2,7 e 4,0) e redimensiona para 80×80, em BGR com valores 0 a 255, sem normalização. É o pré-processamento do treino original, e qualquer desvio piora a precisão.
3. Cada modelo devolve 3 classes; a classe 1 é "rosto real". As probabilidades (softmax) são calculadas por modelo.
4. O `liveness_score` é a **média da probabilidade de rosto real** entre os dois modelos (0 a 1).

O serviço só calcula e devolve o score; **quem recusa é a API**, que compara com `FACE_LIVENESS_MIN` (padrão 0,5) e responde 422. Cada score é registrado no log (`liveness score=...`) para calibrar o limiar.

Com `FACE_LIVENESS_ENABLED=true` (padrão), o serviço **não sobe** se faltarem os quatro arquivos em `<FACE_MODEL_ROOT>/anti_spoof`. Como gerá-los: seção "Prova de vida passiva" do [README.md](README.md).

### `POST /v{1,2,3}/wsq/encode`

Recebe a foto de um dedo feita pela câmera e devolve os bytes do WSQ (`application/octet-stream`). As três versões diferem no tratamento da imagem:

| Versão | Técnica | Saída |
| --- | --- | --- |
| **v1** | espelha a imagem, máscara de pele em HSV, recorte do dedo, realce com CLAHE e operações morfológicas, **limiar adaptativo** | 500×500, escala de cinza |
| **v2** | máscara de pele, recorte, CLAHE e **filtros de Gabor orientados** (`fingerprint-enhancer`), com cristas escuras e vales claros | 500×500, escala de cinza |
| **v3** | **Neurotechnology VeriFinger SDK** extrai a digital | WSQ gerado pelo SDK |

No v1 e no v2 a imagem tratada é gravada como WSQ pelo plugin `wsq` do Pillow. O padrão FBI para WSQ é 500×500 a 500 DPI.

O **v3** é opcional. Exige o SDK (trial ou licenciado) da Neurotechnology, o pacote Python dele, o serviço de ativação `pgds` rodando e as bibliotecas nativas no `LD_LIBRARY_PATH`. Sem isso responde **503** `WSQ encoder v3 is unavailable`.

Erros: **400** imagem inválida ou pré-processamento falhou (por exemplo, sem dedo na foto), **413** imagem grande, **503** encoder indisponível, **500** falha inesperada.

## Configuração

Todas as variáveis têm o prefixo `FACE_` (ver [.env.example](face-service/.env.example)):

| Variável | Padrão | Descrição |
| --- | --- | --- |
| `FACE_API_KEY` | obrigatória | chave Bearer aceita pelo serviço (mínimo 16 caracteres); a API usa o mesmo valor em `FACE_SERVICE_API_KEY` |
| `FACE_MODEL_ID` | obrigatória | nome do pacote de modelos (`buffalo_l`) |
| `FACE_MODEL_ROOT` | obrigatória | pasta raiz dos modelos (`~/.insightface`) |
| `FACE_MODEL_FILE` | obrigatória | arquivo ONNX de reconhecimento; precisa estar dentro de `FACE_MODEL_ROOT` |
| `FACE_MODEL_SHA256` | obrigatória | SHA-256 esperado do arquivo; diferente, o serviço não sobe |
| `FACE_PREPROCESSING_VERSION` | obrigatória | versão do pré-processamento (parte do contrato) |
| `FACE_EMBEDDING_DIMENSION` | `512` | tamanho do vetor |
| `FACE_MAX_IMAGE_BYTES` | `5242880` | limite de bytes por imagem |
| `FACE_MAX_IMAGE_PIXELS` | `40000000` | limite de pixels por imagem |
| `FACE_DETECTION_WIDTH` / `FACE_DETECTION_HEIGHT` | `640` | tamanho da entrada do detector |
| `FACE_MAX_CONCURRENCY` | `4` | extrações e conversões simultâneas |
| `FACE_PROVIDER` | `auto` | `auto` (usa CUDA se houver), `CUDAExecutionProvider` ou `CPUExecutionProvider` |
| `FACE_ALIGNED_FACE_SIZE` | `224` | lado do rosto normalizado devolvido (múltiplo de 112) |
| `FACE_LIVENESS_ENABLED` | `true` | liga a prova de vida passiva |
| `FACE_LIVENESS_MODEL_DIR` | `<FACE_MODEL_ROOT>/anti_spoof` | pasta dos modelos de vivacidade |

## Desempenho e segurança

- **Concorrência**: as rotas com trabalho de CPU são funções síncronas, executadas no *threadpool* do Starlette, para não bloquear o `/health`. Um semáforo (`FACE_MAX_CONCURRENCY`) limita quantas rodam ao mesmo tempo, evitando saturar CPU e memória.
- **GPU**: com `FACE_PROVIDER=auto`, o onnxruntime usa CUDA se disponível e cai para CPU se a inicialização na GPU falhar. A prova de vida usa CPU.
- **Autenticação**: comparação em tempo constante da chave Bearer (`secrets.compare_digest`). `/health` é público.
- **Integridade do modelo**: SHA-256 conferido na inicialização, e o arquivo precisa estar dentro de `FACE_MODEL_ROOT`.
- **Sem downloads automáticos pelo serviço**: ele só lê modelos locais. Quem baixa o `buffalo_l` é o `start.sh`, antes de subir.
- **Docker**: o container roda com usuário sem privilégios (UID 10001).
- **Sem estado**: o serviço não grava nada em disco nem no banco. Imagens e embeddings só existem durante a requisição, e quem persiste é a API.

## Como executar

**Desenvolvimento** (o jeito usado no servidor): o [start.sh](start.sh) da raiz cria o `face-service/.venv`, instala as dependências, baixa o `buffalo_l` se faltar, exporta as variáveis `FACE_*` e sobe o serviço na **porta 8000** com `uvicorn biocapture_face.main:app`. O log vai para `face-service.log`.

**Manual**:

```bash
cd face-service
python3 -m venv .venv && .venv/bin/pip install -e ".[test]"
set -a; source .env.example; set +a   # copie o arquivo, ajuste os valores e exporte (o serviço não lê .env sozinho)
.venv/bin/uvicorn biocapture_face.main:app --app-dir src --host 0.0.0.0 --port 8000
```

**Docker**: `docker build -t biocapture-face face-service` e monte os modelos em `/models` (somente leitura). A imagem não traz modelos.

**Testes**: `cd face-service && PYTHONPATH=src .venv/bin/python -m pytest` (21 testes). Eles usam um motor falso, então não precisam dos modelos. Rodar sem `PYTHONPATH=src` pode importar uma instalação antiga do pacote.

**Preencher faces antigas**: as faces cadastradas antes das colunas de rosto normalizado, pose e qualidade ficam sem rosto normalizado, pose e qualidade. O [tools/backfill_faces.py](face-service/tools/backfill_faces.py) reprocessa a imagem original de cada uma pelo face-service e grava só as colunas novas (o embedding não muda, e nenhum limite de recusa é aplicado). É idempotente e aceita `--dry-run` e `--limit`:

```bash
cd face-service && .venv/bin/pip install -e ".[tools]"
PGPASSWORD=... FACE_API_KEY=... .venv/bin/python tools/backfill_faces.py --dry-run   # só mede e mostra
PGPASSWORD=... FACE_API_KEY=... .venv/bin/python tools/backfill_faces.py
```

Conexão por `PGHOST`, `PGPORT` (padrão 5433), `PGDATABASE`, `PGUSER` e `PGPASSWORD`; o face-service por `--url` (padrão `http://localhost:8000`). Ele avisa quando o embedding novo difere do gravado (cosseno abaixo de 0,9), o que indicaria modelo ou imagem diferente.

**Sem os modelos** (só para testar a API): o `mock_server.py` simula as respostas do serviço.

## Como a API Java usa o serviço

| Classe da API | Rota chamada | Observação |
| --- | --- | --- |
| `FaceEmbeddingGateway` | `GET /health`, `POST /v1/embeddings` | valida o contrato do modelo, a pose e a qualidade e a prova de vida; repassa `X-Correlation-ID` |
| `WsqConversionGateway` | `POST /{versão}/wsq/encode` | confere que o retorno é WSQ (começa com `0xFFA0`) |
| `FaceServiceClient` | n/a | cliente REST (MicroProfile) com timeout de leitura de 30 s e conexão de 2 s |

Se o serviço estiver fora do ar, a API responde **503**, e o `/q/health/ready` da API fica DOWN.
