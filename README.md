# Testes de carga versionados com Gatling

Uma API de histórico de pedidos com testes de carga que moram no mesmo
repositório do código: simulações Gatling em Java, executadas pelo Gradle, com
cenários de carga constante, degraus e pico, thresholds que reprovam a execução
e um relatório que dá para comparar entre execuções.

O objetivo não é só "rodar Gatling". É usar os testes para medir uma otimização
real: o endpoint de histórico foi entregue com dois problemas comuns — chave
estrangeira sem índice e N+1 nos itens — e cada correção foi medida com os
mesmos cenários, sobre os mesmos dados.

## Tecnologias

- **Java 21** e **Spring Boot 3.5** (Web, Data JPA, Validation, Actuator)
- **PostgreSQL 16** com **Flyway** (schema e massa de carga)
- **Gatling 3.14** (DSL Java, plugin Gradle) para as simulações
- **Jackson** na ferramenta de resumo e comparação de relatórios
- **JUnit 5**, **AssertJ** e **Testcontainers** nos testes
- **Docker Compose** para o banco local

## A API

| Método | Rota | O que faz |
|---|---|---|
| `GET` | `/api/customers/{id}/orders?page=&size=` | Página do histórico, mais recentes primeiro, com itens |
| `GET` | `/api/orders/{id}` | Um pedido |
| `POST` | `/api/orders` | Cria pedido; o total é calculado no servidor |

```bash
curl -s "localhost:8080/api/customers/42/orders?size=2"
```

```bash
curl -s -X POST localhost:8080/api/orders -H 'Content-Type: application/json' \
  -d '{"customerId":42,"items":[{"sku":"BOOK-1","quantity":2,"unitPriceCents":4990}]}'
```

## Massa de carga

O perfil `loadtest` acrescenta uma migração repetível que gera **2.000
clientes, 400 mil pedidos e 1,2 milhão de itens** com `setseed`: toda execução
gera exatamente as mesmas linhas, então duas versões da aplicação são medidas
sobre os mesmos dados. Os pedidos são inseridos em ordem aleatória de cliente,
como chegam em produção — os pedidos de um cliente ficam espalhados pela tabela.

O feeder do Gatling também é semeado: os clientes são sorteados sobre a faixa
inteira (sempre o mesmo id mediria o cache, não a consulta), mas a sequência é a
mesma em toda execução.

## Os cenários

| Simulação | Modelo | Para quê |
|---|---|---|
| `LoadSimulation` | aberto, taxa fixa | Carga de regime, 90% leitura e 10% escrita, com os thresholds |
| `StairSimulation` | aberto, degraus | Achar o joelho: cada degrau vira uma linha do relatório |
| `SpikeSimulation` | aberto, pico | Base, pico acima da capacidade, base de novo: a recuperação |
| `ClosedModelSimulation` | fechado, usuários fixos | Comparar com o modelo aberto |

Tudo que muda entre execuções vem de `-Pload.*`, repassado pelo build ao
processo do Gatling:

```bash
docker compose up -d
java -jar build/libs/load-testing-orders-1.0.0.jar --spring.profiles.active=loadtest
./gradlew gatlingRun --simulation=simulations.LoadSimulation -Pload.rate=100 -Pload.duration=60
./gradlew gatlingRun --simulation=simulations.StairSimulation -Pload.stairStart=500 -Pload.stairStep=500
```

Algumas decisões que valem para todos:

- **Modelo aberto.** Com usuários fixos, um servidor lento recebe menos
  requisições e a latência parece boa. Com taxa de chegada fixa, a fila aparece.
- **Requisições nomeadas por fase.** O relatório do Gatling dá um conjunto de
  percentis por nome de requisição. Nomeando cada requisição pelo degrau
  (`history @ 1500 rps`) ou pela fase (`history 3 after`), o joelho e a
  recuperação saem direto da tabela, numa execução só.
- **Aquecimento separado.** Os primeiros 10 s de cada execução se chamam
  `warm-up` e ficam fora das assertions e do gate. Não é só o servidor que
  está frio: o gerador de carga é uma JVM nova a cada execução.
