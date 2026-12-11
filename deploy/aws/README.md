# Despliegue en AWS con API Gateway

Controla el **sistema completo** con un **API Gateway de AWS**: la SPA y toda la API se
sirven bajo el mismo origen del API Gateway, que es la única puerta de entrada.

```
[ SPA React + API ]  →  https://<api-id>.execute-api.<region>.amazonaws.com
        │  API Gateway HTTP ($default: reenvía el path completo)
        │  ANY /api/{proxy+} → Lambda authorizer (valida el JWT: 401 sin token, 403 inválido)
        ▼
[ ALB (HTTP :80) ]  →  /api/*, /oauth2/*, /login/*  →  BFF (bff:8080)
                     →  cualquier otra ruta            →  frontend (nginx SPA)
        ▼
[ ECS Fargate: 1 task con 7 contenedores (misma red localhost) ]
     ├─ db            postgres:16 + init.sql (users_db, catalog_db, orders_db)
     ├─ users         8083  (OAuth2 Microsoft + JWT HS512)
     ├─ catalog       8081
     ├─ orders        8082  (publica eventos en RabbitMQ)
     ├─ rabbit-admin  8084  (API de colas, exchanges y bindings)
     ├─ bff           8080  (valida JWT, autoriza por rol y enruta)
     └─ frontend      80    (nginx sirve la SPA React build)

[ EC2 Ubuntu 24.04: cluster RabbitMQ de 3 nodos (Docker Compose) ]
     ├─ rabbitmq-1    5672 / 15672
     ├─ rabbitmq-2    5673 / 15673
     └─ rabbitmq-3    5674 / 15674
        └─ ECS llega por la IP privada; la consola web queda tras una IP elástica.
```

Al servir la SPA desde el mismo API Gateway, el navegador no tiene CORS ni URLs
externas: `/api/**`, `/oauth2/**`, `/login/**` y las rutas de la SPA entran todas por el
mismo origen y el ALB las reparte por path.

## Qué cambió en el código (ya está en este repo)

| Archivo | Cambio |
|---|---|
| `ms-pedidos360-bff/.../CorsFilter.java` | El origen permitido ahora se lee de `CORS_ALLOWED_ORIGIN` (antes fijo `localhost:4200`) |
| `FRONTEND/src/api/client.ts` | El cliente usa `baseURL = VITE_API_URL` si está definida (en AWS queda vacía → relativo) |
| `FRONTEND/src/pages/LoginPage.tsx` | El botón de Microsoft navega a `${VITE_API_URL}/oauth2/authorization/azure` |
| `FRONTEND/src/vite-env.d.ts` | Tipos de `import.meta.env` (nuevo) |
| `FRONTEND/Dockerfile.prod` + `FRONTEND/nginx.conf` | Imagen `pedidos360-frontend`: build + nginx `try_files` para el router SPA |
| `docker/postgres/Dockerfile` | Imagen `pedidos360-db` con el `init.sql` incluido |
| `docker-compose.rabbitmq.yml` | Cluster RabbitMQ aislado (3 nodos) para la instancia EC2 |
| `deploy/aws-ec2/rabbitmq-user-data.sh` | Bootstrap manual del cluster RabbitMQ (alternativa al user data del stack) |
| `deploy/aws/*` | Plantilla, scripts y esta guía |
| `.github/workflows/deploy.yml` | CI (tests + build SPA) y CD (ECR + CloudFormation + ECS) |

## Requisitos previos

1. **Cuenta de AWS** con permisos para: `ECR`, `ECS/Fargate`, `CloudFormation`, `EC2/VPC`
   (incluye AMI pública por SSM y Elastic IP), `ALB`, `API Gateway v2`, `CloudWatch Logs`.
2. **AWS CLI v2** configurado (`aws configure`).
3. **Docker** (para buildear y subir las imágenes) y `python3` (para leer outputs).
4. `.env` en la raíz con `AZURE_CLIENT_ID`, `AZURE_CLIENT_SECRET`, `AZURE_TENANT_ID`,
   `JWT_SECRET`, `DB_USER`, `DB_PASSWORD`, `RABBITMQ_PASSWORD` y
   `RABBITMQ_ERLANG_COOKIE` (ver `.env.example`).

