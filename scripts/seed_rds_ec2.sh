#!/bin/bash
# ==============================================================================
# HPMS Backend: Seed & Migration Execution Script on EC2 Host
# ==============================================================================
# This script is designed to run directly on the Backend EC2 instance inside
# the AWS VPC, securely executing Flyway migrations and baseline seeds against
# the private Amazon RDS PostgreSQL database.
# ==============================================================================
set -euo pipefail

echo "============================================================"
echo "HPMS Database Migration & Seeding Runner (EC2 Host)"
echo "============================================================"

# 1. Ensure PostgreSQL client is installed
if ! command -v psql &> /dev/null; then
    echo "[1/6] Installing PostgreSQL 16 client..."
    dnf install -y postgresql16
else
    echo "[1/6] PostgreSQL client is already installed."
fi

# 2. Configure Database & AWS Environment Coordinates
export PGHOST="${RDS_HOST:-hpms-prod-postgres.clucys0s28fk.ap-southeast-2.rds.amazonaws.com}"
export PGPORT="${RDS_PORT:-5432}"
export PGDATABASE="${RDS_DB:-hpms}"
export PGUSER="${RDS_USER:-hpms_admin}"
export PGSSLMODE="${RDS_SSLMODE:-require}"
export AWS_REGION="${AWS_REGION:-ap-southeast-2}"

echo "[2/6] Retrieving database password from AWS SSM Parameter Store..."
export PGPASSWORD=$(aws ssm get-parameter --name "/hpms/prod/db/password" --with-decryption --query "Parameter.Value" --output text --region "$AWS_REGION")

# 3. Ensure Flyway schema history table exists
echo "[3/6] Initializing Flyway schema history table..."
psql -v ON_ERROR_STOP=1 << 'EOF'
CREATE TABLE IF NOT EXISTS flyway_schema_history (
    installed_rank INT NOT NULL,
    version VARCHAR(50),
    description VARCHAR(200) NOT NULL,
    type VARCHAR(20) NOT NULL,
    script VARCHAR(1000) NOT NULL,
    checksum INT,
    installed_by VARCHAR(100) NOT NULL,
    installed_on TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    execution_time INT NOT NULL,
    success BOOLEAN NOT NULL,
    CONSTRAINT flyway_schema_history_pk PRIMARY KEY (installed_rank)
);
EOF

# Determine migration & seed script locations
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_DIR="${SCRIPT_DIR}/../src/main/resources/db"

if [ ! -d "${BASE_DIR}/migration" ]; then
    BASE_DIR="${SCRIPT_DIR}"
fi

# 4. Execute versioned migrations in order
echo "[4/6] Executing Flyway schema migrations in order..."
RANK=$(psql -t -A -c "SELECT COALESCE(MAX(installed_rank), 0) + 1 FROM flyway_schema_history;")

for file in $(ls -1 "${BASE_DIR}/migration"/V*.sql 2>/dev/null | sort); do
    filename=$(basename "$file")
    version=$(echo "$filename" | sed -E 's/^V([0-9]+)__.*/\1/')
    desc=$(echo "$filename" | sed -E 's/^V[0-9]+__([^.]+)\.sql/\1/' | tr '_' ' ')
    
    ALREADY_INSTALLED=$(psql -t -A -c "SELECT count(*) FROM flyway_schema_history WHERE version = '$version';")
    if [ "$ALREADY_INSTALLED" -gt 0 ]; then
        echo " -> Migration $filename already executed. Skipping."
    else
        echo " -> Applying migration: $filename ($desc)..."
        START_TIME=$(date +%s)
        psql -v ON_ERROR_STOP=1 -f "$file"
        END_TIME=$(date +%s)
        EXEC_TIME=$(( (END_TIME - START_TIME) * 1000 ))
        if [ "$EXEC_TIME" -le 0 ]; then EXEC_TIME=50; fi
        
        psql -v ON_ERROR_STOP=1 -c "INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, installed_by, execution_time, success) VALUES ($RANK, '$version', '$desc', 'SQL', '$filename', '$PGUSER', $EXEC_TIME, TRUE);"
        RANK=$((RANK + 1))
    fi
done

# 5. Execute development / baseline seeds
echo "[5/6] Executing seed scripts..."
for file in $(ls -1 "${BASE_DIR}/seed"/*.sql 2>/dev/null | sort); do
    filename=$(basename "$file")
    echo " -> Seeding data: $filename..."
    psql -v ON_ERROR_STOP=1 -f "$file"
done

# 6. Verify table counts
echo "[6/6] Verifying database records in RDS..."
psql << 'EOF'
SELECT 'department' AS table_name, count(*) AS total_rows FROM department
UNION ALL
SELECT 'user_account', count(*) FROM user_account
UNION ALL
SELECT 'medical_staff', count(*) FROM medical_staff
UNION ALL
SELECT 'patient', count(*) FROM patient
UNION ALL
SELECT 'health_record', count(*) FROM health_record
UNION ALL
SELECT 'flyway_schema_history', count(*) FROM flyway_schema_history;
EOF

echo "============================================================"
echo "All migrations and seeds successfully executed against RDS!"
echo "============================================================"

