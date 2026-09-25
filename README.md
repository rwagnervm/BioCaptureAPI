# BioCaptureAPI

API REST para comparação, cadastro e identificação de impressões digitais PNG ou WSQ. O projeto usa Java 21, Quarkus 3.39.5, SourceAFIS 3.18.1 e PostgreSQL.

## Funcionalidades

- comparação 1:1 com score bruto da SourceAFIS;
- cadastro incremental de 1 a 10 digitais por pessoa;
- identificação 1:N contra templates mantidos em memória;
- entrada JSON/base64 e multipart para comparação e busca;
- detecção de PNG/WSQ pelo conteúdo;
- autenticação OIDC/JWT habilitável por ambiente;
- migrações Flyway, OpenAPI, health checks e métricas Prometheus;
- testes funcionais com Quarkus, RestAssured e PostgreSQL Dev Services.
- cadastro e busca facial opcionais com InsightFace e pgvector.

## Reconhecimento facial

O recurso facial é desabilitado por padrão. A arquitetura separa:

- `faces`: imagem e metadados da amostra;
- `face_model_contracts`: modelo/digest/preprocessamento ativos;
- `face_embeddings`: vetores `vector(512)` pesquisáveis.

O serviço Python em `face-service/` detecta exatamente uma face e gera embedding L2-normalizado. Ele exige modelo licenciado montado em `face-service/models` e nunca baixa modelos automaticamente.

Para desenvolvimento com pgvector:

```bash
docker compose up -d postgres
```

O PostgreSQL pgvector fica em `localhost:5433`. Configure a API:

```dotenv
DB_URL=jdbc:postgresql://localhost:5433/sourceafis
DB_USERNAME=postgres
DB_PASSWORD=postgres
FLYWAY_LOCATIONS=db/migration,db/face-migration
FACE_ENABLED=true
FACE_SERVICE_URL=http://localhost:8000
FACE_SERVICE_API_KEY=change-me-at-least-16-characters
FACE_MODEL_ID=licensed-model-id
FACE_MODEL_DIGEST=sha256-do-modelo
FACE_PREPROCESSING_VERSION=v1
```

Antes de habilitar faces, insira/ative em `face_model_contracts` um contrato que corresponda exatamente ao modelo do serviço Python.

Exemplo de cadastro somente facial:

```json
{
  "identifier": "87333953300",
  "name": "Roberto Wagner",
  "face": { "base64": "BASE64_PNG_OU_JPEG" }
}
```

Busca:

```http
POST /searchFace
Content-Type: application/json

{"base64":"BASE64_PNG_OU_JPEG"}
```

Retorna somente o melhor candidato acima do limiar. Imagens e embeddings não são retornados.

## Arquitetura

```mermaid
flowchart LR
    Client[Cliente HTTP] --> API[Recursos REST]
    API --> UseCases[Casos de uso]
    UseCases --> AFIS[SourceAFIS]
    UseCases --> Cache[Snapshot de templates]
    UseCases --> DB[(PostgreSQL)]
    DB --> Cache
    OIDC[Provedor OIDC] --> Security[Política de segurança]
    Security --> API
```

O código está dividido em:

- `api`: recursos, DTOs e leitura de uploads;
- `application`: casos de uso de comparação, cadastro e busca;
- `biometrics`: detecção, validação, extração e matching SourceAFIS;
- `persistence`: entidades e repositórios Panache;
- `cache`: snapshot imutável de templates;
- `security`: autenticação condicional;
- `error`: respostas Problem Details;
- `observability`: correlação, health e métricas.

## Pré-requisitos

- JDK 21;
- Docker para os testes com Dev Services, ou PostgreSQL 14+ para execução local;
- banco local `sourceafis` acessível pela configuração informada.

O projeto inclui Maven Wrapper, portanto não depende da versão global do Maven.

## Configuração

Copie os valores aplicáveis de `.env.example` para o ambiente de execução. Não armazene `.env`, tokens ou senhas no repositório.

