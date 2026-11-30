#!/bin/bash
# ---------------------------------------------------------------------------
# User data de EC2 (Ubuntu 24.04): instala Docker, clona el repo y levanta la
# plataforma Kafka de Pedidos360 (docker-compose.kafka.yml). Se ejecuta una sola
# vez, como root, al crear la instancia. Log: /var/log/cloud-init-output.log
# ---------------------------------------------------------------------------
set -euxo pipefail

REPO_URL="https://github.com/chmodVicee/project-cloud-native.git"
BRANCH="dev"
APP_DIR="/opt/pedidos360"

# Swap de 2GB: el build Maven de la imagen del microservicio corre junto a los
# 3 brokers y en una instancia de 4GB puede quedarse sin memoria.
if [ ! -f /swapfile ]; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# Docker Engine + plugins compose y buildx (script oficial de Docker)
curl -fsSL https://get.docker.com | sh
usermod -aG docker ubuntu

git clone --branch "$BRANCH" "$REPO_URL" "$APP_DIR"
chown -R ubuntu:ubuntu "$APP_DIR"
cd "$APP_DIR"

# IP pública de la instancia (IMDSv2): los brokers la anuncian a los clientes
# que se conectan desde fuera de Docker por los puertos 9092-9094.
TOKEN=$(curl -sX PUT "http://169.254.169.254/latest/api/token" -H "X-aws-ec2-metadata-token-ttl-seconds: 300")
PUBLIC_IP=$(curl -s -H "X-aws-ec2-metadata-token: $TOKEN" http://169.254.169.254/latest/meta-data/public-ipv4)
echo "KAFKA_PUBLIC_HOST=${PUBLIC_IP}" > .env

docker compose -f docker-compose.kafka.yml up -d --build