- **Conexões compartilhadas** (`shareConnections`): os clientes dessa API são
  serviços com pool, não navegadores. Sem isso cada usuário virtual abre sua
  conexão e o teste mede handshake.

## Thresholds que reprovam

`LoadSimulation` declara assertions sobre as requisições nomeadas (p95 e p99 da
leitura, p95 da escrita e taxa de erro). Assertion falhou, o Gatling sai com
código diferente de zero e `gatlingRun` derruba o build.

Não há assertion de vazão: no modelo aberto a taxa é fixa, e um serviço que não
acompanha aparece como fila crescendo — que os percentis já pegam.

As simulações ficam fora do `./gradlew build`, que não sobe aplicação nem
banco com 400 mil pedidos. Compilam no build; rodam no passo de carga.

## Relatório comparável e gate relativo

O relatório HTML do Gatling open source não traz mais um arquivo de
estatísticas legível por máquina. A tarefa `gatlingSummary` extrai a tabela de
estatísticas para um JSON com formato próprio, que pode ser versionado como
linha de base — se o HTML do Gatling mudar, quebra o extrator uma vez, não
todas as bases guardadas.

`gatlingCompare` compara a execução mais recente com a base em
`load-baselines/` e reprova quando o p95 de alguma requisição piorou **mais que
20% e mais que 5 ms** (o piso absoluto evita que 2 → 3 ms, +50%, reprove por
ruído), ou quando há mais erros que na base.

```bash
./gradlew gatlingSummary -Pload.simulation=LoadSimulation -Pload.summary=load-baselines/loadsimulation.json
./gradlew gatlingCompare -Pload.baseline=load-baselines/loadsimulation.json -Pload.maxRegressionPct=20
```

Threshold absoluto diz "este serviço, nesta máquina, nesta taxa". A comparação
contra a base é o que pega regressão sem conhecer a máquina — os números abaixo
mostram um caso em que só ela pega.

## A otimização, em três versões

| Versão | O que mudou |
|---|---|
| 1. entregue | `orders.customer_id` sem índice (o PostgreSQL não indexa chave estrangeira sozinho) e itens carregados um pedido por vez |
| 2. + índice | `(customer_id, created_at DESC, id DESC)`: cobre o filtro, a ordenação e o `count` que o `Page` exige |
| 3. + batch fetch | `default_batch_fetch_size: 100`: os itens da página vêm numa consulta só |

O N+1 foi resolvido com batch fetch, não com `JOIN FETCH`: fetch join de
coleção junto com paginação faz o Hibernate trazer todas as linhas e paginar em
memória. Dois testes guardam as correções além do resultado: um confere com
`EXPLAIN` que a consulta usa o índice (e reprova sem ele), outro conta os
comandos SQL de uma página pelas estatísticas do Hibernate — 4, seja a página
de 5 ou de 25 pedidos (antes, 8 e 28).

## Resultados

**Setup:** uma única sessão, jar empacotado rodando em JDK 21 (Corretto
21.0.5), PostgreSQL 16 no Docker, 12 CPUs, gerador de carga (Gatling no JDK 17,
via Gradle sem daemon) na mesma máquina. Banco recriado e massa regerada antes
de cada versão; aquecimento descartado. Por ter gerador e aplicação na mesma
máquina, os números servem para comparar as versões entre si, não como
capacidade absoluta.

### Carga constante — 100 req/s, 60 s, 90% leitura

| Versão | histórico p50 | p95 | p99 | threshold (p95 < 50, p99 < 150) |
|---|---|---|---|---|
| 1. entregue | 91 ms | 167 ms | 222 ms | **reprova** |
| 2. + índice | 12 ms | 23 ms | 24 ms | aprova |
| 3. + batch fetch | 7 ms | 9 ms | 10 ms | aprova |

### Degraus — onde a latência descola (p95 do histórico)

