# Requisitos do BioCaptureAPI

## 1. Objetivo

Construir uma API Java 21 com Quarkus, SourceAFIS 3.18.1 e PostgreSQL para:

- comparação 1:1 de impressões digitais;
- cadastro incremental de pessoas e impressões digitais;
- identificação 1:N contra templates mantidos em memória.

A API deve aceitar imagens PNG e WSQ, priorizando desempenho, segurança, manutenibilidade e rastreabilidade de erros.

## 2. Contratos HTTP

### 2.1 POST /compare

Compara duas impressões digitais e retorna o score bruto da SourceAFIS.

Entradas aceitas:

- `application/json` com `probe` e `candidate` em base64 puro;
- `multipart/form-data` com as partes de arquivo `probe` e `candidate`.

Resposta de sucesso:

```json
{
  "score": 746.5914145760153
}
```

Regras:

- detectar PNG ou WSQ pelo conteúdo binário;
- confirmar o formato pela decodificação;
- não confiar na extensão, nome do arquivo ou `Content-Type` informado;
- não converter o score em porcentagem;
- não retornar decisão booleana de match.

### 2.2 POST /register

Cadastra ou atualiza uma pessoa e de 1 a 10 impressões digitais.

Payload:

```json
{
  "identifier": "87333953300",
  "name": "Roberto Wagner",
  "fingerprints": [
    {
      "position": 8,
      "base64": "..."
    }
  ]
}
```

Regras:

- `identifier` é obrigatório, deve ter de 1 a 100 caracteres e não pode conter apenas espaços;
- `identifier` é único na tabela `people` e deve possuir índice único para busca;
- no PostgreSQL, a restrição `UNIQUE` de `public_identifier` atende simultaneamente à unicidade e à indexação, sem necessidade de índice duplicado;
- `name` é opcional e, quando informado, deve ter de 1 a 200 caracteres úteis;
- valor de `name` ausente, nulo, vazio ou contendo apenas espaços é tratado como não informado;
- ao criar uma pessoa, `name` pode permanecer nulo;
- ao atualizar pessoa existente, o nome só é alterado quando vier preenchido; caso contrário, o nome armazenado é preservado;
- `fingerprints` é obrigatório e deve conter de 1 a 10 itens;
- cada item contém `position` entre 0 e 9 e `base64` válido;
- posições não podem se repetir no mesmo payload;
- cadastro existente é mesclado por posição: somente as posições enviadas são inseridas ou substituídas;
- posições não enviadas são preservadas;
- pessoa, imagens e templates são persistidos na mesma transação;
- responder `201 Created` na criação e `200 OK` na atualização;
- a resposta informa o identificador e as posições processadas, sem devolver imagens ou templates.

### 2.3 POST /search

Compara uma impressão digital com todos os templates carregados em memória e retorna todas as impressões que atingirem o limiar configurado.

Entradas aceitas:

- `application/json` com `base64` em base64 puro;
- `multipart/form-data` com a parte de arquivo `fingerprint`.

Resposta de sucesso:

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

Regras:

- comparar a probe contra todas as posições armazenadas, sem filtro por dedo;
- incluir somente fingerprints cujo score seja maior ou igual a `MATCH_THRESHOLD`;
- ordenar `matches` por `score` decrescente;
- usar como desempate determinístico `identifier` crescente e depois `position` crescente;
- cada fingerprint aprovada gera um item; uma mesma pessoa pode aparecer mais de uma vez quando várias posições ultrapassarem o limiar;
- `name` pode ser nulo quando não cadastrado;
- quando nenhuma fingerprint atingir o limiar, retornar `200 OK` com `{ "matches": [] }`;
- não limitar silenciosamente os resultados nesta versão; eventual paginação ou `topN` será uma evolução explícita do contrato.

## 3. Posições das impressões

| Código | Descrição |
|---:|---|
| 0 | Polegar Direito |
| 1 | Indicador Direito |
| 2 | Médio Direito |
| 3 | Anelar Direito |
| 4 | Mínimo Direito |
| 5 | Polegar Esquerdo |
| 6 | Indicador Esquerdo |
| 7 | Médio Esquerdo |
| 8 | Anelar Esquerdo |
| 9 | Mínimo Esquerdo |

