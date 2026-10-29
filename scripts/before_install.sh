#!/bin/bash
set -e
echo "[BeforeInstall] Preparing host environment..."

# Ensure destination directory exists
mkdir -p /var/www/hpms-backend

# Ensure Docker service is running
systemctl is-active --quiet docker || systemctl start docker

# Clean up dangling images to free disk space on t3.micro
docker image prune -f || true

echo "[BeforeInstall] Preparation complete."