| Variável                        | Padrão                | Descrição                            |
| -------------------------------- | ---------------------- | -------------------------------------- |
| `DB_URL`                       | Obrigatória           | URL JDBC do PostgreSQL                 |
| `DB_USERNAME`                  | Obrigatória           | Usuário do banco                      |
| `DB_PASSWORD`                  | Obrigatória           | Senha do banco                         |
| `HTTP_PORT`                    | `3000`               | Porta HTTP                             |
| `FINGERPRINT_DPI`              | `500`                | DPI usado pela SourceAFIS              |
| `MATCH_THRESHOLD`              | `40`                 | Score mínimo retornado por`/search` |
| `MAX_IMAGE_BYTES`              | `5242880`            | Limite da imagem decodificada          |
| `MAX_IMAGE_PIXELS`             | `4000000`            | Limite de pixels                       |
| `HTTP_MAX_BODY_SIZE`           | `12M`                | Limite total do corpo HTTP             |
| `HTTP_MAX_FORM_ATTRIBUTE_SIZE` | `6M`                 | Limite por parte multipart             |
| `AUTH_ENABLED`                 | `false`              | Exige JWT OIDC quando`true`          |
| `OIDC_AUTH_SERVER_URL`         | realm local de exemplo | Issuer/auth server OIDC                |
| `OIDC_CLIENT_ID`               | `biocapture-api`     | Client ID esperado                     |
| `OIDC_AUDIENCE`                | `biocapture-api`     | Audience esperada no token             |
| `SWAGGER_UI_ENABLED`           | `true`               | Inclui Swagger UI                      |
| `LOG_JSON`                     | `false`              | Habilita logs JSON                     |
| `APP_LOG_LEVEL`                | `INFO`               | Nível de log da aplicação           |

## Banco de dados

Crie o banco local caso ainda não exista:

```bash
createdb -h localhost -U postgres sourceafis
```

O Flyway executa as migrações em `src/main/resources/db/migration`. O arquivo `database.sql` permanece como referência do schema. Bancos preexistentes são baselined na versão 0 e recebem as migrações idempotentes, incluindo a alteração que permite `people.name` nulo.

`people.public_identifier` possui restrição `UNIQUE`. No PostgreSQL essa restrição cria o índice único usado nas buscas, portanto não há um segundo índice redundante.

As posições são:

| Código | Dedo               |
| ------: | ------------------ |
|       0 | Polegar Direito    |
|       1 | Indicador Direito  |
|       2 | Médio Direito     |
|       3 | Anelar Direito     |
|       4 | Mínimo Direito    |
|       5 | Polegar Esquerdo   |
|       6 | Indicador Esquerdo |
|       7 | Médio Esquerdo    |
|       8 | Anelar Esquerdo    |
|       9 | Mínimo Esquerdo   |

## Execução

`./mvnw quarkus:dev` sozinho não inicia a aplicação porque as configurações do banco são obrigatórias. O arquivo `.env.example` é somente um modelo e não é carregado automaticamente pelo shell.

Crie o arquivo local ignorado pelo Git e ajuste a senha:

```bash
cp .env.example .env
```

Para o PostgreSQL local deste projeto, `.env` deve conter pelo menos:

```dotenv
DB_URL=jdbc:postgresql://localhost:5432/sourceafis
DB_USERNAME=postgres
DB_PASSWORD=postgres
HTTP_PORT=3001
AUTH_ENABLED=false
```

Carregue as variáveis e inicie a aplicação:

```bash
set -a
source .env
set +a
QUARKUS_ANALYTICS_DISABLED=true ./mvnw quarkus:dev -Ddebug=false
```

Neste ambiente, a porta `3000` já é usada por um processo Node, por isso os exemplos abaixo usam `3001`. Em outro ambiente, você pode definir `HTTP_PORT=3000`.

Alternativamente, exporte as variáveis diretamente:

```bash
export DB_URL='jdbc:postgresql://localhost:5432/sourceafis'
export DB_USERNAME='postgres'
export DB_PASSWORD='postgres'
export HTTP_PORT='3001'
./mvnw quarkus:dev
```

A API fica disponível em `http://localhost:3001` com a configuração acima.

Antes de testar biometria, confirme a inicialização:

```bash
curl http://localhost:3001/q/health/ready
```

