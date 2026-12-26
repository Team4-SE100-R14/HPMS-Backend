#!/bin/bash
set -e
echo "[ApplicationStart] Pre-pulling new backend image while existing container stays online..."

cd /var/www/hpms-backend

# Load ECR image metadata generated during CodeBuild
if [ -f scripts/env.sh ]; then
    source scripts/env.sh
fi

AWS_REGION=${AWS_REGION:-ap-southeast-2}
IMAGE_TAG=${IMAGE_TAG:-latest}
TARGET_IMAGE="${REPOSITORY_URI}:${IMAGE_TAG}"
CONTAINER_NAME="hpms-backend"

# 1. Authenticate Docker against Amazon ECR using the EC2 IAM Instance Profile (IMDSv2)
echo "[ApplicationStart] Logging in to Amazon ECR via EC2 Instance Profile..."
aws ecr get-login-password --region "$AWS_REGION" | docker login --username AWS --password-stdin "$REPOSITORY_URI"

# 2. Pre-pull the fresh production container BEFORE stopping the running container
# If pull fails, `set -e` aborts here and the old container continues serving traffic uninterrupted.
echo "[ApplicationStart] Pre-pulling image: $TARGET_IMAGE ..."
docker pull "$TARGET_IMAGE"

# 3. Load host-level environment configuration if present
ENV_FILE_FLAG=""
if [ -f /var/www/hpms-backend/.env ]; then
    echo "[ApplicationStart] Detected /var/www/hpms-backend/.env. Sourcing and mounting variables..."
    set -a
    source /var/www/hpms-backend/.env 2>/dev/null || true
    set +a
    ENV_FILE_FLAG="--env-file /var/www/hpms-backend/.env"
fi

