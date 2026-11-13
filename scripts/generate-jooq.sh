#!/usr/bin/env bash
# Generiert den jOOQ-Code (src/main/jooq) neu aus src/main/resources/db/legacy-schema.sql.
# Startet dafür eine temporäre Postgres im Container, lädt das Schema und entfernt den Container danach wieder.
# Nur nötig, wenn sich die Legacy-Schemadatei geändert hat (bis zur Abschaltung von Drupal eingefroren).
set -euo pipefail
cd "$(dirname "$0")/.."

IMAGE="${POSTGRES_IMAGE:-postgres:17.5}"
NAME="ebox-jooq-codegen-$$"
PORT="${CODEGEN_PORT:-35433}"
PASS="codegen"

cleanup() { docker rm -f "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT

docker run -d --name "$NAME" -p "127.0.0.1:${PORT}:5432" \
	-e POSTGRES_USER=mt -e POSTGRES_PASSWORD="$PASS" -e POSTGRES_DB=legacy \
	-v "$PWD/src/main/resources/db/legacy-schema.sql:/docker-entrypoint-initdb.d/01-schema.sql:ro" \
	"$IMAGE" >/dev/null

echo "Warte auf Postgres mit geladenem Schema ..."
for _ in $(seq 1 120); do
	if docker logs "$NAME" 2>&1 | grep -q "PostgreSQL init process complete"; then break; fi
	sleep 1
done
until docker exec "$NAME" pg_isready -U mt -d legacy -h 127.0.0.1 >/dev/null 2>&1; do sleep 1; done

./mvnw -q -Pjooq-codegen generate-sources \
	-Djooq.jdbc.url="jdbc:postgresql://127.0.0.1:${PORT}/legacy" \
	-Djooq.jdbc.user=mt -Djooq.jdbc.password="$PASS"

echo "jOOQ-Code generiert unter src/main/jooq"
