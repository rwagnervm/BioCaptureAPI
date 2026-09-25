# Plano de implementação do BioCaptureAPI

## Fase 0 - Validação dos requisitos

1. Revisar `specs/requirements.md` e resolver alterações contratuais antes de iniciar o código.
2. Tratar os requisitos aprovados como fonte de verdade para implementação, testes e README.

## Fase 1 - Fundação do projeto

1. Gerar no diretório atual um projeto Maven com Quarkus e Java 21, preservando `database.sql`, `requests.http` e a pasta `specs`.
2. Adicionar Maven Wrapper e fixar versões pelo BOM do Quarkus.
3. Adicionar extensões para Quarkus REST Jackson, multipart, Hibernate ORM Panache, JDBC PostgreSQL, Flyway, Bean Validation, OIDC, OpenAPI, Health e Micrometer.
4. Adicionar SourceAFIS 3.18.1 explicitamente.
5. Criar configurações tipadas para biometria, limites e autenticação.
6. Mapear conexão, credenciais e configurações OIDC exclusivamente para variáveis de ambiente.
7. Preparar perfis de desenvolvimento, teste e produção.

## Fase 2 - Schema e persistência

1. Levar o schema idempotente de `database.sql` para uma migração Flyway inicial sem remover o arquivo original.
2. Preservar `people.public_identifier VARCHAR(100) NOT NULL UNIQUE`; no PostgreSQL, essa restrição cria o índice único necessário para buscas.
3. Garantir que `people.name` seja anulável em bancos novos.
4. Adicionar migração para bancos existentes:

```sql
ALTER TABLE people ALTER COLUMN name DROP NOT NULL;
```

5. Configurar baseline do Flyway para o banco local que já possui tabelas.
6. Configurar Hibernate em modo `validate`.
7. Mapear `Person`, `FingerprintPosition`, `Fingerprint` e a chave composta `(person_id, position_id)`.
8. Implementar repositórios sem criar índice redundante para `public_identifier`.
9. Garantir atualização de `updated_at` nos upserts.

## Fase 3 - Núcleo biométrico

1. Implementar um decoder único para base64 e multipart.
2. Detectar PNG e WSQ por magic bytes.
3. Validar o conteúdo com o decoder da SourceAFIS.
4. Aplicar limites de tamanho, dimensões e pixels antes da extração do template.
5. Criar `FingerprintImage` com DPI configurável e extrair `FingerprintTemplate`.
6. Serializar templates com `toByteArray()`.
7. Implementar comparação 1:1 com score bruto.
8. Mapear falhas biométricas para erros de domínio sem vazar detalhes internos.

## Fase 4 - Cache de templates

1. Implementar registro imutável de candidato contendo identificador, nome anulável, posição e template.
2. Carregar exatamente uma entrada para cada registro de `fingerprints` na inicialização.
3. Consultar por projeção somente pessoa, identificador, nome, posição e `template_bytes`.
4. Desserializar `template_bytes` válidos sem carregar `image_bytes` no caminho normal.
5. Buscar `image_bytes` sob demanda, recriar templates nulos ou incompatíveis e atualizar o banco.
6. Interromper a inicialização se qualquer registro não puder ser representado no cache.
7. Publicar o cache completo como snapshot imutável por referência atômica.
8. Após commit de cadastro, substituir atomicamente os candidatos afetados no snapshot.
9. Expor estado de carregamento e tamanho do cache em health e métricas, sem dados pessoais.

## Fase 5 - POST /register

1. Criar DTOs e validações para `identifier`, `name` opcional e 1 a 10 fingerprints.
2. Normalizar `identifier` conforme decisão de contrato, sem modificar silenciosamente seu conteúdo significativo.
3. Converter `name` nulo, vazio ou composto apenas por espaços em ausência de valor.
4. Validar unicidade das posições no payload.
5. Localizar a pessoa pelo índice único de `public_identifier`.
6. Na criação, permitir `name = NULL`.
7. Na atualização, alterar o nome somente quando houver valor preenchido.
8. Inserir ou substituir somente as posições enviadas e preservar as demais.
9. Persistir pessoa, imagens e templates em uma única transação.
10. Atualizar o cache somente depois do commit.
11. Retornar `201` para criação e `200` para atualização, sem biometria na resposta.
12. Tratar corrida de cadastros com o mesmo identificador por meio da restrição única e resposta determinística.

## Fase 6 - POST /compare

1. Implementar adaptadores JSON e multipart para o mesmo caso de uso.
2. Decodificar, validar e extrair os dois templates.
3. Construir o matcher da probe uma única vez.
4. Retornar somente `{ "score": <double> }`.

## Fase 7 - POST /search

1. Implementar adaptadores JSON e multipart para o mesmo caso de uso.
2. Extrair o template da probe e construir um único `FingerprintMatcher`.
3. Comparar sequencialmente com todos os candidatos do snapshot inicial desta requisição.
4. Manter apenas candidatos com `score >= MATCH_THRESHOLD`.
5. Mapear cada fingerprint aprovada para `identifier`, `name`, `position` e `score`.
6. Permitir múltiplos itens da mesma pessoa quando posições diferentes atingirem o limiar.
7. Ordenar por score decrescente, depois identifier crescente e position crescente.
8. Retornar `{ "matches": [] }` quando não houver candidatos aprovados ou o cache estiver vazio.
9. Não aplicar limite implícito, paginação ou agrupamento por pessoa nesta versão.
10. Medir latência e quantidade de candidatos para orientar futura paralelização ou paginação.

