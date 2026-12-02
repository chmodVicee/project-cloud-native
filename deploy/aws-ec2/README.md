# Plataforma Kafka en la nube (AWS EC2 + Docker Compose)

Levanta en una instancia EC2 el archivo `docker-compose.kafka.yml` del repo:

```
EC2 (Ubuntu 24.04, Docker Compose)
 ├─ zookeeper            2181
 ├─ kafka-1 / 2 / 3      9092 / 9093 / 9094   (cluster de 3 brokers)
 ├─ kafka-ui             8086                 (consola web)
 └─ ms-pedidos360-kafka  8888                 (pipeline + prueba de carga)
```

El resto de Pedidos360 (frontend, BFF, microservicios) sigue desplegado en ECS Fargate
([deploy/aws](../aws/README.md)). Este despliegue es solo la plataforma Kafka.

## 1) Crear la instancia (consola de AWS Academy)

En **EC2 → Launch instance**:

| Campo | Valor |
|---|---|
| Name | `pedidos360-kafka` |
| AMI | **Ubuntu Server 24.04 LTS** (x86_64) |
| Instance type | **t3.large** (8GB). Mínimo `t3.medium` (4GB, el script agrega 2GB de swap) |
| Key pair | `vockey` (descarga `labsuser.pem` desde *AWS Details* del Learner Lab) |
| Storage | 20 GiB gp3 |
| Security group | Nuevo, con las reglas de la tabla de abajo |
| Advanced details → **User data** | Pegar el contenido de [`user-data.sh`](user-data.sh) |

Reglas de entrada del security group:

| Puerto | Origen | Para qué |
|---|---|---|
| 22 | My IP | SSH |
| 8086 | My IP | Kafka UI (no tiene login: no la abras a `0.0.0.0/0`) |
| 8888 | My IP | Endpoints del microservicio |
| 9092-9094 | My IP | *(Opcional)* clientes Kafka desde tu PC |

> `user-data.sh` clona la rama `dev`. Si la rama con estos cambios aún no está
> mergeada, cambia `BRANCH` en el script antes de pegarlo. Si el repo es privado,
> el `git clone` falla: clónalo a mano por SSH con un token (paso 3).

## 2) Esperar el arranque (~5-8 minutos)

El script instala Docker, construye la imagen del microservicio y levanta los
contenedores. Para seguirlo por SSH:

```bash
ssh -i labsuser.pem ubuntu@<IP_PUBLICA>
sudo tail -f /var/log/cloud-init-output.log      # termina con los contenedores "Started"
cd /opt/pedidos360 && docker compose -f docker-compose.kafka.yml ps
```

Los 3 brokers deben aparecer `healthy`.

## 3) (Si el clone falló) Levantar a mano

```bash
cd /opt && sudo git clone -b <rama> https://<usuario>:<token>@github.com/chmodVicee/project-cloud-native.git pedidos360
cd /opt/pedidos360
echo "KAFKA_PUBLIC_HOST=$(curl -s ifconfig.me)" | sudo tee .env
sudo docker compose -f docker-compose.kafka.yml up -d --build
```

## 4) Qué mostrar en la presentación

1. **Docker Compose corriendo en la nube**: por SSH,
   `docker compose -f docker-compose.kafka.yml ps` muestra zookeeper, los 3 brokers,
   kafka-ui y el microservicio arriba en la instancia EC2.
2. **Kafka UI** en `http://<IP_PUBLICA>:8086`:
   - *Brokers*: 3 brokers en línea.
   - *Topics*: `pedidos-eventos` y `pedidos-alertas` con **3 particiones y
     replication factor 3** (los crea el microservicio al arrancar). Para mostrar la
     creación en vivo: *Topics → Add a Topic*, `Number of partitions = 3`,
     `Replication Factor = 3`, `min.insync.replicas = 2`.
3. Enviar eventos y verlos en *Topics → Messages* (comandos en
   [README-kafka.md](../../README-kafka.md#demo-de-la-presentación), cambiando
   `localhost` por la IP pública).

## Notas

- Al reiniciar el Learner Lab la instancia se detiene y la **IP pública cambia**.
  Los contenedores vuelven solos (`restart: unless-stopped`); solo si usas clientes
  externos por 9092-9094 actualiza `KAFKA_PUBLIC_HOST` en `/opt/pedidos360/.env` y
  ejecuta `docker compose -f docker-compose.kafka.yml up -d`.
- Para apagar todo: `docker compose -f docker-compose.kafka.yml down` (o terminar la
  instancia para no consumir créditos).
