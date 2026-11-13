#!/usr/bin/env bash
# Baut das Image per Jib und pusht es nach nexus-docker.intentus.de, Tag = kurzer Git-Commit.
# Zugangsdaten kommen aus "docker login nexus-docker.intentus.de" (Credential-Store), nie aus dem Repo.
# Mit --local wird nur ins lokale Docker gebaut (kein Push).
set -euo pipefail
cd "$(dirname "$0")/.."

TAG="$(git rev-parse --short HEAD)"
if [[ -n "$(git status --porcelain)" ]]; then TAG="${TAG}-dirty"; fi

if [[ "${1:-}" == "--local" ]]; then
	./mvnw -q -DskipTests package jib:dockerBuild -Djib.to.tags="$TAG"
else
	./mvnw -q -DskipTests package jib:build -Djib.to.tags="$TAG"
fi
echo "Image gebaut: nexus-docker.intentus.de/electrobox/ebox-backend:${TAG}"
