# Fluxos das APIs

Diagramas (Mermaid) do que cada endpoint do BioCaptureAPI faz e com quais serviços conversa. O GitHub, o VS Code (extensão Markdown Mermaid) e o IntelliJ renderizam os blocos abaixo.

- [Visão geral](#visão-geral)
- [Autenticação e correlação](#autenticação-e-correlação)
- [POST /convertFingerprint](#post-convertfingerprint)
- [POST /compareFingerprint](#post-comparefingerprint)
- [POST /searchFingerprint](#post-searchfingerprint)
- [POST /register](#post-register)
- [POST /compareFace](#post-compareface)
- [POST /searchFace](#post-searchface)
- [Dentro do face-service](#dentro-do-face-service)
- [Mapa de erros](#mapa-de-erros)

## Visão geral

Quais serviços cada endpoint usa:

```mermaid
flowchart LR
    App["App Flutter<br/>(BioCaptureFront)"] -->|"HTTPS + X-API-Key"| API

    subgraph API["BioCaptureAPI (Quarkus)"]
        direction TB
        CONV["/convertFingerprint"]
        CMPF["/compareFingerprint"]
        SRCF["/searchFingerprint"]
        REG["/register"]
        CMPFACE["/compareFace"]
        SRCFACE["/searchFace"]
        CACHE[("Cache de templates<br/>SourceAFIS em memória")]
    end

    FS["face-service (FastAPI)<br/>InsightFace + MiniFASNet + WSQ"]
    DB[("PostgreSQL + pgvector")]

    CONV -->|"/v1,v2,v3/wsq/encode"| FS
    CONV -.->|"histórico"| DB
    CMPF -->|"SourceAFIS local"| CMPF
    SRCF --> CACHE
    REG -->|"/v1/embeddings (se tem face)"| FS
    REG -->|"pessoa, digitais, face"| DB
    REG -.->|"atualiza após commit"| CACHE
    CMPFACE -->|"/v1/embeddings x2"| FS
    SRCFACE -->|"/v1/embeddings"| FS
    SRCFACE -->|"vizinho mais próximo (HNSW)"| DB
    CACHE -.->|"carga na inicialização"| DB
```

Linha cheia = chamada obrigatória; pontilhada = efeito colateral ou carga.

## Autenticação e correlação

Vale para todos os endpoints protegidos (`/convertFingerprint`, `/compareFingerprint`, `/compareFace`, `/register`, `/searchFingerprint`, `/searchFace`).

```mermaid
flowchart TD
    R["Requisição"] --> P{"Caminho protegido?"}
    P -- "não (ex.: /q/health)" --> H["Segue sem autenticação"]
    P -- "sim" --> A{"AUTH_ENABLED?"}
    A -- "não (dev/teste)" --> H
    A -- "sim" --> K{"X-API-Key presente<br/>e SHA-256 igual a uma chave<br/>de API_KEYS?"}
    K -- "sim" --> H
    K -- "não" --> O{"Identidade OIDC<br/>autenticada?"}
    O -- "sim" --> H
    O -- "não" --> E["401 problem+json"]
    H --> C["CorrelationFilter: usa o X-Correlation-ID<br/>recebido ou gera um novo"]
    C --> RES["Resource"]
```

O mesmo `X-Correlation-ID` é repassado ao face-service nas chamadas internas, que usam `Authorization: Bearer <FACE_SERVICE_API_KEY>`.

## POST /convertFingerprint

Converte uma imagem de digital (PNG/JPEG em base64) para WSQ. A API não converte: delega ao face-service.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant A as API (ConvertFingerprintResource)
    participant G as WsqConversionGateway
    participant F as face-service
    participant D as PostgreSQL

    C->>A: POST /convertFingerprint?version=v1|v2|v3 {image}
    A->>A: valida corpo, WsqVersion.parse, decodifica base64
    A->>G: encode(imagem, versão)
    alt FACE_ENABLED=false
        G-->>A: 503 "Serviço de conversão está desabilitado"
    else habilitado
        G->>F: POST /{versão}/wsq/encode (Bearer, X-Correlation-ID)
        alt WSQ válido (começa com 0xFFA0)
            F-->>G: bytes WSQ
            G-->>A: WSQ
            A->>D: grava histórico SUCCESS (original + WSQ)
            A-->>C: 200 {base64 do WSQ}
        else erro do serviço
            F-->>G: 400/413/415/503/outro
            G-->>A: ApiException mapeada
            A->>D: grava histórico ERROR
            A-->>C: 400/413/415/503/502
        end
    end
    Note over A,D: A gravação do histórico é auxiliar: se falhar, só vai para o log<br/>e a resposta ao cliente não muda.
```

## POST /compareFingerprint

Comparação 1:1 de duas digitais. Resolve tudo dentro da API, sem rede nem banco.

```mermaid
flowchart LR
    C["Cliente<br/>JSON (probe, candidate em base64)<br/>ou multipart"] --> R["CompareFingerprintResource"]
    R --> D["decodifica / lê os dois arquivos"]
    D --> P["FingerprintProcessor<br/>extrai template SourceAFIS de cada imagem"]
    P --> M["FingerprintMatcher<br/>calcula o score"]
    M --> O["200 {score}"]
```

## POST /searchFingerprint

Busca 1:N de uma digital no cache de templates em memória. O banco só é usado na carga inicial.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant A as SearchFingerprintResource
    participant S as SearchService
    participant K as TemplateCache
    participant W as Threads de busca

    C->>A: POST /searchFingerprint?limit=N (base64 ou multipart)
    A->>S: search(imagem, limit)
    S->>K: loaded()?
    alt cache ainda carregando
        S-->>C: 503 "Cache biométrico ainda não está pronto"
    else pronto
        S->>S: extrai template do probe (SourceAFIS)
        S->>K: snapshot() (lista imutável)
        par divide em fatias de pelo menos 256 candidatos
            S->>W: fatia 1: matcher.match(...)
            S->>W: fatia 2: matcher.match(...)
            S->>W: fatia N: matcher.match(...)
        end
        W-->>S: matches com score maior ou igual ao limiar
        S->>S: ordena (score desc, identifier, posição) e aplica limit
        S-->>C: 200 {matches}
    end
```

Paralelismo: `FINGERPRINT_SEARCH_PARALLELISM` (padrão = núcleos disponíveis). `limit` vai de 1 a 1000.

## POST /register

Cadastro (upsert pelo `identifier`) de digitais e/ou face na mesma chamada. O trecho facial só roda se a requisição trouxer `face`.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant R as RegisterResource
    participant FP as FacePreparationService
    participant F as face-service
    participant S as RegisterService
    participant D as PostgreSQL
    participant K as TemplateCache

    C->>R: POST /register {identifier, name?, fingerprints[], face?}
    R->>FP: prepare(face)
    opt face informada
        FP->>FP: decodifica base64, valida PNG/JPEG, limites, SHA-256
        FP->>F: POST /v1/embeddings
        F-->>FP: embedding, pose, qualidade, rosto normalizado, liveness_score
        FP->>FP: valida contrato do modelo, pose e qualidade, prova de vida (422 se reprovada)
    end
    FP-->>R: PreparedFace (ou nulo)
    R->>S: register(request, face)
    S->>S: exige digital ou face (400) e posições 0..9 sem repetição
    rect rgb(235, 245, 255)
        Note over S,D: Transação única
        opt face informada
            S->>D: busca face com o mesmo SHA-256
            S->>D: vizinho mais próximo (pgvector)
            Note over S: igual ao SHA ou cosseno >= 0.95 -> 409 "Face idêntica já cadastrada"<br/>cosseno >= limiar com outro identifier -> 409 "Face já cadastrada para outro identificador"
        end
        S->>D: cria ou localiza a pessoa e atualiza o nome se enviado
        loop cada digital
            S->>S: FingerprintProcessor: imagem, template SourceAFIS
            S->>D: insere ou substitui na posição
        end
        opt face informada
            S->>D: insere face (original, rosto normalizado, pose, qualidade, vivacidade) e embedding
        end
    end
    S-->>K: evento FingerprintsCommitted (só após o commit)
    K->>K: mescla os templates novos no cache
    S-->>C: 201 (pessoa nova) ou 200 {identifier, positions, faceId, created}
```

Qualquer falha dentro da transação (por exemplo, nenhum contrato de modelo facial ativo, que responde 503) desfaz também a criação da pessoa.

## POST /compareFace

Comparação 1:1 de dois rostos: dois embeddings e um cosseno. Não usa o banco.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant A as CompareFaceResource
    participant G as FaceEmbeddingGateway
    participant F as face-service

    C->>A: POST /compareFace {probe, candidate} (base64 ou multipart)
    A->>A: decodifica e valida as duas imagens
    A->>G: extract(probe)
    G->>F: POST /v1/embeddings
    F-->>G: embedding, qualidade, liveness_score
    G->>G: contrato do modelo, norma, pose e qualidade, prova de vida
    A->>G: extract(candidate)
    G->>F: POST /v1/embeddings
    F-->>G: embedding, qualidade, liveness_score
    G->>G: contrato do modelo, norma, pose e qualidade, prova de vida
    A->>A: cosseno(probe, candidate)
    A-->>C: 200 {matched: cosseno >= FACE_MATCH_THRESHOLD, score}
    Note over G: As duas imagens passam pela prova de vida,<br/>e se qualquer uma reprovar a resposta é 422.
```

## POST /searchFace

Busca 1:N de um rosto no pgvector. Devolve só o melhor candidato.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant A as SearchFaceResource
    participant G as FaceEmbeddingGateway
    participant F as face-service
    participant D as PostgreSQL (pgvector)

    C->>A: POST /searchFace {base64} (ou multipart)
    A->>A: decodifica e valida a imagem
    A->>G: extract(imagem)
    G->>F: POST /v1/embeddings
    F-->>G: embedding, qualidade, liveness_score
    G->>G: contrato do modelo, norma, pose e qualidade, prova de vida
    G-->>A: embedding validado
    A->>D: SELECT ... ORDER BY embedding <=> probe LIMIT 1<br/>(contrato ativo, índice HNSW cosseno)
    alt nenhum rosto cadastrado
        A-->>C: 200 {matched: false}
    else
        A->>A: cosseno(probe, mais próximo)
        alt abaixo de FACE_MATCH_THRESHOLD
            A-->>C: 200 {matched: false, score}
        else
            A-->>C: 200 {matched: true, score, faceId, identifier, name}
        end
    end
```

## Dentro do face-service

O que o serviço Python faz em cada rota (todas exigem `Authorization: Bearer`, e o trabalho de CPU é limitado por `max_concurrency`):

```mermaid
flowchart TD
    subgraph EMB["POST /v1/embeddings"]
        direction TB
        E1["lê a imagem com limite de bytes (413)"] --> E2["lê só o cabeçalho: limite de pixels (400)"]
        E2 --> E3["decodifica com OpenCV (400 se inválida)"]
        E3 --> E4["InsightFace buffalo_l: detecta rostos"]
        E4 --> E5{"exatamente 1 rosto?"}
        E5 -- "não" --> E6["400"]
        E5 -- "sim" --> E7["embedding de 512 dimensões, L2-normalizado"]
        E7 --> E7b["pose (landmark_3d_68), qualidade<br/>e rosto normalizado (norm_crop)"]
        E7b --> E8["prova de vida passiva:<br/>RetinaFace localiza o rosto<br/>MiniFASNetV2 (escala 2.7) + V1SE (escala 4.0) em recortes 80x80<br/>score = média da probabilidade de rosto real"]
        E8 --> E9{"rosto achado?"}
        E9 -- "não" --> E10["422"]
        E9 -- "sim" --> E11["200 {embedding, detection_score, quality,<br/>aligned_face, liveness_score, model_digest}"]
    end

    subgraph WSQ["POST /v1, /v2, /v3/wsq/encode"]
        direction TB
        W1["lê a imagem e valida (limites)"] --> W2{"versão"}
        W2 -- "v1" --> W3["limiar adaptativo"]
        W2 -- "v2" --> W4["filtro de Gabor"]
        W2 -- "v3" --> W5["SDK Neurotechnology"]
        W3 --> W6["codifica WSQ"]
        W4 --> W6
        W5 -- "SDK ausente" --> W7["503"]
        W5 --> W6
        W6 --> W8["200 bytes WSQ"]
    end

    HEALTH["GET /health<br/>ready só com os modelos carregados"]
```

Na API, o `/q/health/ready` consulta esse `/health` e fica DOWN se o modelo facial ou a prova de vida não estiverem prontos.

## Mapa de erros

| Código | Quando | Origem |
| --- | --- | --- |
| 400 | corpo/base64/formato inválido, posições repetidas, sem digital nem face, imagem rejeitada pelo face-service | API ou face-service |
| 401 | sem `X-API-Key` válida nem identidade OIDC | política de autenticação |
| 409 | face duplicada ou já cadastrada para outro identificador | `/register` |
| 413 / 415 | imagem acima do limite / formato não suportado | API ou face-service |
| 422 | pose/qualidade fora dos limites, prova de vida reprovada ou rosto não localizado pelo detector de vivacidade | faces (todas as rotas com imagem facial) |
| 502 | resposta inválida do face-service (contrato, norma, WSQ) | gateways |
| 503 | cache ainda carregando, face-service fora do ar ou desabilitado, sem contrato facial ativo, conversor v3 indisponível | vários |

Todo erro usa `application/problem+json` e a resposta traz `X-Correlation-ID`.
