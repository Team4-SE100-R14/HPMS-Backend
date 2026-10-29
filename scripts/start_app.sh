#!/bin/bash
set -e
echo "[ApplicationStart] Pulling and running container from Amazon ECR..."

cd /var/www/hpms-backend

# Load ECR image metadata from build stage
if [ -f scripts/env.sh ]; then
    source scripts/env.sh
fi

# Fallback AWS Region if not set
AWS_REGION=${AWS_REGION:-ap-southeast-2}

# Authenticate Docker against Amazon ECR using the EC2 IAM Instance Profile
echo "[ApplicationStart] Logging in to Amazon ECR..."
aws ecr get-login-password --region "$AWS_REGION" | docker login --username AWS --password-stdin "$REPOSITORY_URI"

# Pull the fresh production container directly from Amazon ECR
echo "[ApplicationStart] Pulling image: $REPOSITORY_URI:latest ..."
docker pull "$REPOSITORY_URI:latest"

# Run the container with restart policy and port mapping
echo "[ApplicationStart] Starting hpms-backend container..."
docker run -d \
  --name hpms-backend \
  --restart unless-stopped \
  -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  "$REPOSITORY_URI:latest"

echo "[ApplicationStart] Container launched successfully from ECR."
