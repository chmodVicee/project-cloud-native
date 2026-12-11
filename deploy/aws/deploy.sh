#!/usr/bin/env bash
set -euo pipefail

# Despliega Pedidos360 en AWS: sube imagenes y crea la infraestructura
# (EC2 con RabbitMQ, ECS Fargate con SPA+BFF+microservicios, ALB, API Gateway).
#
# Requisitos previos: AWS CLI configurado, .env con los valores de Azure/JWT/
# RabbitMQ, Docker y python3.
#
# Uso: ./deploy.sh [region]
#
# Tambien se puede ejecutar sin .env exportando las variables de entorno
# (asi lo usa el workflow de GitHub Actions).

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
STACK="${STACK_NAME:-pedidos360-stack}"
REGION="${1:-${AWS_REGION:-$(aws configure get region 2>/dev/null || echo us-east-1)}}"

# Lee .env sin ejecutarlo como shell (source): tolera espacios despues del "="
# y valores con $, backticks o #. En CI no existe .env y se usan las variables
# que inyecta el workflow.
load_env_file() {
  local file="$1" line key value
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    [[ "$line" =~ ^[[:space:]]*$ ]] && continue
    [[ "$line" =~ ^[[:space:]]*# ]] && continue
    line="${line#"${line%%[![:space:]]*}"}"
    if [[ "$line" == export\ * ]]; then
      line="${line#export }"
    fi
    [[ "$line" == *=* ]] || continue

    key="${line%%=*}"
    value="${line#*=}"
    # Quita espacios alrededor de la clave y del valor.
    key="${key%"${key##*[![:space:]]}"}"
    value="${value#"${value%%[![:space:]]*}"}"
    value="${value%"${value##*[![:space:]]}"}"
    # Quita comillas envolventes ("..." o '...').
    if [[ ${#value} -ge 2 ]]; then
      case "$value" in
        \"*\") value="${value:1:${#value}-2}" ;;
        \'*\') value="${value:1:${#value}-2}" ;;
      esac
    fi

    if [[ -n "$key" ]]; then
      export "$key=$value"
    fi
  done < "$file"
}

if [[ -f "$ROOT/.env" ]]; then
  load_env_file "$ROOT/.env"
fi

require() {
  if [[ -z "${!1:-}" ]]; then
    echo "ERROR: falta la variable $1 (definela en .env o en el entorno)" >&2
    exit 1
  fi
}

require DB_PASSWORD
require JWT_SECRET
require AZURE_CLIENT_ID
require AZURE_CLIENT_SECRET
require AZURE_TENANT_ID
require RABBITMQ_PASSWORD

# Mismas longitudes minimas que valida CloudFormation: fallar antes de construir
# y subir las 7 imagenes ahorra varios minutos.
if (( ${#DB_PASSWORD} < 8 )); then
  echo "ERROR: DB_PASSWORD debe tener al menos 8 caracteres" >&2
  exit 1
fi
if (( ${#JWT_SECRET} < 64 )); then
  echo "ERROR: JWT_SECRET debe tener al menos 64 caracteres" >&2
  exit 1
fi
if (( ${#RABBITMQ_PASSWORD} < 8 )); then
  echo "ERROR: RABBITMQ_PASSWORD debe tener al menos 8 caracteres" >&2
  exit 1
fi

RABBITMQ_USER="${RABBITMQ_USER:-pedidos360}"
RABBITMQ_ERLANG_COOKIE="${RABBITMQ_ERLANG_COOKIE:-pedidos360-cluster-cookie}"
RABBITMQ_INSTANCE_TYPE="${RABBITMQ_INSTANCE_TYPE:-t3.large}"
KEY_NAME="${KEY_NAME:-vockey}"
BRANCH="${BRANCH:-dev}"
REPO_URL="${REPO_URL:-https://github.com/chmodVicee/project-cloud-native.git}"

# CIDR que puede abrir la consola web de RabbitMQ y el SSH. En local se limita
# a la IP publica de quien despliega; en CI se deja configurable con ADMIN_CIDR.
if [[ -z "${ADMIN_CIDR:-}" ]]; then
  if [[ -n "${CI:-}" ]]; then
    ADMIN_CIDR="0.0.0.0/0"
  else
    IP="$(curl -fsS --max-time 5 https://checkip.amazonaws.com 2>/dev/null | tr -d '[:space:]' || true)"
    if [[ -n "$IP" ]]; then
      ADMIN_CIDR="$IP/32"
    else
      ADMIN_CIDR="0.0.0.0/0"
    fi
  fi
fi

echo "==> Region: $REGION | Stack: $STACK | AdminCidr: $ADMIN_CIDR"

echo "==> Paso 1: construir y subir imagenes a ECR"
"$ROOT/deploy/aws/push-images.sh" "$REGION"

echo "==> Paso 2: desplegar plantilla CloudFormation"
PARAMS=(
  EnvironmentName=pedidos360
  DbUser="${DB_USER:-postgres}"
  DbPassword="$DB_PASSWORD"
  JwtSecret="$JWT_SECRET"
  JwtExpiration="${JWT_EXPIRATION:-86400000}"
  AzureClientId="$AZURE_CLIENT_ID"
  AzureClientSecret="$AZURE_CLIENT_SECRET"
  AzureTenantId="$AZURE_TENANT_ID"
  AzureAdminDomain="${AZURE_ADMIN_DOMAIN:-duocuc.cl}"
  GoogleClientId="${GOOGLE_CLIENT_ID:-}"
  GoogleClientSecret="${GOOGLE_CLIENT_SECRET:-}"
  RabbitMQUser="$RABBITMQ_USER"
  RabbitMQPassword="$RABBITMQ_PASSWORD"
  RabbitMQErlangCookie="$RABBITMQ_ERLANG_COOKIE"
  RabbitMQInstanceType="$RABBITMQ_INSTANCE_TYPE"
  AdminCidr="$ADMIN_CIDR"
  KeyName="$KEY_NAME"
  RepoUrl="$REPO_URL"
  Branch="$BRANCH"
)

# Si el laboratorio bloquea los parametros publicos de SSM, exporta AMI_ID.
if [[ -n "${AMI_ID:-}" ]]; then
  PARAMS+=(AmiId="$AMI_ID")
fi

if ! aws cloudformation deploy \
  --stack-name "$STACK" \
  --template-file "$ROOT/deploy/aws/cloudformation.yaml" \
  --region "$REGION" \
  --no-fail-on-empty-changeset \
  --parameter-overrides "${PARAMS[@]}"; then
  echo "" >&2
  echo "ERROR: el stack $STACK no alcanzo CREATE/UPDATE_COMPLETE." >&2
  echo "Eventos con fallo (el motivo real esta en ResourceStatusReason):" >&2
  aws cloudformation describe-stack-events \
    --stack-name "$STACK" \
    --region "$REGION" \
    --query 'StackEvents[?contains(ResourceStatus, `FAILED`)].[Timestamp,LogicalResourceId,ResourceStatus,ResourceStatusReason]' \
    --output table >&2 || true
  exit 1
fi

echo "==> Paso 3: salidas del stack"
OUT="$(aws cloudformation describe-stacks --stack-name "$STACK" --region "$REGION" --query 'Stacks[0].Outputs' --output json)"

get_output() {
  python3 -c 'import json,sys; d=json.load(sys.stdin); print(next((o["OutputValue"] for o in d if o["OutputKey"] == sys.argv[1]), ""))' "$1" <<<"$OUT"
}

SPA_URL="$(get_output FrontendUrl)"
API_URL="$(get_output ApiGatewayUrl)"
AZURE_URI="$(get_output AzureRedirectUri)"
GOOGLE_URI="$(get_output GoogleRedirectUri)"
RABBIT_URL="$(get_output RabbitMQManagementUrl)"
RABBIT_HOST="$(get_output RabbitMQAmqpHost)"

echo ""
echo "================================================================"
echo " Listo."
echo " SPA (frontend):          $SPA_URL"
echo " API Gateway:             $API_URL"
echo " RabbitMQ (consola):      $RABBIT_URL"
echo " RabbitMQ (AMQP):         $RABBIT_HOST  puertos 5672-5674"
echo " Redirect URI Azure:      $AZURE_URI"
echo " Redirect URI Google:     $GOOGLE_URI"
echo ""
echo " Usuario RabbitMQ:        $RABBITMQ_USER"
echo " Registra el Redirect URI en Azure/Google antes de probar el login."
echo "================================================================"
