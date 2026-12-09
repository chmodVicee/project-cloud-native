# Pedidos360 - Arquitectura de Microservicios

Sistema de gestión de pedidos con arquitectura de microservices. La autenticación y autorización centralizada en un BFF que valida el JWT emitido por el login de Microsoft Entra ID (OAuth2) y enruta las peticiones a los microservicios internos.

```
Microsoft Entra ID (Usuarios + Roles)
   │  OAuth2 (Authorization Code + PKCE)
   ▼
[ SPA React: FRONTEND ]  ← aplicación de usuario
   │  login local JWT + botón "Ingresar con Microsoft"
   ▼
[ BFF: ms-pedidos360-bff ]  ← exposición de la API
   │  Valida JWT + autorización (ADMIN/USER) + CORS
   ├──► ms-pedidos360-users    (usuarios, auth OAuth2, registro/login JWT)
   ├──► ms-pedidos360-catalog  (categorías y productos)
   ├──► ms-pedidos360-orders   (órdenes, reglas de negocio, stock)
   │           ├──► ms-pedidos360-catalog (valida precio y descuenta stock)
   │           └──► RabbitMQ ──► consumidores (notificación, DLQ) ──► GCP Pub/Sub
   └──► ms-pedidos360-rabbit-admin (ADMIN: colas, exchanges y bindings de RabbitMQ)
```