> Costo aproximado en el laboratorio: Fargate (2 vCPU + 8 GB ≈ US$0.10/h) + ALB
> (≈ US$16/mes) + EC2 `t3.large` para RabbitMQ (≈ US$0.08/h) + Elastic IP.
> La base de datos corre dentro de Fargate (volumen efímero): si se reinicia el task,
> se pierden los datos. Para producción usar AWS RDS.
>
> **Rol IAM**: el entorno de práctica (voclabs) prohíbe crear roles IAM. La plantilla
> reutiliza el rol ya existente **`LabRole`** como execution + task role del Fargate
> (`!Sub arn:aws:iam::${AWS::AccountId}:role/LabRole`). Si usas una cuenta con permisos
> normales, puedes reemplazarlo por un rol `ecs-tasks.amazonaws.com` con
> `AmazonECSTaskExecutionRolePolicy`.

## Pasos

### 1) Desplegar

```bash
chmod +x deploy/aws/*.sh
./deploy/aws/deploy.sh                 # usa la region de aws configure
./deploy/aws/deploy.sh us-east-1       # o fuerza una region
```

El script:
1. `push-images.sh` → crea 7 repos en ECR
   (`pedidos360-db/users/catalog/orders/rabbit-admin/bff/frontend`), los buildea
   (la SPA se compila dentro de la imagen nginx) y los sube.
2. `cloudformation deploy` → VPC, subredes, ALB con reglas por path (SPA vs BFF), ECS
   (task de 7 contenedores), EC2 con el cluster RabbitMQ, Elastic IP y API Gateway
   HTTP con ruta `$default` → ALB.
3. Espera a que el stack termine e imprime la URL de la SPA, la consola de RabbitMQ y
   los Redirect URI.

> El despliegue tarda unos minutos: la instancia EC2 instala Docker y levanta los 3
> nodos RabbitMQ en su `user data`. Si el stack termina antes de que el cluster esté
> listo, `orders` y `rabbit-admin` reintentan la conexión sin tumbar el resto del task.

### 2) Registrar el Redirect URI en Azure (Microsoft Entra)

1. Copia la salida **Redirect URI** del despliegue
   (`https://<api-id>.execute-api.<region>.amazonaws.com/login/oauth2/code/azure`).
2. En [Azure Portal → App registrations → tu app → Authentication → Add a platform → Web],
   agrega esa URI (usa el mismo `AZURE_CLIENT_ID/SECRET/TENANT_ID` de tu `.env`).

### 3) Probar

Abre la URL del API Gateway (misma para la SPA y la API):

```bash
API_URL=$(aws cloudformation describe-stacks --stack-name pedidos360-stack \
  --query "Stacks[0].Outputs[?OutputKey=='ApiGatewayUrl'].OutputValue" --output text)

curl -i "$API_URL"                                # devuelve el index.html de la SPA
curl -i "$API_URL/api/catalog/products"           # 401 del API Gateway: falta el JWT
curl -i -H "Authorization: Bearer abc.def.ghi"   "$API_URL/api/catalog/products"                 # 403 del API Gateway: JWT inválido
curl -i -H "Authorization: Bearer <token>"   "$API_URL/api/catalog/products"                 # 200: el authorizer lo acepta y el BFF responde
curl -I "$API_URL/oauth2/authorization/azure"     # 302 → login de Microsoft
```

Luego abre `$API_URL` en el navegador.

## Validación de JWT en el API Gateway (Lambda authorizer)

El API Gateway valida el JWT **antes** de que la petición llegue al ALB:

| Ruta | Autorización | Para qué |
|---|---|---|
| `ANY /api/{proxy+}` | Lambda authorizer `<env>-jwt-authorizer` | Toda la API de negocio |
| `ANY /api/auth/{proxy+}` | Ninguna | Intercambio del login (aún no hay JWT) |
| `$default` | Ninguna | SPA, `/oauth2/**` y `/login/**` |

