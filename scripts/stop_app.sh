#!/bin/bash
# Stop running container gracefully if it exists
echo "[ApplicationStop] Stopping hpms-backend container if running..."

if docker ps -q --filter "name=hpms-backend" | grep -q .; then
    docker stop hpms-backend
fi

if docker ps -aq --filter "name=hpms-backend" | grep -q .; then
    docker rm hpms-backend
fi

echo "[ApplicationStop] Application stopped."
exit 0
