#!/bin/bash
echo "[ValidateService] Validating backend health endpoint..."

MAX_RETRIES=30
COUNT=0

while [ $COUNT -lt $MAX_RETRIES ]; do
    HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" http://localhost:8080/actuator/health || echo "000")
    if [ "$HTTP_CODE" = "200" ]; then
        echo "[ValidateService] Health check passed (HTTP 200 OK)."
        exit 0
    fi
    echo "[ValidateService] Waiting for application to start... (Attempt $((COUNT + 1))/$MAX_RETRIES, status: $HTTP_CODE)"
    COUNT=$((COUNT + 1))
    sleep 5
done

echo "[ValidateService] Health check failed after $MAX_RETRIES attempts."
docker logs --tail 50 hpms-backend || true
exit 1