## Fase 8 - Segurança, erros e observabilidade

1. Implementar política HTTP condicional por `AUTH_ENABLED`.
2. Permitir acesso anônimo quando desativada.
3. Exigir JWT OIDC válido nas três APIs quando ativada.
4. Desabilitar a conexão OIDC no modo anônimo.
5. Implementar Problem Details e mapeamento consistente de status HTTP.
6. Adicionar ID de correlação e logs sanitizados.
7. Adicionar OpenAPI, Swagger UI de desenvolvimento, health/readiness e métricas.

## Fase 9 - Testes

1. Adicionar fixtures PNG e WSQ pequenas, públicas ou sintéticas e sem dados pessoais.
2. Testar detecção de formato, limites, base64 e extração de template.
3. Testar score de imagens iguais e diferentes.
4. Testar registro com e sem nome.
5. Testar que nome ausente ou vazio preserva o valor existente.
6. Testar que nome preenchido atualiza o valor existente.
7. Testar criação com nome nulo no PostgreSQL.
8. Testar identificador duplicado, concorrência e uso da restrição única.
9. Testar cadastro de 1 e 10 fingerprints, posições duplicadas, upsert parcial e rollback.
10. Testar cache vazio, recarga e reconstrução de template.
11. Testar busca sem match, com um match e com vários matches.
12. Testar múltiplas posições da mesma pessoa na resposta.
13. Testar ordenação decrescente e desempate determinístico.
14. Testar JSON e multipart em todos os endpoints aplicáveis.
15. Testar autenticação ligada e desligada.
16. Executar primeiro suítes focadas e depois `./mvnw verify`.

## Fase 10 - Documentação e validação final

1. Reorganizar `requests.http` com variáveis e casos JSON/multipart, evitando duplicação de grandes base64 quando fixtures puderem ser referenciadas.
2. Escrever `README.md` após validação dos requisitos e implementação.
3. Documentar arquitetura, contratos, posições, variáveis, migrações, cache, OIDC, execução, testes, observabilidade, segurança e limitações.
4. Incluir `.env.example` apenas com placeholders e ignorar arquivos reais de segredo.
5. Executar a aplicação contra o PostgreSQL local.
6. Validar os casos de `requests.http`, Swagger, health e métricas.
7. Reiniciar a aplicação e validar recarga do cache.
8. Validar os modos `AUTH_ENABLED=false` e `AUTH_ENABLED=true`.
9. Confirmar que logs, erros, métricas e OpenAPI não expõem biometria ou dados sensíveis.

## Critérios de conclusão

- `./mvnw verify` passa integralmente.
- Migrações funcionam em banco vazio e em banco existente com `name NOT NULL`.
- `public_identifier` permanece único e coberto por índice único.
- Cadastro sem nome funciona e não apaga nome existente.
- Busca retorna todas as fingerprints acima do limiar na ordem especificada.
- Cache permanece consistente após cadastro e reinício.
- Os dois modos de autenticação estão cobertos por testes.
- README e `requests.http` refletem os contratos implementados.

## Fase 11 - Fundação e consistência

1. Atualizar o cache de fingerprints com evento transacional `AFTER_SUCCESS`.
2. Retornar `503` se o cache não estiver pronto.
3. Validar multipart antes de `readAllBytes`.
4. Desabilitar baseline automático do Flyway em produção.
5. Padronizar Problem Details/correlação e limitar concorrência biométrica antes de produção.

## Fase 12 - Serviço InsightFace

1. Criar `face-service/` FastAPI com engine InsightFace/ONNX Runtime stateless.
2. Carregar modelo offline, validar SHA-256 e falhar readiness em contrato incompatível.
3. Implementar `/v1/embeddings` e `/health`, exatamente uma face, embedding L2 512-D.
4. Proteger por API key e nunca registrar imagem/embedding.
5. Testar com engine fake sem baixar modelo.

## Fase 13 - pgvector e tabelas separadas

1. Provisionar pgvector administrativamente.
2. Aplicar V3 opcional com `faces`, `face_model_contracts` e `face_embeddings`.
3. Manter imagens fora da tabela vetorial e contratos versionados.
4. Usar busca exata por contrato ativo inicialmente; criar HNSW somente após benchmark.
5. Configurar Dev Services/Testcontainers com `pgvector/pgvector`.

## Fase 14 - Register e searchFace

1. Permitir fingerprints opcionais e uma face opcional, exigindo alguma biometria.
2. Processar face antes da transação e persistir face+embedding atomicamente.
3. Implementar `/searchFace` JSON/multipart, top-1 por cosseno e re-score exato em Java.
4. Proteger `/searchFace` por OIDC e feature flag.
5. Testar rollback, contrato ativo, score, limiar e ausência de regressão de fingerprints.

## Melhorias condicionadas a métricas

- `limit/topN` em `/search` de fingerprints.
- HNSW e parâmetros de recall.
- Outbox para cache em múltiplas instâncias.
- Separação futura de amostras/templates de fingerprints.
- Object storage criptografado quando BYTEA/backup/vacuum justificarem.
