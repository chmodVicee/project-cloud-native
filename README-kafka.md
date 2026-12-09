# Kafka en Pedidos360 — productor/consumidor, pipeline de eventos y tuning

Microservicio `ms-pedidos360-kafka` y plataforma Kafka (`docker-compose.kafka.yml`):

| Guía | Qué agrega |
| --- | --- |
| **3.2.1** Productor/consumidor | Endpoint REST que publica texto en `tutorial-particiones` y un `@KafkaListener` que muestra partición, offset y key. Scripts de carga `send-many`. |
| **3.2.2** Pipeline end-to-end | Pipeline con **Kafka Streams**: pedidos → filtro → enriquecimiento (USD) → detección de pedidos sospechosos → alertas, y total gastado por usuario en tiempo real. |
| **3.3.2** Tuning y pruebas de carga | Productor de alto rendimiento (`batch.size`, `linger.ms`, `snappy`), retención por topic, generador de carga y consumidor lento para provocar y resolver **consumer lag**. |

> Kafka complementa la arquitectura sin tocar RabbitMQ / Pub-Sub (`README-rabbitmq.md`):
> `orders` sigue igual y el cluster Kafka es independiente.

---

## Índice

- [Arquitectura](#arquitectura)
- [Cluster de 3 brokers y topics](#cluster-de-3-brokers-y-topics)
- [Cómo levantar el entorno](#cómo-levantar-el-entorno)
- [Guía 3.2.1: productor y consumidor](#guía-321-productor-y-consumidor)
- [Guía 3.2.2: pipeline de pedidos](#guía-322-pipeline-de-pedidos)
- [Guía 3.3.2: tuning y pruebas de carga](#guía-332-tuning-y-pruebas-de-carga)
- [Administración de topics (CRUD)](#administración-de-topics-crud)
- [Administración de consumer groups](#administración-de-consumer-groups)
- [Manejo de errores](#manejo-de-errores)
- [Demo de la presentación](#demo-de-la-presentación)
- [Comandos útiles](#comandos-útiles)
- [Problemas comunes](#problemas-comunes)
- [Estructura del microservicio](#estructura-del-microservicio)

---

## Arquitectura

```
                       ┌────────────── ms-pedidos360-kafka (:8888) ───────────────┐
POST /api/kafka/pedidos│ PedidoEventoProducer ──► pedidos-eventos                 │
                       │                              │                           │
                       │   Kafka Streams (pedidos360-pipeline)                    │
                       │     filtro ─► enriquecer ─┬─► detectar ─► pedidos-alertas ──► AlertaPedidoConsumer
                       │                           └─► total     ─► pedidos-totales-usuario
                       │                                                          │
GET /api/kafka/carga/  │ CargaPedidosProducer ──► pedidos-carga ──► CargaPedidosConsumer (lento)
         start         │                                                          │
GET|POST /api/kafka/send KafkaMessageProducer ──► tutorial-particiones ──► KafkaMessageConsumer
                       └──────────────────────────────────────────────────────────┘
                                  ▲ cluster: kafka-1, kafka-2, kafka-3 + ZooKeeper x3
```

| Elemento | Valor |
| --- | --- |
| Puerto de la app | `8888` |
| Kafka desde el host | `localhost:9092`, `localhost:9093`, `localhost:9094` |
| Kafka entre contenedores | `kafka-1:29092`, `kafka-2:29092`, `kafka-3:29092` |
| Kafka UI | `http://localhost:8086` (el 8080 lo usa el BFF) |
| ZooKeeper (ensemble de 3) | `localhost:2181`, `localhost:2182`, `localhost:2183` |

---

## Cluster de 3 brokers y topics

`docker-compose.kafka.yml` levanta 3 brokers. Con 3 réplicas por partición y
`min.insync.replicas=2`, un productor con `acks=all` sigue escribiendo aunque caiga
un broker, y no se pierde lo confirmado.

Los topics los crea el microservicio al arrancar (`config/TopicsConfig.java`), con
la configuración ajustada a cada flujo:

| Topic | Particiones | Réplicas | Cleanup | Retención | Uso |
| --- | --- | --- | --- | --- | --- |
| `pedidos-eventos` | 3 | 3 | delete | 7 días | Entrada del pipeline (se puede reprocesar) |
| `pedidos-alertas` | 3 | 3 | delete | 30 días | Alertas de pedidos sospechosos (auditoría) |
| `pedidos-totales-usuario` | 3 | 3 | **compact** | último valor por usuario | Total acumulado por usuario |
| `pedidos-carga` | 3 | 3 | delete | **5 min o 50MB por partición**, segmentos de 1MB | Prueba de carga (guía 3.3.2) |
| `tutorial-particiones` | 3 | 3 | delete | default (7 días) | Actividad 3.2.1 (auto-creado) |

Kafka Streams crea además sus topics internos (`pedidos360-pipeline-totales-por-usuario-changelog`),
también con replication factor 3 (`spring.kafka.streams.replication-factor`).

Consumer groups:

| Grupo | Topic | Rol |
| --- | --- | --- |
| `pedidos360-pipeline` | `pedidos-eventos` | Kafka Streams (application-id) |
| `notificaciones-alertas-group` | `pedidos-alertas` | Notifica alertas al admin |
| `analitica-pedidos-group` | `pedidos-carga` | Consumidor lento de la prueba de carga |
| `mi-grupo-educativo` | `tutorial-particiones` | Consumidor de la actividad 3.2.1 |

Como cada flujo usa un grupo distinto, todos reciben sus mensajes de forma
independiente; dentro de un grupo, las 3 particiones se reparten entre sus consumidores.

---

## Cómo levantar el entorno

Requisitos: Java 21, Docker + Docker Compose (v2.20 o superior, por `include`).

**Solo la plataforma Kafka** (desde la raíz del repo):

```bash
docker compose -f docker-compose.kafka.yml up -d --build
docker compose -f docker-compose.kafka.yml ps     # los 3 brokers deben quedar "healthy"
```

**Todo Pedidos360**: `docker-compose up --build` (el compose principal incluye
`docker-compose.kafka.yml`).

**El microservicio fuera de Docker** (con los brokers ya arriba):

```bash
docker compose -f docker-compose.kafka.yml up -d zookeeper-1 zookeeper-2 zookeeper-3 kafka-1 kafka-2 kafka-3 kafka-ui
cd ms-pedidos360-kafka
cp .env-example .env
./mvnw spring-boot:run
```

**En la nube (EC2):** ver [deploy/aws-ec2/README.md](deploy/aws-ec2/README.md).

---

## Guía 3.2.1: productor y consumidor

| Método | Ruta | Parámetros | Descripción |
| --- | --- | --- | --- |
| `POST` / `GET` | `/api/kafka/send` | `message` (obligatorio), `key` (opcional) | Publica un mensaje de texto en `tutorial-particiones`. |

```bash
curl -X POST "http://localhost:8888/api/kafka/send?message=hola&key=orden-1"
docker logs -f ms-pedidos360-kafka | grep "MENSAJE RECIBIDO"
```

La `key` define la partición (hash `murmur2`): la misma key siempre cae en la misma
partición. Sin key, Kafka reparte por round-robin.

### Scripts de carga (`ms-pedidos360-kafka/send-many.*`)

Reenvían N peticiones al endpoint con keys rotativas y muestran total, OK, fallidos,
tiempo y msg/s.

```bash
cd ms-pedidos360-kafka
./send-many.sh 1000 20                    # Linux/macOS/Git Bash: 1000 mensajes, 20 en paralelo
.\send-many.ps1 -Count 1000 -Parallel 20  # PowerShell 7+
```

Variables (bash) / parámetros (PowerShell): `URL`/`-Url`, `COUNT`/`-Count`,
`PARALLEL`/`-Parallel`, `KEY_POOL`/`-KeyPool`, `KEY_PREFIX`/`-KeyPrefix`,
`MSG_PREFIX`/`-MsgPrefix`, `METHOD`/`-Method`, `TIMEOUT`/`-Timeout`, `DELAY`, `VERBOSE`/`-VerboseOut`.

---

## Guía 3.2.2: pipeline de pedidos

Adaptación del pipeline bancario de la guía a pedidos de Pedidos360
(`pipeline/PedidosPipelineTopology.java`; las reglas están en
`service/PedidoAnalisisService.java`):

| Paso de la guía | En Pedidos360 |
| --- | --- |
| Entrada: transacción cruda | `PedidoEvento` (JSON) en `pedidos-eventos`, key = usuario |
| Filtro: ignorar montos < $10 | Ignorar pedidos < **$1.000 CLP** (o con datos incompletos) |
| Enriquecimiento: convertir a USD | Agrega `montoUsd` (1 USD = 950 CLP, simulado) |
| Detección: > $10.000 → sospechosa | > **$200.000** → alerta `MEDIA`; > **$500.000** → alerta `ALTA` |
| Agregación: total por usuario | `TotalUsuario` (total + cantidad) en `pedidos-totales-usuario` |
| Salida: topic de alertas | `AlertaPedido` (JSON) en `pedidos-alertas` → `AlertaPedidoConsumer` |

Los umbrales están en `application.yaml` (`pedidos.reglas.*`).

**Endpoint:** `POST /api/kafka/pedidos`. Valida el body (400 si falta un campo o el
monto no es positivo), espera la confirmación del broker y responde en qué partición
y offset quedó el pedido.

```bash
# Pedido normal: se procesa y suma al total, sin alerta
curl -X POST http://localhost:8888/api/kafka/pedidos -H "Content-Type: application/json" \
  -d '{"pedidoId":"P-1001","usuario":"juan","monto":45000,"canal":"web"}'

# Pedido sospechoso: genera alerta ALTA
curl -X POST http://localhost:8888/api/kafka/pedidos -H "Content-Type: application/json" \
  -d '{"pedidoId":"P-1002","usuario":"juan","monto":750000,"canal":"app"}'

# Pedido bajo el mínimo: el filtro lo descarta (no hay log de procesamiento)
curl -X POST http://localhost:8888/api/kafka/pedidos -H "Content-Type: application/json" \
  -d '{"pedidoId":"P-1003","usuario":"juan","monto":500,"canal":"tienda"}'
```

En PowerShell:

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:8888/api/kafka/pedidos -ContentType "application/json" `
  -Body '{"pedidoId":"P-1002","usuario":"juan","monto":750000,"canal":"app"}'
```

Log esperado (`docker logs -f ms-pedidos360-kafka`):

```
PEDIDO PUBLICADO | topic=pedidos-eventos | particion=1 | offset=3 | pedido=P-1002 | usuario=juan
PEDIDO PROCESADO | pedido=P-1002 | usuario=juan | monto=750000 CLP (789.47 USD)
ALERTA GENERADA | severidad=ALTA | pedido=P-1002 | Pedido inusualmente alto en canal app
TOTAL ACUMULADO | usuario=juan | total=795000 CLP | pedidos=2
ALERTA RECIBIDA | particion=1 | offset=0 | pedido=P-1002
NOTIFICACION ADMIN | severidad=ALTA | pedido=P-1002 | usuario=juan | monto=750000 CLP | ...
```

En Kafka UI → *Topics* → `pedidos-alertas` → *Messages*:

```json
{"pedidoId":"P-1002","usuario":"juan","monto":750000,"motivo":"Pedido inusualmente alto en canal app","severidad":"ALTA","timestamp":1764525600000}
```

---

## Guía 3.3.2: tuning y pruebas de carga

### Tuning del productor (`application.yaml`, `spring.kafka.producer`)

| Parámetro | Default | Valor | Efecto |
| --- | --- | --- | --- |
| `batch.size` | 16 KB | **32 KB** | Menos peticiones de red, mayor throughput |
| `linger.ms` | 0 ms | **20 ms** | Pequeña latencia extra, pero los batches se llenan mejor |
| `compression.type` | none | **snappy** | Menos bytes en red y disco con poco costo de CPU |
| `acks` | all | **all** + idempotencia | Confirmación de las réplicas en sincronía, sin duplicados |

### Tuning de la retención (topic `pedidos-carga`)

La guía configura la retención en el broker (afecta a **todos** los topics). Aquí se
aplica solo al topic de carga, para no borrar pedidos ni alertas:

| Parámetro | Default | Valor | Efecto |
| --- | --- | --- | --- |
| `retention.ms` | 7 días | **5 min** | Kafka borra los mensajes viejos aunque nadie los haya leído |
| `retention.bytes` | -1 (infinito) | **50 MB** por partición | Protege el disco ante ráfagas |
| `segment.bytes` | 1 GB | **1 MB** | Solo se borran segmentos cerrados: con 1GB la retención no se vería |
| `log.retention.check.interval.ms` (broker) | 5 min | **1 min** | Revisa más seguido qué borrar |

### Prueba de carga y consumer lag

```bash
curl "http://localhost:8888/api/kafka/carga/start?count=100000"
# Carga completada: 100000 mensajes enviados en 1800 ms. Throughput: 55555.56 msg/sec
```

El productor envía miles de mensajes por segundo; `CargaPedidosConsumer` procesa
como máximo 100 por segundo (10ms por mensaje). En Kafka UI → *Consumers* →
`analitica-pedidos-group` la columna **Lag** sube (ej. 95.000) y baja lentamente.

**Resolver el lag:** el topic tiene 3 particiones, así que hasta 3 consumidores del
mismo grupo se reparten la carga. Subir la concurrencia y reiniciar:

```bash
CARGA_CONCURRENCIA=3 docker compose -f docker-compose.kafka.yml up -d ms-pedidos360-kafka
```

En Kafka UI el grupo pasa a tener 3 miembros (uno por partición) y el lag baja unas
3 veces más rápido.

**Probar la retención:** enviar una carga grande (`count=500000`), esperar ~5 minutos
y ver en *Topics* → `pedidos-carga` que el tamaño baja y los offsets iniciales avanzan.

---

## Administración de topics (CRUD)

El mismo `ms-pedidos360-kafka` expone un CRUD de topics y su configuración usando
`AdminClient` (sin microservicio adicional). Reutiliza la configuración de
`KafkaAdmin` (`spring.kafka.*`), así que apunta al mismo cluster que los
productores, consumidores y Kafka Streams.

| Método | Ruta | Qué hace |
| --- | --- | --- |
| `GET` | `/api/kafka/topics` | Lista topics con particiones y replication factor. `?includeInternal=true` incluye los internos (`__consumer_offsets`, changelog de Streams). |
| `GET` | `/api/kafka/topics/{name}` | Detalle: líder, réplicas e ISR por partición y configuraciones propias del topic. |
| `POST` | `/api/kafka/topics` | Crea un topic con particiones, réplicas y configuración inicial. Responde `201`. |
| `PATCH` | `/api/kafka/topics/{name}` | Aumenta particiones y/o modifica configuraciones de forma incremental. |
| `DELETE` | `/api/kafka/topics/{name}` | Elimina el topic. Responde `204`. |

### Crear un topic

```bash
curl -X POST http://localhost:8888/api/kafka/topics \
  -H 'Content-Type: application/json' \
  -d '{
        "name": "demo-admin",
        "partitions": 3,
        "replicationFactor": 3,
        "configs": {
          "retention.ms": "3600000",
          "cleanup.policy": "delete",
          "min.insync.replicas": "2"
        }
      }'
```

### Consultar y listar

```bash
curl http://localhost:8888/api/kafka/topics
curl http://localhost:8888/api/kafka/topics/demo-admin
```

El detalle devuelve solo las configuraciones que **no** usan el valor por defecto
del broker, para que la respuesta sea legible:

```json
{
  "name": "demo-admin",
  "internal": false,
  "partitions": [
    { "partition": 0, "leader": 1, "replicas": [1, 2, 3], "isr": [1, 2, 3] },
    { "partition": 1, "leader": 2, "replicas": [2, 3, 1], "isr": [2, 3, 1] },
    { "partition": 2, "leader": 3, "replicas": [3, 1, 2], "isr": [3, 1, 2] }
  ],
  "configs": {
    "cleanup.policy": "delete",
    "min.insync.replicas": "2",
    "retention.ms": "3600000"
  }
}
```

### Modificar particiones y configuración

```bash
# Subir de 3 a 6 particiones y cambiar la retención (no toca las demás configs)
curl -X PATCH http://localhost:8888/api/kafka/topics/demo-admin \
  -H 'Content-Type: application/json' \
  -d '{"partitions": 6, "configs": {"retention.ms": "7200000"}}'

# Restablecer una configuración al valor por defecto del broker (valor null o "")
curl -X PATCH http://localhost:8888/api/kafka/topics/demo-admin \
  -H 'Content-Type: application/json' \
  -d '{"configs": {"retention.ms": null}}'
```

Reglas de la operación:

- Las particiones **solo pueden aumentar**; si se pide un número menor responde `400`.
- Las configuraciones se aplican con `incrementalAlterConfigs`: cambiar una no borra
  las demás.
- Un valor `null` o vacío en `configs` restablece esa clave al default del broker.

### Eliminar

```bash
curl -X DELETE http://localhost:8888/api/kafka/topics/demo-admin
```

Los topics internos (los que Kafka marca como `internal`, por ejemplo
`__consumer_offsets` o los `*-changelog` de Kafka Streams) se pueden consultar pero
**no eliminar** (`409`), para no romper el cluster ni el estado del pipeline.

### Códigos de respuesta

| Código | Cuándo |
| --- | --- |
| `200` | Listado, detalle o modificación correcta. |
| `201` | Topic creado. |
| `204` | Topic eliminado. |
| `400` | Body inválido, nombre inválido, reducir particiones o configuración rechazada por Kafka. |
| `404` | El topic no existe. |
| `409` | El topic ya existe o se intenta eliminar uno interno. |
| `503` | Kafka no está disponible. |
| `504` | Kafka no respondió dentro de 15 s. |

> El puerto `8888` se publica directo en el compose (sin autenticación) para la demo
> en la EC2, donde solo corre `docker-compose.kafka.yml`. Con el stack completo
> (`docker-compose.yml`), el BFF también expone `/api/kafka/topics/**` y
> `/api/kafka/consumer-groups/**` en `http://localhost:8080`, exigiendo JWT con rol `ADMIN`.

---

## Administración de consumer groups

El mismo `AdminClient` permite inspeccionar y mantener los consumer groups del
sistema: `mi-grupo-educativo` (3.2.1), `notificaciones-alertas-group` y
`analitica-pedidos-group` (consumidores `@KafkaListener`) y `pedidos360-pipeline`
(Kafka Streams).

| Método | Ruta | Qué hace |
| --- | --- | --- |
| `GET` | `/api/kafka/consumer-groups` | Lista los grupos con su estado (`STABLE`, `EMPTY`, `PREPARING_REBALANCE`...) y cantidad de consumidores conectados. |
| `GET` | `/api/kafka/consumer-groups/{groupId}` | Consumidores, particiones asignadas a cada uno, y por partición: offset confirmado, offset final y **lag**. |
| `POST` | `/api/kafka/consumer-groups/{groupId}/reset-offsets` | Mueve los offsets del grupo en un topic a `EARLIEST` (reprocesar) o `LATEST` (saltar lo pendiente). |
| `DELETE` | `/api/kafka/consumer-groups/{groupId}` | Elimina el grupo y sus offsets. Responde `204`. |

### Inspeccionar el lag

```bash
curl http://localhost:8888/api/kafka/consumer-groups
curl http://localhost:8888/api/kafka/consumer-groups/analitica-pedidos-group
```

```json
{
  "groupId": "analitica-pedidos-group",
  "state": "STABLE",
  "partitionAssignor": "range",
  "coordinator": 2,
  "members": [
    { "memberId": "consumer-analitica-pedidos-group-1-...", "clientId": "consumer-analitica-pedidos-group-1",
      "host": "/172.18.0.9", "partitions": ["pedidos-carga-0", "pedidos-carga-1", "pedidos-carga-2"] }
  ],
  "offsets": [
    { "topic": "pedidos-carga", "partition": 0, "committedOffset": 5210, "endOffset": 33412, "lag": 28202,
      "clientId": "consumer-analitica-pedidos-group-1" }
  ],
  "totalLag": 84530
}
```

Es la misma información que `kafka-consumer-groups --describe`: sirve para mostrar el
consumer lag de la [prueba de carga](#prueba-de-carga-y-consumer-lag) y cómo se reparten
las 3 particiones al subir `CARGA_CONCURRENCIA` a 3.

### Reposicionar offsets y eliminar

Kafka solo permite cambiar los offsets o eliminar un grupo **sin consumidores
conectados** (igual que la CLI); con consumidores activos responde `409`. Los grupos de
este microservicio están siempre conectados, así que para la demo se crea un grupo
que lee 2 mensajes con la consola y se desconecta, dejando lag:

```bash
docker compose -f docker-compose.kafka.yml exec kafka-1 kafka-console-consumer   --bootstrap-server localhost:29092 --topic pedidos-eventos --group grupo-demo   --from-beginning --max-messages 2

curl http://localhost:8888/api/kafka/consumer-groups/grupo-demo        # state EMPTY, lag > 0

# Descartar lo pendiente (lag 0)...
curl -X POST http://localhost:8888/api/kafka/consumer-groups/grupo-demo/reset-offsets   -H 'Content-Type: application/json' -d '{"topic": "pedidos-eventos", "to": "LATEST"}'

# ...o volver a procesar todo desde el inicio
curl -X POST http://localhost:8888/api/kafka/consumer-groups/grupo-demo/reset-offsets   -H 'Content-Type: application/json' -d '{"topic": "pedidos-eventos", "to": "EARLIEST"}'

curl -X DELETE http://localhost:8888/api/kafka/consumer-groups/grupo-demo   # 204

# Con consumidores conectados se rechaza (409)
curl -X DELETE http://localhost:8888/api/kafka/consumer-groups/analitica-pedidos-group
```

| Código | Cuándo |
| --- | --- |
| `200` | Listado, detalle o reset correcto (devuelve el detalle actualizado). |
| `204` | Grupo eliminado. |
| `400` | Nombre inválido, falta `topic` o `to` no es `EARLIEST`/`LATEST`. |
| `404` | El grupo o el topic no existen. |
| `409` | El grupo tiene consumidores conectados. |
| `503` / `504` | Kafka no está disponible o no respondió en 15 s. |

---

## Manejo de errores

| Dónde | Estrategia |
| --- | --- |
| Pipeline (Kafka Streams) | `LogAndContinueExceptionHandler`: un JSON corrupto se registra en el log y se salta. `LogAndContinueProcessingExceptionHandler`: un error en un paso del pipeline no detiene el stream. El filtro descarta eventos incompletos. |
| `AlertaPedidoConsumer` | `ErrorHandlingDeserializer` + validación del DTO (`@Valid`): un payload ilegible o incompleto no se reintenta, se registra y se continúa. |
| Todos los `@KafkaListener` | `DefaultErrorHandler`: 2 reintentos separados por 1s; luego registra `MENSAJE DESCARTADO` con topic, partición, offset y key. |
| Endpoint de pedidos | 400 si el body no es válido; 503 si Kafka no confirma en 10s. |

---

## Demo de la presentación

1. **Compose en la nube**: por SSH en la EC2, `docker compose -f docker-compose.kafka.yml ps`.
2. **Kafka UI** (`http://<host>:8086`): *Brokers* con 3 brokers; *Topics* con
   `pedidos-eventos` y `pedidos-alertas` en 3 particiones y replication factor 3.
   Para crear un topic en vivo: *Add a Topic* → particiones 3, replication factor 3,
   `min.insync.replicas` 2.
3. **Pipeline**: los 3 `curl` de la [guía 3.2.2](#guía-322-pipeline-de-pedidos); ver la
   alerta en `pedidos-alertas` → *Messages* y el total en `pedidos-totales-usuario`.
4. **Carga y lag**: `carga/start?count=100000` y mostrar el lag en *Consumers*.
5. **Tolerancia a fallos** (opcional): `docker stop pedidos360-kafka-2` y volver a
   enviar un pedido: se publica igual (quedan 2 réplicas en sincronía).
   `docker start pedidos360-kafka-2` para recuperarlo.

---

## Comandos útiles

```bash
# Detalle de un topic: líder, réplicas e ISR por partición
docker compose -f docker-compose.kafka.yml exec kafka-1 kafka-topics \
  --bootstrap-server localhost:29092 --describe --topic pedidos-eventos

# Crear un topic con 3 particiones y 3 réplicas por consola
docker compose -f docker-compose.kafka.yml exec kafka-1 kafka-topics --create \
  --bootstrap-server localhost:29092 --topic mi-topic --partitions 3 --replication-factor 3 \
  --config min.insync.replicas=2 --if-not-exists

# Leer un topic desde el inicio mostrando key y partición
docker compose -f docker-compose.kafka.yml exec kafka-1 kafka-console-consumer \
  --bootstrap-server localhost:29092 --topic pedidos-alertas --from-beginning \
  --property print.key=true --property print.partition=true

# Offsets por partición y lag de un grupo
docker compose -f docker-compose.kafka.yml exec kafka-1 kafka-get-offsets \
  --bootstrap-server localhost:29092 --topic pedidos-carga
docker compose -f docker-compose.kafka.yml exec kafka-1 kafka-consumer-groups \
  --bootstrap-server localhost:29092 --describe --group analitica-pedidos-group
```

> `kafka.tools.GetOffsetShell` no está en las imágenes `confluentinc/cp-kafka:7.5.0`;
> usa `kafka-get-offsets`.

---

## Problemas comunes

| Síntoma | Solución |
| --- | --- |
| El endpoint no responde | `docker compose -f docker-compose.kafka.yml ps`: el microservicio espera a que los 3 brokers estén `healthy`. |
| `NOT_ENOUGH_REPLICAS` al publicar | Hay menos de 2 brokers vivos (`min.insync.replicas=2`); levanta los que falten. |
| `Replication factor: 3 larger than available brokers` | Algún broker no arrancó; revisa `docker logs pedidos360-kafka-N`. |
| El total por usuario tarda en aparecer | Kafka Streams publica cada `commit.interval.ms` (1s). |
| `TimeoutException` desde el host | Fuera de Docker usa `localhost:9092,9093,9094`; dentro, `kafka-N:29092`. En EC2 revisa `KAFKA_PUBLIC_HOST`. |
| `UnsatisfiedLinkError` de snappy | La imagen debe ser glibc (`eclipse-temurin:21-jre`, no alpine). |
| Conflicto de puerto 8080 | La UI está en 8086; 8080 pertenece al BFF. |

---

## Estructura del microservicio

```
ms-pedidos360-kafka/
├── pom.xml                    # Spring Boot 4.1.1, Java 21, kafka, kafka-streams, validation
├── Dockerfile                 # build Maven -> JRE 21 (glibc, por snappy)
├── .env-example               # bootstrap servers, réplicas, concurrencia de carga
├── send-many.sh / .ps1        # scripts de carga de la actividad 3.2.1
└── src/main/java/com/pedidos360/kafka/
    ├── config/
    │   ├── KafkaConfig.java              # templates String y JSON, error handler, validación
    │   ├── KafkaAdminClientConfig.java   # AdminClient para administrar topics y consumer groups
    │   ├── TopicsConfig.java             # topics con particiones, réplicas y retención
    │   ├── KafkaProperties.java          # topic/grupo de la actividad 3.2.1
    │   └── PedidosKafkaProperties.java   # topics, reglas y consumidores (prefijo pedidos)
    ├── dto/                              # PedidoEvento, AlertaPedido, TotalUsuario, requests/responses de topics y consumer groups
    ├── pipeline/PedidosPipelineTopology.java   # Kafka Streams (3.2.2)
    ├── service/                          # PedidoAnalisisService, NotificacionAlertaService, KafkaTopicAdminService, KafkaConsumerGroupAdminService
    ├── producer/                         # KafkaMessageProducer, PedidoEventoProducer, CargaPedidosProducer
    ├── consumer/                         # KafkaMessageConsumer, AlertaPedidoConsumer, CargaPedidosConsumer
    ├── exception/                        # KafkaAdminException + respuestas de error de la administración
    └── controller/                       # KafkaController, PedidosPipelineController, CargaController, KafkaTopicsController, KafkaConsumerGroupsController
```

Tests (25): reglas del pipeline, topología completa con `TopologyTestDriver` (incluye
JSON corrupto), productores, consumidor, controladores, carga del contexto,
integración con broker embebido, CRUD de topics (crear, listar, modificar
particiones/configuración y eliminar) y consumer groups (lag, reset de offsets,
eliminación y rechazo con consumidores conectados).

```bash
cd ms-pedidos360-kafka && ./mvnw test
```