O retorno deve possuir `"status": "UP"`. A documentação interativa fica em:

```text
http://localhost:3001/q/swagger-ui
```

Se aparecer `Datasource '<default>' was deactivated automatically because its URL is not set`, as variáveis do `.env` não foram exportadas para o processo. Se aparecer `Port already bound`, escolha outra porta com `HTTP_PORT`.

Para empacotar e executar:

```bash
./mvnw package
java -jar target/quarkus-app/quarkus-run.jar
```

## API

### POST /compare

JSON:

```json
{
  "probe": "BASE64_PNG_OU_WSQ",
  "candidate": "BASE64_PNG_OU_WSQ"
}
```

Multipart:

```bash
curl -X POST http://localhost:3000/compare \
  -F probe=@probe.wsq \
  -F candidate=@candidate.png
```

Resposta:

```json
{
  "score": 746.5914145760153
}
```

O score não é porcentagem. A SourceAFIS recomenda 40 como ponto inicial aproximado para FMR de 0,01%, mas o limiar deve ser calibrado para o contexto real.

### POST /register

```json
{
  "identifier": "87333953300",
  "name": "Roberto Wagner",
  "fingerprints": [
    {
      "position": 8,
      "base64": "BASE64_PNG_OU_WSQ"
    }
  ]
}
```

`name` é opcional. Em atualizações, nome ausente, nulo, vazio ou composto somente por espaços preserva o nome existente. Somente as posições enviadas são inseridas ou substituídas.

Criação retorna `201`; atualização retorna `200`:

```json
{
  "identifier": "87333953300",
  "positions": [8],
  "created": true
}
```

### POST /search

JSON:

```json
{
  "base64": "BASE64_PNG_OU_WSQ"
}
```

Multipart:

```bash
curl -X POST http://localhost:3000/search -F fingerprint=@probe.wsq
```

Resposta:

```json
{
  "matches": [
    {
      "identifier": "87333953300",
      "name": "Roberto Wagner",
      "position": 8,
      "score": 746.5914145760153
    }
  ]
}
```

Cada fingerprint acima ou igual a `MATCH_THRESHOLD` gera um item. Uma pessoa pode aparecer várias vezes. A ordem é score decrescente, identifier crescente e posição crescente. Sem correspondências, a resposta é `{ "matches": [] }`.

## Erros

Erros da API usam `application/problem+json`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Base64 inválido",
  "instance": "/compare"
}
```

Status principais: `400`, `401`, `409`, `413`, `415` e `500`. Toda resposta recebe `X-Correlation-ID`; um valor fornecido pelo cliente é aceito até 100 caracteres.

## Autenticação

Com `AUTH_ENABLED=false`, as três APIs são públicas. Com `AUTH_ENABLED=true`, a política HTTP exige uma identidade autenticada e o Quarkus OIDC valida o Bearer JWT usando o issuer, client e audience configurados.

```bash
curl -H 'Authorization: Bearer TOKEN' http://localhost:3000/search \
  -H 'Content-Type: application/json' \
  -d '{"base64":"..."}'
```

Roles não são exigidas nesta versão. Em produção, use HTTPS e um provedor OIDC confiável.

## Cache biométrico

Na inicialização, o cache recebe exatamente uma entrada para cada linha de `fingerprints`, contendo apenas pessoa, identificador, nome, posição e o template desserializado. A consulta normal não carrega `image_bytes`; a imagem é buscada somente para reconstruir templates ausentes ou incompatíveis. Se algum registro não puder ser carregado, a aplicação falha a inicialização em vez de publicar um cache parcial. Após `/register`, o snapshot é substituído atomicamente depois do commit.

Templates serializados dependem da versão da SourceAFIS e não substituem as imagens originais. Esta versão opera em uma única instância; réplicas exigem estratégia externa de invalidação ou distribuição do cache.

## Testes

Execute:

```bash
./mvnw test
./mvnw verify
```

Os testes iniciam PostgreSQL efêmero via Dev Services/Testcontainers e usam amostras PNG/WSQ de `requests.http`. O arquivo também pode ser executado manualmente no cliente HTTP do VS Code.

## Observabilidade

- OpenAPI: `http://localhost:3000/q/openapi`
- Swagger UI: `http://localhost:3000/q/swagger-ui`
- Health: `http://localhost:3000/q/health`
- Readiness: `http://localhost:3000/q/health/ready`
- Métricas Prometheus: `http://localhost:3000/q/metrics`