## 4. Biometria e formatos

- Usar `FingerprintImage`, `FingerprintImageOptions`, `FingerprintTemplate` e `FingerprintMatcher` da SourceAFIS 3.18.1.
- Usar DPI padrão 500, configurável por `FINGERPRINT_DPI`.
- Usar limiar padrão 40, configurável por `MATCH_THRESHOLD`.
- Aceitar exclusivamente PNG e WSQ.
- Detectar os formatos por assinaturas binárias e validá-los pelo decoder SourceAFIS.
- WSQ será decodificado pela dependência JNBIS transitiva da SourceAFIS.
- Armazenar a imagem original em `image_bytes`, o formato em `image_format` e o template serializado em `template_bytes`.
- Tratar templates serializados como cache computacional dependente da versão da SourceAFIS, nunca como substitutos da imagem original.
- Rejeitar arquivos vazios, corrompidos, formatos diferentes de PNG/WSQ e imagens sem template utilizável.
- Aplicar limites configuráveis de bytes codificados, bytes decodificados, dimensões e quantidade de pixels antes da extração.

## 5. Persistência

- Reutilizar as tabelas `people`, `fingerprint_position` e `fingerprints` definidas em `database.sql`.
- `people.public_identifier` deve permanecer `NOT NULL UNIQUE`; a restrição gera o índice único usado nas buscas.
- `people.name` deve aceitar `NULL`.
- A chave primária de `fingerprints` permanece `(person_id, position_id)`.
- Uma pessoa pode ter no máximo uma fingerprint por posição.
- Configurar conexão exclusivamente por `DB_URL`, `DB_USERNAME` e `DB_PASSWORD`.
- O ambiente local pode usar `postgresql://postgres:postgres@localhost:5432/sourceafis`, sem gravar credenciais reais no código ou no repositório.
- Gerenciar o schema com Flyway e validar o mapeamento com Hibernate em modo `validate`.
- Bancos já criados com `people.name NOT NULL` devem receber migração explícita para remover a restrição.

## 6. Cache e busca

- Manter no cache exatamente uma entrada para cada registro da tabela `fingerprints`.
- Cada entrada deve conter somente `person_id`, `public_identifier`, `name`, `position_id` e o `FingerprintTemplate` desserializado.
- Carregar somente essas colunas no caminho normal; consultar `image_bytes` apenas quando o template precisar ser reconstruído.
- Falhar a inicialização em vez de publicar um cache parcial quando qualquer registro não puder ser carregado.
- Recriar pela imagem original templates nulos, incompatíveis ou corrompidos e atualizar o banco.
- Atualizar atomicamente o snapshot somente após o commit de `/register`.
- Requisições de busca não podem observar cache parcialmente atualizado.
- Construir `FingerprintMatcher` apenas uma vez por probe e reutilizá-lo para todos os candidatos.
- Coletar todos os candidatos acima do limiar e ordenar o resultado após as comparações.
- Cache distribuído e sincronização entre réplicas ficam fora do escopo desta versão.

## 7. Segurança e configuração

- `AUTH_ENABLED=false` permite acesso anônimo durante protótipo e desenvolvimento.
- `AUTH_ENABLED=true` exige Bearer JWT válido em `/compare`, `/register` e `/search` via Quarkus OIDC.
- Issuer, auth server, client, audience e segredos OIDC vêm de variáveis de ambiente.
- Roles não serão exigidas nesta fase.
- Desabilitar o cliente OIDC quando a autenticação estiver inativa.
- Não registrar imagens, base64, templates, tokens, senhas, nomes ou identificadores em logs.
- Usar IDs de correlação e logs estruturados sanitizados.

## 8. Erros e observabilidade

- Retornar erros no formato Problem Details.
- Usar `400` para payload, base64, imagem, formato ou posição inválidos.
- Usar `401` para token ausente ou inválido quando autenticação estiver ativa.
- Usar `413` quando limites de entrada forem excedidos.
- Usar `415` para media type não aceito.
- Usar `500` para falhas inesperadas sem expor detalhes internos.
- Expor OpenAPI e Swagger UI no ambiente de desenvolvimento.
- Expor health/readiness para aplicação, banco e estado do cache.
- Expor métricas de latência, contagem e tamanho do cache sem dados pessoais.

