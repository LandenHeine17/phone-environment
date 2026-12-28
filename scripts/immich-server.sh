#!/bin/bash
# Starts a real Immich of its own with Docker (for tests only), and fills it: an album called
# "Wallpapers" with this many photos, a video-free library, one photo in the trash and one outside the
# album. Writes the address and throwaway keys to immich.env.
# Usage: immich-server.sh v4.0.1 how-many-photos
set -eu
V=$1; N=$2
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p immich && cd immich
curl -fsSL --retry 3 -o docker-compose.yml "https://raw.githubusercontent.com/immich-app/immich/$V/docker/docker-compose.yml"
cat > .env <<X
UPLOAD_LOCATION=./library
DB_DATA_LOCATION=./postgres
IMMICH_VERSION=$V
DB_PASSWORD=postgres
DB_USERNAME=postgres
DB_DATABASE_NAME=immich
X
for _ in 1 2 3; do docker compose up -d --quiet-pull immich-server redis database && break; sleep 10; done
for i in $(seq 90); do curl -fsS http://localhost:2283/api/server/ping > /dev/null 2>&1 && break; sleep 2; done
curl -fsS http://localhost:2283/api/server/version || { docker compose logs --tail 60; exit 1; }
cd ..
python3 -m pip install -q pillow requests 2>&1 | tail -1
python3 "$HERE/immich-fill.py" "$N"