> En **AWS** el mismo conjunto completa se despliega con **API Gateway + ALB + ECS
> (Fargate)**; SPA y API viven bajo el mismo origen del API Gateway (ver
> [Despliegue en AWS](#despliegue-en-aws-api-gateway--ecs-fargate)).

## Componentes

| Componente                 | Puerto local | BD          | Función |
|----------------------------|--------------|-------------|---------|
| **FRONTEND** (React + Vite) | 4200         | -           | SPA: catálogo, carrito, órdenes y panel admin |
| **ms-pedidos360-bff**      | 8080 (público) | -         | Validación de JWT, roles, CORS y ruteo hacia los servicios internos |
| **ms-pedidos360-users**    | 8083         | `users_db`  | Usuarios, login OAuth2 con Microsoft Entra ID y emisión de JWT |
| **ms-pedidos360-catalog**  | 8081         | `catalog_db`| CRUD de categorías y productos, control de stock |
| **ms-pedidos360-orders**   | 8082         | `orders_db` | Órdenes, estados y descuento de stock contra el catálogo |
| **ms-pedidos360-rabbit-admin** | 8084     | -           | API REST para crear/eliminar colas, exchanges y bindings de RabbitMQ |
| **ms-pedidos360-kafka**    | 8888         | -           | Productor/consumidor Kafka (3.2.1), pipeline de pedidos con Kafka Streams (3.2.2), tuning/pruebas de carga (3.3.2) y administración de topics y consumer groups ([guía](README-kafka.md)) |
| **RabbitMQ** (cluster de 3 nodos) | 5672-5674 / 15672-15674 | - | Broker de mensajería asíncrona con colas quorum replicadas (AMQP + consola web por nodo) |
| **Pub/Sub emulator**       | 8085         | -           | Emulador local de Google Cloud Pub/Sub (sin credenciales de GCP) |
| **Kafka** (cluster de 3 brokers) + ZooKeeper (3 nodos) | 9092-9094 / 2181-2183 | - | Topics con 3 particiones y 3 réplicas, definido en `docker-compose.kafka.yml` (UI en `http://localhost:8086`) |

**Tecnologías:** Java 21 · Spring Boot · PostgreSQL · RabbitMQ · Kafka · Google Cloud Pub/Sub · JWT · React + Vite · Maven · Docker / Docker Compose · AWS (API Gateway, ALB, ECR, ECS Fargate, CloudFormation)

---

## Ejecución con Docker (recomendada)

Levanta PostgreSQL, el **cluster de RabbitMQ (3 nodos)**, el emulador de Pub/Sub y los servicios de la aplicación (SPA + microservicios) en un solo comando:

```bash
# 1) Copiar el archivo de variables y completar los valores:
cp .env.example .env

# 2) Levantar todo:
docker-compose up --build
```

Una vez arriba:

* Aplicación web: `http://localhost:4200`
* BFF (punto de entrada único de la API): `http://localhost:8080`
* Login con Microsoft (OAuth2): `http://localhost:8080/oauth2/authorization/azure`
* Catálogo (vía BFF): `http://localhost:8080/api/catalog/products`
* Consolas de RabbitMQ (una por nodo): `http://localhost:15672`, `http://localhost:15673` y `http://localhost:15674` (usuario/clave = `RABBITMQ_USER` / `RABBITMQ_PASSWORD`). Cualquiera muestra el cluster completo.
* Los puertos 8081, 8082, 8083 y 8084 se exponen únicamente para depuración; la aplicación debe consumir siempre el 8080.
* Kafka: endpoints en `http://localhost:8888/api/kafka/...` y Kafka UI `http://localhost:8086` (ver [README-kafka.md](README-kafka.md)). La plataforma Kafka está en `docker-compose.kafka.yml` (incluido por el compose principal) y se puede levantar sola, por ejemplo en EC2 ([deploy/aws-ec2](deploy/aws-ec2/README.md)).

> Las variables requeridas en `.env`: `AZURE_CLIENT_ID`, `AZURE_CLIENT_SECRET`, `AZURE_TENANT_ID`, `JWT_SECRET`. `SPA_BASE_URL` define hacia dónde redirige el backend tras el login OAuth2 (por defecto `http://localhost:4200`).

### Parar todo
```bash
docker-compose down
```

> Si actualizas desde una versión anterior, elimina el volumen de la base para que se creen las nuevas bases `catalog_db` y `orders_db`: `docker-compose down -v`

---

## Ejecución local (sin Docker)

Cada microservicio de negocio necesita PostgreSQL con su base de datos (`users_db`, `catalog_db`, `orders_db`); `orders` y `rabbit-admin` necesitan además el cluster de RabbitMQ (`docker-compose up -d rabbitmq-1 rabbitmq-2 rabbitmq-3 pubsub-emulator`). `ms-pedidos360-kafka` solo necesita Kafka (`docker-compose -f docker-compose.kafka.yml up -d zookeeper-1 zookeeper-2 zookeeper-3 kafka-1 kafka-2 kafka-3 kafka-ui`). Requiere un archivo `.env` en cada carpeta usando su `.env-example` (ver [README-kafka.md](README-kafka.md) para el ejemplo Kafka):

```bash
cd ms-pedidos360-users && ./mvnw spring-boot:run      # puerto 8083
cd ms-pedidos360-catalog && ./mvnw spring-boot:run    # puerto 8081
cd ms-pedidos360-orders && ./mvnw spring-boot:run     # puerto 8082
cd ms-pedidos360-rabbit-admin && ./mvnw spring-boot:run  # puerto 8084
cd ms-pedidos360-kafka && ./mvnw spring-boot:run     # puerto 8888 (requiere Kafka)
cd ms-pedidos360-bff && ./mvnw spring-boot:run        # puerto 8080
cd FRONTEND && npm install && npm run dev             # puerto 4200
```

> En modo local, definí `SPA_BASE_URL=http://localhost:4200` en `ms-pedidos360-users` y `VITE_BFF_URL=http://localhost:8080` en la SPA (el proxy de Vite ya deriva `/api` y `/oauth2` al BFF por defecto).

---

## Despliegue en AWS (API Gateway + ECS Fargate + RabbitMQ en EC2)

En AWS el backend corre en **ECS Fargate** (un task con 7 contenedores tras un ALB),
**RabbitMQ** corre en una instancia **EC2 con un cluster de 3 nodos** y el **API Gateway
HTTP** es el único punto público de entrada. La SPA se sirve por nginx dentro del mismo
task, por lo que **SPA y API comparten el mismo origen HTTPS**.

```
[ SPA React + API ]  →  https://<api-id>.execute-api.us-east-1.amazonaws.com
        │  API Gateway HTTP ($default: reenvía el path completo)
        ▼
[ ALB (HTTP :80) ]  →  /api/*, /oauth2/*, /login/*  →  BFF (bff:8080)
                     →  cualquier otra ruta            →  frontend (nginx SPA)
        ▼
[ ECS Fargate: 1 task con 7 contenedores (misma red localhost) ]
     ├─ db            postgres:16 + init.sql (users_db, catalog_db, orders_db)
     ├─ users         8083  (OAuth2 Microsoft/Google + JWT HS512)
     ├─ catalog       8081
     ├─ orders        8082  (descuenta stock contra catalog y publica en RabbitMQ)
     ├─ rabbit-admin  8084  (colas, exchanges y bindings)
     ├─ bff           8080  (valida JWT, autoriza por rol y enruta)
     └─ frontend      80    (nginx sirve la SPA React build)

[ EC2 Ubuntu 24.04: RabbitMQ 3 nodos (Docker Compose) ]
     rabbitmq-1 :5672/:15672 · rabbitmq-2 :5673/:15673 · rabbitmq-3 :5674/:15674
```

### Conceptos clave

- **API Gateway (AWS Api Gateway v2)**: ruta `$default` en HTTP_PROXY al ALB con el
  path completo; expone la SPA y toda la API bajo la URL `https://<api>....`.amazonaws.com`.
- **ALB**: reglas por path — `/api/*`, `/oauth2/*`, `/login/*` van al contenedor
  `bff` (8080); el resto va al contenedor `frontend` (nginx, puerto 80).
- **ECS Fargate**: un service corre **1 task = 7 contenedores** que comparten
  `localhost`; el BFF alcanza a los microservicios igual que en docker-compose local
  (`USERS_URL=http://localhost:8083`, `CATALOG_URL=http://localhost:8081`,
  `ORDERS_URL=http://localhost:8082`, `RABBIT_ADMIN_URL=http://localhost:8084`,
  `DB_HOST=localhost`).
- **RabbitMQ en EC2**: el stack crea una instancia `t3.large` con una Elastic IP y el
  cluster de 3 nodos (`docker-compose.rabbitmq.yml`). `orders` y `rabbit-admin` se
  conectan a `RABBITMQ_ADDRESSES` usando la IP privada; la consola web se abre en
  `http://<ElasticIP>:15672`.
- **Orden de arranque**: los contenedores `users`, `catalog` y `orders` esperan a que
  `db` esté sano (`DependsOn` + health check `pg_isready`).
- **BFF_PUBLIC_BASE / CORS_ALLOWED_ORIGIN / SPA_BASE_URL / AZURE_REDIRECT_URI** se
  fijan automáticamente a la URL del API Gateway.

### Desplegar (una sola vez)

```bash
chmod +x deploy/aws/*.sh
./deploy/aws/deploy.sh            # usa la región de aws configure
./deploy/aws/deploy.sh us-east-1  # o fuerza una región
```

El script:
1. `push-images.sh` → crea los 7 repos ECR
   (`pedidos360-db/users/catalog/orders/rabbit-admin/bff/frontend`) y sube las imágenes.
2. `cloudformation deploy` → VPC, subredes, ALB, ECS (task de 7 contenedores), EC2 con
   RabbitMQ y API Gateway HTTP.
3. Espera al stack e imprime la **URL de la SPA**, la **consola de RabbitMQ** y los
   **Redirect URI** de Microsoft y Google.

> **Redirect URI en Azure y Google:** después del despliegue, agrega los valores impresos
> (`.../login/oauth2/code/azure` en el App Registration de Microsoft, y
> `.../login/oauth2/code/google` en Google Cloud Console).

### CI/CD con GitHub Actions

[`.github/workflows/deploy.yml`](.github/workflows/deploy.yml) corre los tests de los 6
módulos Maven, compila la SPA y —en cada push a `dev` o ejecución manual— construye las
7 imágenes, las publica en ECR y despliega el stack (ECS + RabbitMQ en EC2). Usa las
credenciales temporales del Learner Lab como *repository secrets*
(`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, …). Detalle de los
secrets y de la rotación en [`deploy/aws/README.md`](deploy/aws/README.md#github-actions-cicd-con-credenciales-del-laboratorio).

### Verificación rápida

```bash
API_URL=$(aws cloudformation describe-stacks --stack-name pedidos360-stack \
  --query "Stacks[0].Outputs[?OutputKey=='ApiGatewayUrl'].OutputValue" --output text)

curl -i "$API_URL"                            # SPA (index.html)
curl -i "$API_URL/api/catalog/products"       # 401 sin token (JWT se valida en BFF)
curl -I "$API_URL/oauth2/authorization/azure" # 302 → login Microsoft
```

### Comandos útiles

```bash
aws logs tail /ecs/pedidos360 --follow                      # logs de los contenedores
aws ecs describe-services --cluster pedidos360 --services pedidos360-svc
aws cloudformation delete-stack --stack-name pedidos360-stack   # borrar todo
```

> Guía completa del despliegue (incluida la nota del rol `LabRole` del laboratorio):
> [`deploy/aws/README.md`](deploy/aws/README.md).

---

## Frontend (React + Vite)

SPA en `FRONTEND/` que consume la API **solo a través del BFF**. En desarrollo usa el
proxy de Vite (deriva `/api` y `/oauth2` al BFF) y guarda el JWT en `localStorage`.
En AWS (`VITE_API_URL` vacío) consume rutas relativas contra el mismo origen del API
Gateway.

**Pantallas:**

| Ruta | Acceso | Descripción |
|------|--------|-------------|
| `/login` | público | Login/registro local + botones "Ingresar con Microsoft" y "Ingresar con Google" |
| `/auth/callback` | público | Recibe el `token` que el backend adjunta tras el login OAuth2 |
| `/` | autenticado | Catálogo con filtro por categoría y alta al carrito |
| `/carrito` | autenticado | Cantidades, total y creación de orden |
| `/mis-pedidos` | autenticado | Órdenes del usuario con sus items |
| `/admin/productos` | ADMIN | CRUD de productos y categorías |
| `/admin/ordenes` | ADMIN | Cambio de estado de cualquier orden (único origen de los cambios de estado) |
| `/admin/usuarios` | ADMIN | Listado de usuarios |

**Flujo OAuth2:** el botón de Microsoft lleva a `/oauth2/authorization/azure` (y el de Google a `/oauth2/authorization/google`). El proveedor redirige a su `AZURE_REDIRECT_URI`/`GOOGLE_REDIRECT_URI`, y `ms-pedidos360-users` completa el login y redirige a `${SPA_BASE_URL}/auth/callback?token=...`, donde la SPA guarda el token y navega al catálogo.

---

### Estados de un pedido

`RECIBIDO → CONFIRMADO → PREPARANDO → LISTO → ENTREGADO` (o `CANCELADO`). Un pedido
nace en `RECIBIDO` y avanza **solo** cuando un ADMIN cambia su estado desde
`/admin/ordenes` (`PUT /api/orders/{id}/status`). Desde `ENTREGADO` o `CANCELADO` ya no
se puede cambiar. Las pantallas de pedidos se refrescan cada 4 s para reflejar el cambio.

> La simulación automática anterior (`OrderStatusSimulator`, cambio cada 6 s y
> cancelación aleatoria, variables `ORDERS_SIMULATION_*`) fue eliminada.

### Mensajería asíncrona (RabbitMQ)

> Documentación completa (arquitectura, configuración, uso en el código, cómo levantarlo
> y cómo probarlo): **[README-rabbitmq.md](README-rabbitmq.md)**.

Cada vez que un pedido se crea o cambia de estado, `ms-pedidos360-orders` publica un
evento JSON en RabbitMQ **después de confirmar la transacción** en la base de datos:

| Exchange (topic)             | Routing key            | Cuándo |
|------------------------------|------------------------|--------|
| `pedidos360.orders.exchange` | `order.created`        | Se crea un pedido (estado `RECIBIDO`) |
| `pedidos360.orders.exchange` | `order.status.changed` | Un ADMIN cambia el estado |

* Los nombres están centralizados en `application.yaml` (`messaging.rabbitmq.*`) y se
  leen con `MessagingProperties`; los beans están en `config/RabbitMQConfig`.
* `OrderService` no conoce RabbitMQ: emite un `OrderStatusEvent` de Spring y el
  productor `messaging/producer/OrderEventProducer` lo envía al broker.
* El broker confirma cada publicación (*publisher confirms*) y devuelve los mensajes no
  enrutables; ambos casos quedan en los logs.
* RabbitMQ corre como **cluster de 3 nodos con colas quorum**: cada cola se replica en la
  mayoría del cluster y el sistema sigue publicando/consumiendo si se cae un nodo. Los
  clientes reciben los 3 nodos en `spring.rabbitmq.addresses` y reconectan solos. Detalle
  y prueba de *failover* en [README-rabbitmq.md](README-rabbitmq.md#7-cluster-de-rabbitmq-alta-disponibilidad).

**Consumidores** (`messaging/consumer/<dominio>`, todos con `@RabbitListener` y ACK manual):

| Consumidor | Cola | Qué hace |
|------------|------|----------|
| `notification/OrderNotificationConsumer` | `orders.notifications.queue` (`order.#`) | Notifica al cliente el nuevo estado (registro `[NOTIFICACIÓN]` en el log) |
| `cloud/OrderCloudBridgeConsumer` | `orders.cloud-bridge.queue` (`order.#`) | Reenvía el estado al topic de **GCP Pub/Sub** `pedidos360-order-status` |
| `audit/OrderAuditConsumer` | `orders.audit.queue` (`order.status.*`) | Audita cada cambio de estado (registro `[AUDITORIA]` con estado anterior → nuevo) |
| `cloud/PubSubOrderStatusSubscriber` | suscripción Pub/Sub `pedidos360-order-status-audit` | Consume desde Pub/Sub y registra `[PUBSUB]` en el log (ACK/NACK de Pub/Sub) |
| `deadletter/DeadLetterConsumer` | `orders.notifications.dlq`, `orders.cloud-bridge.dlq`, `orders.audit.dlq` | Registra en el log cada mensaje no entregado (cola de origen, motivo y contenido) |

Manejo de errores (`messaging/support/MessageRetryHandler`):

| Situación | Respuesta | Destino |
|-----------|-----------|---------|
| Procesado correctamente | `basicAck` | - |
| JSON inválido, campos obligatorios faltantes o pedido inexistente (no recuperable) | `basicNack(requeue=false)` | DLX `pedidos360.orders.dlx` → DLQ |
| Error transitorio (base de datos o Pub/Sub caídos) | copia a la cola de espera (TTL 5 s) + `basicAck` | vuelve a la cola principal |
| Error transitorio tras 3 intentos | `basicNack(requeue=false)` | DLQ |

Nunca se hace `NACK` con *requeue* para no generar bucles de reproceso. Intentos y espera
se ajustan con `MESSAGING_RETRY_MAX_ATTEMPTS` y `MESSAGING_RETRY_DELAY_MS`.

### Administrador de RabbitMQ (`ms-pedidos360-rabbit-admin`)

API REST (vía BFF, solo **ADMIN**) para gestionar el broker. Toda la lógica está en
`RabbitAdminService`; los controladores solo validan (DTO con Bean Validation) y delegan.

| Método y ruta | Descripción | Respuestas |
|---------------|-------------|------------|
| `POST /api/rabbit/queues` | Crea una cola (`durable`, `autoDelete`, DLX, TTL, `maxLength`) | 201, 400, 404 (DLX inexistente), 409 |
| `GET /api/rabbit/queues/{name}` | Mensajes y consumidores de una cola | 200, 404 |
| `DELETE /api/rabbit/queues/{name}?ifUnused=&ifEmpty=` | Elimina una cola | 204, 404, 409 |
| `POST /api/rabbit/exchanges` | Crea un exchange `DIRECT`, `TOPIC`, `FANOUT` o `HEADERS` | 201, 400, 409 |
| `DELETE /api/rabbit/exchanges/{name}` | Elimina un exchange | 204, 404, 409 |
| `POST /api/rabbit/bindings` | Une un exchange con una cola u otro exchange | 201, 400, 404 |
| `DELETE /api/rabbit/bindings?exchange=&destination=&destinationType=&routingKey=` | Elimina un binding | 204, 400, 404 |

Los nombres con prefijo protegido (`amq.`, `pedidos360.`, `orders.`, configurables en
`rabbit-admin.protected-prefixes`) no se pueden crear ni eliminar desde la API → `409`.

### Cola de mensajes en GCP (Pub/Sub)

**RabbitMQ** reparte los eventos *dentro* del sistema (notificaciones, reintentos, DLQ);
**Google Cloud Pub/Sub** es la salida hacia la nube: cada estado se publica en el topic
`pedidos360-order-status` para que otros sistemas en GCP lo consuman. En local se usa el
emulador oficial (`pubsub-emulator`, sin credenciales); `ms-pedidos360-orders` crea el
topic y la suscripción al arrancar. Para usar un proyecto GCP real: `PUBSUB_EMULATOR_HOST`
vacío, `GCP_PROJECT_ID` del proyecto y credenciales ADC fuera del repositorio. Con
`GCP_PUBSUB_ENABLED=false` el puente solo registra el evento y confirma el mensaje.

---

## Reglas de autorización (BFF)

* **Público (sin JWT):** `/oauth2/**`, `/login/oauth2/**`, `/api/auth/**` (login/registro).
* **Cualquier usuario autenticado:** lectura del catálogo, sus órdenes, su perfil.
* **Solo ADMIN:** escritura en catálogo (`POST/PUT/PATCH/DELETE /api/catalog/**`), cambio
  de estado de órdenes (`PUT /api/orders/{id}/status`), listado de usuarios (`GET /api/users`)
  y administración de RabbitMQ (`/api/rabbit/**`) y de Kafka (`/api/kafka/topics/**`,
  `/api/kafka/consumer-groups/**`).

Respuestas de rechazo: `401` sin token o con token inválido/expirado, `403` con token
válido pero sin rol suficiente.

El JWT que emite `users` incluye `iss` (`pedidos360-users`) y `aud`
(`pedidos360-api`); el BFF valida firma, expiración, emisor y audiencia antes de
autorizar. Además, si se configuran `AZURE_TENANT_ID` y `AZURE_CLIENT_ID` en el BFF,
también acepta **access tokens de Microsoft Entra ID** validados contra el JWKS del
tenant (`iss` v1 o v2 y `aud` del App Registration). El JWT propio sigue siendo el
que usa la SPA; la validación de Entra permite que otros clientes llamen a la API con
un token emitido directamente por el IDaaS.

Los microservicios internos confían en la red interna; el BFF agrega el encabezado
`X-User-Email` para las órdenes. En `docker-compose.yml` los puertos `8081-8084` se
publican solo en `127.0.0.1`, para que no queden accesibles desde fuera del host.

### ¿Quién es ADMIN?

* Los usuarios que inician con **Microsoft** y cuyo correo termina en `@duocuc.cl`
  quedan con rol **ADMIN** automáticamente (configurable con `AZURE_ADMIN_DOMAIN`).
* El **login local** (usuario/contraseña) y el inicio con **Google** crean usuarios con
  rol **USER**. Si querés un ADMIN local, cambia el rol en la base `users_db`.

---

**Variables de Entorno**

```env
JWT_SECRET=tu_clave_hexadecimal_de_64_bytes
JWT_EXPIRATION=86400000
JWT_ISSUER=pedidos360-users          # emisor que exige el BFF
JWT_AUDIENCE=pedidos360-api          # audiencia que exige el BFF
DB_USER=postgres
DB_PASSWORD=postgres
DB_URL=                              # opcional: URL JDBC completa de RDS/Aurora
AZURE_CLIENT_ID=
AZURE_CLIENT_SECRET=
AZURE_TENANT_ID=
AZURE_REDIRECT_URI=http://localhost:8080/login/oauth2/code/azure
AZURE_ADMIN_DOMAIN=duocuc.cl          # dominio que recibe rol ADMIN al entrar por Microsoft
GOOGLE_CLIENT_ID=                    # opcional: login con Google
GOOGLE_CLIENT_SECRET=
GOOGLE_REDIRECT_URI=http://localhost:8080/login/oauth2/code/google
RABBITMQ_USER=pedidos360              # usuario del broker local (docker-compose)
RABBITMQ_PASSWORD=cambia_esta_clave
GCP_PUBSUB_ENABLED=true               # false = no se reenvían estados a Pub/Sub
GCP_PROJECT_ID=pedidos360-local       # proyecto (ficticio en el emulador)
PUBSUB_EMULATOR_HOST=pubsub-emulator:8085   # vacío = Pub/Sub real con credenciales ADC
```

> _En funcionamiento: **Mensajería asíncrona con RabbitMQ (exchanges, colas, DLQ, reintentos, ACK manual) y GCP Pub/Sub**, **microservicio administrador de RabbitMQ**, **Login con Microsoft Entra ID (OAuth2 + PKCE)**, **emisión/validación de JWT con roles**, **arquitectura BFF + 3 microservicios con bases de datos independientes**, **despliegue controlado por AWS API Gateway sobre ECS Fargate**._