A métrica `biocapture_templates_cached` informa a quantidade de templates em memória.

## Segurança e privacidade

Imagens, base64, templates, tokens, senhas, nomes e identificadores não são escritos nos logs pela aplicação. Para produção, ainda devem ser definidos criptografia em repouso, retenção e exclusão de biometria, auditoria, rate limiting, backup, resposta a incidentes e requisitos legais aplicáveis.

## Limitações atuais

- cache somente em uma instância;
- busca linear em todos os templates;
- resposta de `/search` sem paginação ou `topN`;
- ausência de endpoints administrativos e exclusão;
- ausência de autorização por roles;
- native image e Kubernetes não validados.

Os requisitos detalhados e o plano ficam em `specs/requirements.md` e `specs/implementation-plan.md`.# biocapture-api

This project uses Quarkus, the Supersonic Subatomic Java Framework.

If you want to learn more about Quarkus, please visit its website: [https://quarkus.io/](https://quarkus.io/).

## Running the application in dev mode

You can run your application in dev mode that enables live coding using:

```shell
./mvnw quarkus:dev
```

> **_NOTE:_**  Quarkus now ships with a Dev UI, which is available in dev mode only at [http://localhost:8080/q/dev/](http://localhost:8080/q/dev/).

## Packaging and running the application

The application can be packaged using:

```shell
./mvnw package
```

It produces the `quarkus-run.jar` file in the `target/quarkus-app/` directory.
Be aware that it’s not an _über-jar_ as the dependencies are copied into the `target/quarkus-app/lib/` directory.

The application is now runnable using `java -jar target/quarkus-app/quarkus-run.jar`.

If you want to build an _über-jar_, execute the following command:

```shell
./mvnw package -Dquarkus.package.jar.type=uber-jar
```

The application, packaged as an _über-jar_, is now runnable using `java -jar target/*-runner.jar`.

## Creating a native executable

You can create a native executable using:

```shell
./mvnw package -Dnative
```

Or, if you don't have GraalVM installed, you can run the native executable build in a container using:

```shell
./mvnw package -Dnative -Dquarkus.native.container-build=true
```

You can then execute your native executable with: `./target/biocapture-api-1.0.0-SNAPSHOT-runner`

If you want to learn more about building native executables, please consult [https://quarkus.io/guides/maven-tooling](https://quarkus.io/guides/maven-tooling).

## Related Guides

- Hibernate ORM with Panache ([guide](https://quarkus.io/guides/hibernate-orm-panache)): Simplified JPA/Hibernate data access layer with active record and repository patterns
- REST Jackson ([guide](https://quarkus.io/guides/rest#json-serialisation)): Jackson serialization support for Quarkus REST. This extension is not compatible with the quarkus-resteasy extension, or any of the extensions that depend on it
- SmallRye Health ([guide](https://quarkus.io/guides/smallrye-health)): Monitor service health
- Hibernate Validator ([guide](https://quarkus.io/guides/validation)): Bean validation using Hibernate Validator and Jakarta Validation annotations
- Flyway ([guide](https://quarkus.io/guides/flyway)): Handle your database schema migrations
- SmallRye OpenAPI ([guide](https://quarkus.io/guides/openapi-swaggerui)): Generate OpenAPI schemas and serve Swagger UI for REST API documentation
- JDBC Driver - PostgreSQL ([guide](https://quarkus.io/guides/datasource)): Connect to the PostgreSQL database via JDBC
- OpenID Connect ([guide](https://quarkus.io/guides/security-openid-connect)): Secure applications with OpenID Connect and OAuth 2.0 using bearer tokens and authorization code flow
- Micrometer Registry Prometheus ([guide](https://quarkus.io/guides/micrometer)): Enable Prometheus support for Micrometer