## 9. Qualidade e testes

- Organizar o código em recursos REST/DTOs, casos de uso, domínio biométrico, persistência e infraestrutura.
- Manter transações na camada de serviço, não nos recursos REST.
- Usar Jakarta Bean Validation e tratamento centralizado de exceções.
- Criar testes unitários para detecção de formato, validação, matching, ordenação e atualização opcional do nome.
- Criar testes Quarkus/RestAssured para JSON e multipart.
- Usar PostgreSQL efêmero por Dev Services/Testcontainers nos testes.
- Cobrir PNG, WSQ, base64 inválido, formatos indevidos, limites, posições inválidas/duplicadas, upsert parcial, rollback, cache vazio, múltiplos matches, ordenação, empate e autenticação ativa/inativa.
- Manter `requests.http` como smoke test manual executável no VS Code.
- Executar a automação funcional por JUnit/RestAssured no Maven.

## 10. Fora do escopo inicial

- endpoints de consulta, exclusão ou administração;
- roles de autorização;
- rate limiting;
- criptografia de coluna;
- cache distribuído;
- busca multi-dedo agregada;
- paginação ou `topN` em `/search`;
- native image;
- implantação Kubernetes.

## 11. Reconhecimento facial

### 11.1 Evolução do POST /register

- `fingerprints` torna-se opcional com 0 a 10 itens.
- `face` é opcional e singular no formato `{ "base64": "..." }`.
- Pelo menos uma fingerprint ou uma face deve ser informada.
- Cada face enviada cria uma nova amostra; faces anteriores da pessoa são preservadas.
- A imagem facial deve conter exatamente uma face.
- Fingerprints e face são processadas antes da transação e persistidas atomicamente.
- A resposta inclui `faceId` anulável e nunca devolve imagem ou embedding.

### 11.2 POST /searchFace

- Aceita JSON `{ "base64": "..." }` ou multipart com parte `face`.
- Extrai o embedding no serviço InsightFace e pesquisa somente o contrato facial ativo.
- Retorna `matched`, `score`, `faceId`, `identifier` e `name` quando o score atinge `FACE_MATCH_THRESHOLD`.
- Abaixo do limiar retorna o melhor score sem identidade; sem faces retorna `score=null`.
- O score é similaridade cosseno em `[-1, 1]`, não probabilidade.
- Nunca retorna embedding ou imagem.

### 11.3 Persistência facial separada

- `people` permanece estritamente cadastral.
- `faces` armazena imagem original, formato, SHA-256, score e metadados de detecção.
- `face_model_contracts` versiona modelo, digest, preprocessamento, dimensão e finalidade.
- `face_embeddings` armazena `vector(512)` e referência a face/contrato.
- `UNIQUE(face_id, contract_id)` permite reprocessar modelos sem duplicar imagens.
- A busca vetorial nunca deve carregar `image_bytes`.
- Busca exata por cosseno é o padrão inicial; HNSW depende de benchmark de recall/latência.

### 11.4 InsightFace

- Microserviço Python/FastAPI stateless detecta/alinha exatamente uma face e gera embedding L2-normalizado.
- Formatos iniciais: PNG e JPEG, detectados pelo conteúdo.
- Modelo é montado offline, read-only e validado por SHA-256; nenhum download automático.
- Código InsightFace é MIT, mas a licença do modelo deve permitir o uso final.
- Serviço interno usa API key, correlação, timeouts e logs sem biometria.
- dlib não é usado: o cosseno exato do mesmo embedding ArcFace é o matcher final.

### 11.5 Segurança, operação e testes

- `FACE_ENABLED=false` mantém fingerprints operacionais sem dependências faciais.
- Quando habilitado, readiness exige face-service, pgvector e contrato ativo.
- Falhas faciais retornam Problem Details: `400`, `413`, `415`, `502` ou `503`.
- Testar face-only, fingerprint-only, ambos, rollback integral, múltiplas faces, contrato incompatível e busca top-1.
- Testes usam face-service fake e imagem PostgreSQL pgvector fixa; CI não baixa modelo.
