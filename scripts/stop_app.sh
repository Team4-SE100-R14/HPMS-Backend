#!/bin/bash
# Manual helper script to stop hpms-backend if needed by an administrator.
# Note: Intentionally NOT wired to CodeDeploy's ApplicationStop hook in appspec.yml
# so the old container keeps serving traffic while start_app.sh pre-pulls the new ECR image.
echo "[ManualStop] Stopping hpms-backend container if running..."

if docker ps -q --filter "name=^/hpms-backend$" | grep -q .; then
    docker stop hpms-backend || true
fi

if docker ps -aq --filter "name=^/hpms-backend$" | grep -q .; then
    docker rm hpms-backend || true
fi

echo "[ManualStop] Application stopped."
exit 0
