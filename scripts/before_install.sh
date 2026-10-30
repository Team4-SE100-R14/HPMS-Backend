#!/bin/bash
set -e
echo "[BeforeInstall] Preparing host environment for backend container..."

# Ensure Docker service is running
systemctl is-active --quiet docker || systemctl start docker

# Prepare destination directory without touching the running hpms-backend container
mkdir -p /var/www/hpms-backend
rm -rf /var/www/hpms-backend/scripts

echo "[BeforeInstall] Preparation complete (existing container kept alive during pull)."