# 4. Retrieve database credentials and environment coordinates from AWS SSM Parameter Store
echo "[ApplicationStart] Fetching database coordinates and credentials from AWS SSM..."
DB_HOST=$(aws ssm get-parameter --name "/hpms/prod/db/host" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${RDS_HOST:-hpms-prod-postgres.clucys0s28fk.ap-southeast-2.rds.amazonaws.com}")
DB_PORT="${RDS_PORT:-5432}"
DB_NAME="${RDS_DB:-hpms}"
DB_USER="${RDS_USER:-hpms_admin}"
DB_URL="jdbc:postgresql://${DB_HOST}:${DB_PORT}/${DB_NAME}?sslmode=require"

DB_PASSWORD=$(aws ssm get-parameter --name "/hpms/prod/db/password" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION")
JWT_SECRET=$(aws ssm get-parameter --name "/hpms/prod/jwt/secret" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "")

# Additional Auth & Security Parameters from SSM
MFA_ENCRYPTION_KEY=$(aws ssm get-parameter --name "/hpms/prod/auth/mfa_encryption_key" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "")
COOKIE_SECURE=$(aws ssm get-parameter --name "/hpms/prod/auth/cookie_secure" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "false")
PII_ENCRYPTION_KEY=$(aws ssm get-parameter --name "/hpms/prod/pii/encryption_key" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "")
PII_BLIND_INDEX_KEY=$(aws ssm get-parameter --name "/hpms/prod/pii/blind_index_key" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "")
REDIS_HOST=$(aws ssm get-parameter --name "/hpms/prod/redis/host" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "10.0.2.133")
RXCHECK_API_KEY=$(aws ssm get-parameter --name "/hpms/prod/api/rxcheck_key" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${RXCHECK_API_KEY:-}")
ANALYTICS_EXTRACT_TOKEN=$(aws ssm get-parameter --name "/hpms/prod/ai-reporting/hpms-extract-token" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${ANALYTICS_EXTRACT_TOKEN:-}")
AI_REPORT_WEBHOOK_URL=$(aws ssm get-parameter --name "/hpms/prod/ai-reporting/webhook-url" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${AI_REPORT_WEBHOOK_URL:-}")
AI_REPORT_WEBHOOK_TOKEN=$(aws ssm get-parameter --name "/hpms/prod/ai-reporting/webhook-token" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${AI_REPORT_WEBHOOK_TOKEN:-}")
AI_REPORT_CALLBACK_TOKEN=$(aws ssm get-parameter --name "/hpms/prod/ai-reporting/callback-token" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${AI_REPORT_CALLBACK_TOKEN:-}")
AI_REPORT_GOLD_BUCKET=$(aws ssm get-parameter --name "/hpms/prod/ai-reporting/gold-bucket" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "${AI_REPORT_GOLD_BUCKET:-}")

# Paraclinical result files (Amazon S3). The container reaches S3 through the instance role, so no access key is passed.
# The prefix is fixed to "prod": the same bucket is also used from developer machines under "dev", and the backend
# refuses to read or delete any object outside its own prefix. The role needs s3:PutObject, GetObject, DeleteObject,
# AbortMultipartUpload and ListBucketMultipartUploads on arn:aws:s3:::<bucket>/prod/*.
HPMS_S3_BUCKET=$(aws ssm get-parameter --name "/hpms/prod/s3/diagnostic_media_bucket" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || aws ssm get-parameter --name "/hpms/prod/storage/s3_bucket" --query "Parameter.Value" --output text --region "$AWS_REGION" 2>/dev/null || echo "hpms-prod-diagnostic-media-518270655156")
HPMS_S3_PREFIX="prod"

# 5. Fast back-to-back container swap
echo "[ApplicationStart] Image ready on disk. Swapping $CONTAINER_NAME container..."
if docker ps -q --filter "name=^/${CONTAINER_NAME}$" | grep -q .; then
    docker stop "$CONTAINER_NAME"
fi
if docker ps -aq --filter "name=^/${CONTAINER_NAME}$" | grep -q .; then
    docker rm "$CONTAINER_NAME"
fi

# Resolve EC2 Instance ID for unique CloudWatch log stream naming
EC2_TOKEN=$(curl -s -S -X PUT "http://169.254.169.254/latest/api/token" -H "X-aws-ec2-metadata-token-ttl-seconds: 60" 2>/dev/null || true)
if [ -n "$EC2_TOKEN" ]; then
    INSTANCE_ID=$(curl -s -S -H "X-aws-ec2-metadata-token: $EC2_TOKEN" "http://169.254.169.254/latest/meta-data/instance-id" 2>/dev/null || echo "backend")
else
    INSTANCE_ID=$(curl -s -S "http://169.254.169.254/latest/meta-data/instance-id" 2>/dev/null || echo "backend")
fi

docker run -d \
  --name "$CONTAINER_NAME" \
  --restart unless-stopped \
  --log-driver=awslogs \
  --log-opt awslogs-region="$AWS_REGION" \
  --log-opt awslogs-group="/hpms/prod/backend" \
  --log-opt awslogs-stream="${INSTANCE_ID}-spring-boot" \
  --log-opt awslogs-create-group=false \
  --log-opt mode=non-blocking \
  --log-opt max-buffer-size=4m \
  -p 8080:8080 \
  $ENV_FILE_FLAG \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e DB_URL="$DB_URL" \
  -e DB_USERNAME="$DB_USER" \
  -e DB_PASSWORD="$DB_PASSWORD" \
  -e JWT_SECRET="$JWT_SECRET" \
  -e MFA_ENCRYPTION_KEY="$MFA_ENCRYPTION_KEY" \
  -e COOKIE_SECURE="$COOKIE_SECURE" \
  -e PII_ENCRYPTION_KEY="$PII_ENCRYPTION_KEY" \
  -e PII_BLIND_INDEX_KEY="$PII_BLIND_INDEX_KEY" \
  -e PII_BACKFILL_ON_STARTUP="${PII_BACKFILL_ON_STARTUP:-true}" \
  -e REDIS_HOST="$REDIS_HOST" \
  -e AWS_REGION="$AWS_REGION" \
  -e HPMS_S3_BUCKET="$HPMS_S3_BUCKET" \
  -e HPMS_S3_PREFIX="$HPMS_S3_PREFIX" \
  -e RXCHECK_API_KEY="$RXCHECK_API_KEY" \
  -e ANALYTICS_EXTRACT_TOKEN="$ANALYTICS_EXTRACT_TOKEN" \
  -e AI_REPORT_WEBHOOK_URL="$AI_REPORT_WEBHOOK_URL" \
  -e AI_REPORT_WEBHOOK_TOKEN="$AI_REPORT_WEBHOOK_TOKEN" \
  -e AI_REPORT_CALLBACK_TOKEN="$AI_REPORT_CALLBACK_TOKEN" \
  -e AI_REPORT_GOLD_BUCKET="$AI_REPORT_GOLD_BUCKET" \
  "$TARGET_IMAGE"

# 6. Clean up unused old tagged images AFTER new container is running (prevents 8GB EC2 disk exhaustion)
docker image prune -af || true

echo "[ApplicationStart] Backend container swapped and launched ($TARGET_IMAGE)."
