# Medição da biblioteca no Orange Pi

Branch perf/library-instrumentation a partir de f7d66981. Ensaios de 17/12/2026 em cópias do backup de 14/12. A imagem de apoio foi suwayomi-local:2531-custom-h2-20261216 com o JAR da branch sobreposto, 2 CPUs, 1.400 MiB, heap de 768 MiB, KCEF desligado, H2 migrado e sem APKs de extensões. O servidor de produção continuou ativo no mesmo host. Os resultados caracterizam a réplica.

## Como repetir

1. Compile com Java 21 e `./gradlew :server:shadowJar`. Em diretório privado descartável, copie de um backup offline o database.mv.db e o settings/migrations.xml correspondente. Use volumes independentes para cada servidor. Nunca abra o banco ativo. Para uma rodada com fontes instaladas inclua as mesmas extensões nas duas cópias.
2. Na imagem de Orange Pi substitua /opt/server.jar pelo JAR compilado, monte a cópia em /data e defina JAVA_HEAP=768m e WEBVIEW=false. Para o teste de API use rede desativada e a configuração abaixo. Mantenha DEBUG SQL desligado e restrinja acesso a logs e gravações JFR. A opção de rastreio precisa do HikariCP padrão. A aquisição inclui o custo de obter a conexão e eventual espera na fila.
3. Aguarde /health, pare normalmente para concluir migrações e reinicie. Execute a partir do host Linux com Docker, Python 3.10+, cgroups v2 e curl na imagem.

```sh
export JAVA_TOOL_OPTIONS="-Dsuwayomi.libraryProbe=true -Dsuwayomi.tachidesk.config.server.webUIEnabled=false -XX:StartFlightRecording=filename=/data/server.jfr,settings=profile,dumponexit=true,maxsize=64m"
# Passe JAVA_TOOL_OPTIONS ao criar a réplica.
python3 scripts/benchmark.py REPLICA --runs 50 > rodada.jsonl
docker logs REPLICA 2>&1 | python3 scripts/library_metrics.py
docker stop -t 45 REPLICA
jfr summary CAMINHO_DA_COPIA/server.jfr
jfr print --events jdk.ExecutionSample --stack-depth 1 CAMINHO_DA_COPIA/server.jfr
```

As operações vêm da WebUI-Pi 737f9d75, com os fragmentos expandidos. Compare apenas SHA-256 iguais. O cenário default abre a categoria padrão, index lê a associação com categorias, category usa a primeira categoria comum por ID e library remove o filtro de categoria. Use --category para fixar a escolha e --scenario para medir um caso após reinício. Apenas a primeira requisição após reinício é fria. changed informa quantas respostas diferiram da primeira na mesma série. A duração de curl inclui transferência em loopback e exclui docker exec. Os contadores de cgroup incluem processos auxiliares.

Para concorrência, inicie na réplica as mesmas filas de downloads e de atualização, com fontes controladas e arquivos locais separados. Verifique se permaneceram ativas pela rodada inteira. Use --load downloads, updates ou both para identificar cada execução. Essa opção apenas rotula a carga. Alterne a ordem das versões por pelo menos três rodadas antes de promover uma otimização.

Para a WebUI instale Playwright em ambiente separado e rode `python scripts/library_screen.py URL_DA_BIBLIOTECA --channel msedge --runs 3`. Use --assets DIRETORIO_BUILD para servir arquivos locais no mesmo domínio da API. O teste mede navegação até o primeiro cartão visível e clicável, sem clicar. A biblioteca precisa ter obras e a sessão deve ter acesso. O navegador bloqueia requisições a outros hosts.

## Resultados GraphQL

A e B têm instrumentação e projeções. B adiciona o carregamento conjunto de fontes e extensões. Uma rodada de 50 repetições aquecidas por cenário. Não houve variações nas respostas dentro de cada série. O ensaio de index em A sem order foi descartado para comparação. A repetição com ORDER coincidiu com outra carga.

| Operação | Obras | A mediana / p95 (ms) | B mediana / p95 (ms) |
|---|---:|---:|---:|
| Grade padrão | 466 | 1085 / 2485 | 1171 / 2651 |
| Categoria | 30 | 164 / 248 | 180 / 242 |
| Biblioteca | 506 | 877 / 1428 | 1038 / 1707 |
| Índice com ORDER | 506 | 59 / 685 (concorrente) | 88 / 113 |

