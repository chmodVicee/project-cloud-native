#!/bin/bash
# ---------------------------------------------------------------------------
# User data / bootstrap del cluster RabbitMQ (3 nodos) en una instancia EC2
# Ubuntu 24.04. Instala Docker, clona el repo y levanta
# docker-compose.rabbitmq.yml.
#
# Variables de entorno:
#   RABBITMQ_USER            usuario AMQP (default: pedidos360)
#   RABBITMQ_PASSWORD        obligatoria
#   RABBITMQ_ERLANG_COOKIE   cookie del cluster (default: pedidos360-cluster-cookie)
#   REPO_URL                 repo a clonar (default: GitHub de Pedidos360)
#   BRANCH                   rama a usar (default: dev)
#
# Log: /var/log/cloud-init-output.log
#
# Para usarlo como User data en la consola de EC2, agrega estas lineas al
# principio (el user data no hereda variables de tu shell):
#   export RABBITMQ_PASSWORD='...'
#   export RABBITMQ_ERLANG_COOKIE='...'
#   export RABBITMQ_USER='pedidos360'
# ---------------------------------------------------------------------------
set -euo pipefail

REPO_URL="${REPO_URL:-https://github.com/chmodVicee/project-cloud-native.git}"
BRANCH="${BRANCH:-dev}"
APP_DIR="/opt/pedidos360"

# La instancia debe tener salida a Internet antes de instalar Docker.
online=0
for _ in $(seq 1 60); do
  if curl -fsS --max-time 5 -o /dev/null https://get.docker.com; then
    online=1
    break
  fi
  sleep 5
done
if [ "$online" -ne 1 ]; then
  echo "ERROR: la instancia no tiene salida a Internet" >&2
  exit 1
fi

RABBITMQ_USER="${RABBITMQ_USER:-pedidos360}"
: "${RABBITMQ_PASSWORD:?falta RABBITMQ_PASSWORD}"
RABBITMQ_ERLANG_COOKIE="${RABBITMQ_ERLANG_COOKIE:-pedidos360-cluster-cookie}"

# 1 GB de swap: el host corre 3 nodos RabbitMQ y el arranque de Docker.
if [ ! -f /swapfile ]; then
  fallocate -l 1G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# Docker Engine + plugin compose.
if ! command -v docker >/dev/null 2>&1; then
  curl -fsSL https://get.docker.com | sh
fi
systemctl enable --now docker
usermod -aG docker ubuntu || true

if ! command -v git >/dev/null 2>&1; then
  apt-get update -y
  apt-get install -y git
fi

# Repo con el compose y la configuracion del cluster.
if [ -d "$APP_DIR/.git" ]; then
  git -C "$APP_DIR" fetch --all
  git -C "$APP_DIR" checkout "$BRANCH"
  git -C "$APP_DIR" pull --ff-only
else
  git clone --branch "$BRANCH" "$REPO_URL" "$APP_DIR"
fi
chown -R ubuntu:ubuntu "$APP_DIR"

# Credenciales del cluster (mismas para los 3 nodos).
{
  echo "RABBITMQ_USER=${RABBITMQ_USER}"
  echo "RABBITMQ_PASSWORD=${RABBITMQ_PASSWORD}"
  echo "RABBITMQ_ERLANG_COOKIE=${RABBITMQ_ERLANG_COOKIE}"
} > "$APP_DIR/.env"
chmod 600 "$APP_DIR/.env"

cd "$APP_DIR"
docker compose -f docker-compose.rabbitmq.yml up -d
docker compose -f docker-compose.rabbitmq.yml ps