- El authorizer es de tipo `REQUEST` (payload 2.0, respuestas simples) con identity
  source `$request.header.Authorization`. Sin ese header, el gateway responde **401**
  sin invocar la Lambda. Si la Lambda rechaza el token, responde **403**.
- La Lambda (Python 3.12, solo librería estándar, inline en la plantilla) valida lo
  mismo que el BFF: firma **HS512** con `JWT_SECRET`, `exp`, `iss=pedidos360-users` y
  `aud=pedidos360-api`. Rechaza `alg` distinto de HS512 (incluido `none`).
- No usa caché (`AuthorizerResultTtlInSeconds: 0`), así que un token vencido se
  rechaza de inmediato.
- Cada decisión queda en CloudWatch Logs `/aws/lambda/<env>-jwt-authorizer`
  (`{"jwt": "rechazado", "motivo": "firma invalida", ...}`).
- El BFF sigue validando (defensa en profundidad) y autoriza por rol: un usuario
  sin rol ADMIN recibe **403** del BFF en `/api/rabbit/**`.
- Se ejecuta con el rol existente `LabRole`, igual que ECS.

Tests (extraen el código de la plantilla): `python -m unittest deploy/aws/test_jwt_authorizer.py -v`.

## RabbitMQ en EC2

La plantilla crea una instancia EC2 Ubuntu 24.04 (`RabbitMQInstanceType`, por defecto
`t3.large`) en una subred pública, con una **Elastic IP** y el cluster de 3 nodos de
[`docker-compose.rabbitmq.yml`](../../docker-compose.rabbitmq.yml). ECS consume el
cluster por la **IP privada** de la instancia; la consola web se publica en la Elastic
IP.

| Recurso | Valor |
|---|---|
| Consola web | `http://<RabbitMQElasticIp>:15672` (nodos 2 y 3 en `:15673` / `:15674`) |
| AMQP | `<RabbitMQElasticIp>:5672`, `:5673`, `:5674` |
| Usuario / clave | `RabbitMQUser` / `RabbitMQPassword` |
| Acceso permitido | `AdminCidr`: consola, AMQP y SSH. Por defecto, la IP de quien ejecuta `deploy.sh` |
| Red interna | `TaskSG` (ECS) → `5672-5674` sin pasar por Internet |
| IP privada | dinámica; ECS la toma del stack (`!GetAtt RabbitMQInstance.PrivateIp`) |
| Disco | 20 GiB gp3 para imágenes Docker, datos y logs |

Verificación (la API de management devuelve JSON):

```bash
RABBIT_URL=$(aws cloudformation describe-stacks --stack-name pedidos360-stack \
  --query "Stacks[0].Outputs[?OutputKey=='RabbitMQManagementUrl'].OutputValue" --output text)
RABBIT_HOST=$(aws cloudformation describe-stacks --stack-name pedidos360-stack \
  --query "Stacks[0].Outputs[?OutputKey=='RabbitMQAmqpHost'].OutputValue" --output text)

curl -sS -o /dev/null -w 'consola HTTP %{http_code}\n' "$RABBIT_URL"
curl -sS -u "${RABBITMQ_USER:-pedidos360}:$RABBITMQ_PASSWORD" \
  "http://$RABBIT_HOST:15672/api/nodes" | head -c 500
```

> La instancia **no** usa IP privada fija. Así CloudFormation puede reemplazarla
> (por ejemplo cuando el parámetro SSM resuelve una AMI nueva de Ubuntu) sin chocar
> con una IP ya ocupada por la instancia anterior. La consola web sigue estable por
> la Elastic IP y ECS actualiza su `RABBITMQ_ADDRESSES` con la IP nueva.
>
> Un reemplazo de la instancia **reinicia el cluster RabbitMQ** y pierde las colas
> (los datos viven en el disco efímero de la EC2). Para evitarlo, fija `AMI_ID` con
> una AMI concreta y no dependas de la AMI `current` de SSM.

Los 3 nodos deben aparecer en el JSON. El microservicio `rabbit-admin` se consulta a
través del BFF (`/api/rabbit/**`) y requiere un JWT con rol `ADMIN`; la consola web de
RabbitMQ es independiente y usa el usuario/clave del broker.