| Taxa | 1. entregue | Taxa | 2. + índice | 3. + batch fetch |
|---|---|---|---|---|
| 50 req/s | 59 ms | 500 req/s | 4 ms | 3 ms |
| 75 req/s | 80 ms | 1.000 req/s | 5 ms | 2 ms |
| 100 req/s | 264 ms | 1.500 req/s | 25 ms | 2 ms |
| 125 req/s | 5,2 s | 2.000 req/s | 6,0 s, 816 erros | 2 ms |
| 150 req/s | 11,3 s | 2.500 req/s | 30 s, 63% erros | 2 ms |
| | | 3.000 req/s | | 70 ms |
| | | 4.000 req/s | | 2,5 s, 2.410 erros |

O índice move o joelho de ~100 para ~1.500 req/s; tirar o N+1 leva para
~2.500–3.000 req/s, já com o gerador de carga disputando CPU na mesma máquina.
Acima do joelho a latência não sobe aos poucos: a fila cresce até os timeouts.

### Pico — base de 50 req/s, 300 req/s por 10 s, base de novo

| Fase | 1. entregue p50 / p95 | 3. + batch fetch p50 / p95 |
|---|---|---|
| antes | 36 / 63 ms | 8 / 9 ms |
| pico | 9,7 / 18,5 s | 3 / 8 ms |
| depois (30 s) | **14,2 / 20,8 s** | 7 / 8 ms |

Na versão entregue, o pior momento é *depois* do pico: a fila acumulada no pool
de conexões continua sendo drenada, e os 30 s seguintes inteiros ficam piores
que o próprio pico.

### Modelo fechado x aberto, versão entregue

| Modelo | Vazão | p50 | p95 | Erros |
|---|---|---|---|---|
| fechado, 10 usuários | 97 req/s | 96 ms | 131 ms | 0 |
| fechado, 50 usuários | 98 req/s | 496 ms | 560 ms | 0 |
| aberto, 125 req/s | — | 1,6 s | 5,2 s | 0 |

O modelo fechado nunca mostra a fila: com mais usuários, a vazão fica parada em
~98 req/s e a latência só cresce o que a Lei de Little manda (50 / 98 ≈ 0,5 s).
O servidor parece estável. Com taxa de chegada fixa, 25% acima disso, ele
desaba.

### JVM fria

A primeira execução contra uma JVM recém-iniciada, a 100 req/s sem
aquecimento, reprovou o threshold nas três versões:

| Versão | p99 frio | p99 aquecido |
|---|---|---|
| 1. entregue | 6,6 s | 222 ms |
| 2. + índice | 939 ms | 24 ms |
| 3. + batch fetch | 797 ms | 10 ms |

### Gate relativo contra a base da versão 3

| Execução comparada | p95 do histórico | Threshold absoluto | Gate (> 20% e > 5 ms) |
|---|---|---|---|
| versão 1 | 9 → 167 ms (+1756%) | reprova | reprova |
| versão 2 | 9 → 23 ms (+156%) | **aprova** | **reprova** |
| versão 3, segunda execução | 9 → 8 ms (−11%) | aprova | aprova |

Voltar para a versão 2 é desfazer o batch fetch — uma regressão de 2,5x que o
threshold absoluto de 50 ms deixa passar. A segunda execução da versão 3 mostra
o ruído entre execuções idênticas: 1 ms no p95.

## Como rodar

```bash
export DOCKER_HOST=unix:///var/run/docker.sock   # se o contexto padrão do Docker não responder
docker compose up -d
./gradlew clean build
java -jar build/libs/load-testing-orders-1.0.0.jar --spring.profiles.active=loadtest
./gradlew gatlingRun --simulation=simulations.LoadSimulation
./gradlew gatlingCompare
```

A primeira subida no perfil `loadtest` gera a massa (cerca de 1 minuto). Os
relatórios HTML ficam em `build/reports/gatling/`.

## Testes

21 testes: 12 de integração com PostgreSQL real via Testcontainers (API,
validação, plano da consulta com `EXPLAIN`, contagem de comandos SQL contra
N+1) e 9 unitários da ferramenta de relatório (extração da tabela de um
relatório real do Gatling, números com separador de milhar, formato alterado
falhando alto, regras do gate, aquecimento fora do gate).