Primeira grade 12.937 ms em A e 10.197 ms em B. O SourceDataLoader passou de 5.253 consultas para 153 em 153 lotes, com mediana de 446 para 290 ms. Sem APKs o custo das falhas de cache é maior. O resultado geral aquecido piorou nessa rodada. Repetir antes de implantar.

Em B as medianas dos lotes de contagens, último lido e primeiro não lido foram 738, 684 e 663 ms. A aquisição para o último publicado levou 275 ms de mediana. Os intervalos se sobrepõem. library_metrics.py calcula a união dos intervalos por requisição. A duração ativa exclui lacunas e trabalho fora dos carregadores. library_slow identifica execuções JDBC acima de 100 ms por lote e ordinal, sem texto SQL nem parâmetros. Fora dos lotes não há atribuição ao resolver.

CPU acumulada na janela completa A/B de 294/310 s, memória final de 738/642 MiB, swap zero nas extremidades. O dispositivo 259:0 registrou em B aproximadamente 6 MB de leitura e 33 MB de escrita. A gravação JFR de A registrou 45.641 amostras de alocação, 183 coletas e 10.318 amostras de execução. As funções mais frequentes no topo foram Value.compareToNotNullable (1.047), RowDataType.compareSearchRows (646) e CacheLongKeyLIRS.Segment.find (634) do H2.

## SQL e índices

Execute `java -cp CAMINHO_DO_JAR scripts/LibraryPlans.java COPIA_OFFLINE.mv.db` com JDK 21 e o JAR do servidor. O utilitário usa cópias temporárias, recria os índices de M0069 quando ausentes e desliga a reutilização de resultados. Verifica o catálogo de índices, incluindo M0061, M0067 e as restrições únicas. Cada candidato é testado isoladamente. Foram usadas cinco leituras de aquecimento e 21 medições, com 1 CPU e heap de 620 MiB. Os planos são consultas representativas, não reproduções integrais do SQL gerado. scanCount é o contador do H2 por acesso ao plano, não uma soma de linhas distintas.

| Candidato | Mediana µs antes/depois | scanCount antes/depois | Índice usado | Escrita e rollback ms antes/depois |
|---|---:|---|---|---:|
| Categoria por usuário e obra | 369/373 | 49/49 | UC_CATEGORYMANGA_UNIQUE → candidato | 85/28 |
| Inclusão na biblioteca | 1944/898 | 893/507 | FK_MANGAUSER_USER_ID → candidato | 518/252 |
| Título | 4007/2766 | 507+1012 iguais | MANGAUSER_USER_LIBRARY_MANGA e PK | 110/145 |
| Ordem de capítulo | 19607/13556 | 4+507 iguais | CHAPTER_MANGA_SOURCE_ORDER e PK | 333/148 |
| Estado do usuário | 95087/84100 | 25854+49627 iguais | IDX_CHAPTER_MANGA e único (chapter,user_id) | 199/128 |

As consultas de inclusão, título e ordem usam ORDER BY. O H2 não sinalizou index sorted. O arquivo permaneceu em 333.578.240 bytes em todos os casos. Espaço livre interno impede inferir o custo físico de cada índice pelo crescimento observado. Escritas são amostras únicas com rollback de até 500 linhas. Para categoria e estado foi usada reatribuição da mesma chave, insuficiente para estimar manutenção real. O único ganho com mudança de plano e redução de varredura foi de cerca de 1 ms na inclusão. Nenhuma migration foi criada.

O teste compareChapterCountWithJdbc alterna contagem Exposed e JDBC parametrizado em H2 de teste com 256 capítulos. Uma execução local registrou medianas de 431 e 211 µs. Esse microteste não justifica trocar o ORM. O caminho de agregação completa ainda precisa da mesma comparação na réplica.

## Primeira tela e limitações

No Edge headless no Windows, com o build local da WebUI-Pi e API da réplica por túnel SSH em rede interna, o primeiro cartão ficou clicável em 16.222, 5.727 e 4.193 ms. Contextos novos a cada rodada e a mesma JVM. Inclui o túnel e o custo das rotas do Playwright. A API rodou com webUIEnabled=false. Não houve acesso à rede externa da réplica. Os ensaios com downloads e atualizações reais continuam pendentes. A réplica não tinha extensões instaladas nem servidores de conteúdo controlados.

Os tempos de instrumentação incluem o custo dos proxies e do JFR. Repetir com a coleta desligada para medir esse custo. Os contadores JDBC do servidor exigem HikariCP ativo. Não publicar arquivos JFR, dados dos usuários nem logs completos.