> **AMI**: se resuelve con el parámetro público de SSM de Ubuntu 24.04. Si el
> laboratorio bloquea `ssm:GetParameter`, exporta `AMI_ID=ami-...` antes de desplegar.
>
> **Cambios de IP**: la Elastic IP mantiene la consola en la misma URL aunque la
> instancia se detenga/arranque. Los contenedores usan `restart: unless-stopped`.

## Base de datos en RDS (opcional)

El stack principal usa PostgreSQL en un contenedor para que el laboratorio sea
autocontenido. Para cumplir la integración con una **base de datos cloud real**, el
repositorio incluye `deploy/aws/rds.yaml`, que crea una instancia PostgreSQL privada
en RDS. Los microservicios ya aceptan la variable `DB_URL` con la URL JDBC completa.

```bash
# 1) Crear RDS en la misma VPC/subredes del stack principal
aws cloudformation deploy \
  --stack-name pedidos360-rds \
  --template-file deploy/aws/rds.yaml \
  --parameter-overrides \
    VpcId=<vpc-id> \
    SubnetIds=<subnet-privada-1>,<subnet-privada-2> \
    AllowedCidr=10.0.0.0/8 \
    DbPassword='<password-fuerte>' \
  --region us-east-1

# 2) Leer el endpoint
aws cloudformation describe-stacks --stack-name pedidos360-rds \
  --query 'Stacks[0].Outputs' --output table
```

Crear las tres bases (desde una instancia dentro de la VPC o con un contenedor
`postgres:16` que tenga acceso al security group):

```bash
export PGPASSWORD='<password-fuerte>'
HOST=<endpoint-de-rds>
docker run --rm -e PGPASSWORD postgres:16 \
  psql "host=$HOST port=5432 user=postgres dbname=postgres sslmode=require" \
  -c "CREATE DATABASE users_db;" \
  -c "CREATE DATABASE catalog_db;" \
  -c "CREATE DATABASE orders_db;"
```

Luego, en el task definition de ECS (o en el `.env` de EC2), reemplaza `DB_HOST`
por `DB_URL` en cada microservicio:

```yaml
- Name: DB_URL
  Value: jdbc:postgresql://<endpoint>:5432/users_db?sslmode=require
```

`users`, `catalog` y `orders` usan el mismo `DB_USER`/`DB_PASSWORD`; cambia solo el
nombre de la base en la URL. Si no defines `DB_URL`, se sigue usando
`DB_HOST`/`DB_PORT`/`DB_NAME`, por lo que el entorno local no cambia.

> RDS no está incluido en el stack principal a propósito: el laboratorio de AWS
> Academy tiene cuotas y permisos limitados, y el stack de 7 contenedores debe poder
> desplegarse sin depender de RDS. La plantilla es el camino para la entrega final.

## GitHub Actions (CI/CD con credenciales del laboratorio)

El workflow [`.github/workflows/deploy.yml`](../../.github/workflows/deploy.yml) se
ejecuta:

- en cada **push a `dev`** y en **Pull Requests**: corre los tests de los 6 módulos
  Maven y compila la SPA (`tsc + vite`).
- en **push a `dev`** y en **`workflow_dispatch`**: además construye las 7 imágenes,
  las sube a ECR y ejecuta `deploy/aws/deploy.sh` (CloudFormation + ECS).

### Secrets necesarios

En GitHub: **Settings → Secrets and variables → Actions → New repository secret**.

| Secret | Obligatorio | Contenido |
|---|---|---|
| `AWS_ACCESS_KEY_ID` | sí | `AWS Details → Access key` del Learner Lab |
| `AWS_SECRET_ACCESS_KEY` | sí | `AWS Details → Secret key` |
| `AWS_SESSION_TOKEN` | sí | `AWS Details → Session token` |
| `AWS_REGION` | no | Por defecto `us-east-1` |
| `DB_USER` | no | Por defecto `postgres` |
| `DB_PASSWORD` | sí | Clave de PostgreSQL (mínimo 8 caracteres) |
| `JWT_SECRET` | sí | Clave HS512 (mínimo 64 caracteres) |
| `AZURE_CLIENT_ID` | sí | App registration de Microsoft Entra |
| `AZURE_CLIENT_SECRET` | sí | Secreto de la app de Azure |
| `AZURE_TENANT_ID` | sí | Tenant de Azure |
| `AZURE_ADMIN_DOMAIN` | no | Por defecto `duocuc.cl` |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | no | Login con Google |
| `RABBITMQ_USER` | no | Por defecto `pedidos360` |
| `RABBITMQ_PASSWORD` | sí | Clave AMQP del cluster (mínimo 8) |
| `RABBITMQ_ERLANG_COOKIE` | no | Cookie del cluster |
| `ADMIN_CIDR` | no | CIDR con acceso a la consola RabbitMQ; si falta queda `0.0.0.0/0` |
| `KEY_NAME` | no | Key pair EC2; por defecto `vockey` |
| `RABBITMQ_INSTANCE_TYPE` | no | Por defecto `t3.large` |
| `AMI_ID` | no | AMI concreta; recomendable para evitar que la AMI `current` de SSM reemplace la instancia |

> **Credenciales temporales**: las de AWS Academy caducan (normalmente en unas horas).
> Antes de cada ejecución hay que actualizar `AWS_ACCESS_KEY_ID`,
> `AWS_SECRET_ACCESS_KEY` y `AWS_SESSION_TOKEN` en los secrets. Si el workflow falla
> con `ExpiredToken`, es exactamente eso: renueva las tres y vuelve a lanzarlo.
>
> El workflow **no** guarda secretos en el repo: los inyecta como variables de entorno
> solo en el job de despliegue. `.env`, `labsuser.pem` y `target/` están en
> `.gitignore`.

## Comandos útiles

```bash
# Logs de los contenedores (CloudWatch)
aws logs tail /ecs/pedidos360 --follow

# Estado del servicio ECS
aws ecs describe-services --cluster pedidos360 --services pedidos360-svc

# Salidas (SPA, consola RabbitMQ, Redirect URI)
aws cloudformation describe-stacks --stack-name pedidos360-stack \
  --query 'Stacks[0].Outputs' --output table

# Logs del cluster RabbitMQ (por SSH a la instancia)
ssh -i labsuser.pem ubuntu@<RabbitMQAmqpHost> \
  'cd /opt/pedidos360 && sudo docker compose -f docker-compose.rabbitmq.yml ps'

# Actualizar SOLO la SPA (sin tocar backend)
cd FRONTEND && docker build -f Dockerfile.prod -t pedidos360-frontend:latest . && \
docker tag pedidos360-frontend:latest \
  "$(aws sts get-caller-identity --query Account --output text).dkr.ecr.$(aws configure get region).amazonaws.com/pedidos360-frontend:latest" && \
docker push "$(aws sts get-caller-identity --query Account --output text).dkr.ecr.$(aws configure get region).amazonaws.com/pedidos360-frontend:latest" && \
aws ecs update-service --cluster pedidos360 --service pedidos360-svc --force-new-deployment

# Borrar todo (¡pierde la base de datos!)
aws cloudformation delete-stack --stack-name pedidos360-stack
# (los repos ECR quedan; bórralos con aws ecr delete-repository si quieres)
```

## Notas y limitaciones

- **El API Gateway es el punto de CONTROL**: expone todo el sistema bajo un solo origen
  HTTPS y reenvía al ALB sin reescribir paths. La **autenticación y autorización** siguen
  en el BFF (valida JWT y roles).
- Si quieres que el propio gateway valide el JWT, agrega un authorizer (Lambda que firma
  HS512). No es necesario para el flujo actual.
- La conexión ALB→contenedores es **HTTP** (red privada de la VPC). El cliente siempre
  habla HTTPS (el API Gateway lo termina).
- Si el task se cae, Fargate lo reinicia automáticamente; los datos de la BD son efímeros.
- `deploy.sh` no usa S3 ni CloudFront (permisos restringidos del entorno de práctica).