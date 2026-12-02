#!/bin/sh
# Deploy the latest Wallet API image on the server. Lives in ~/wallet next to compose.yaml and .env.
# The image is built by GitHub Actions; the server never builds or needs the source code.
#   ./deploy.sh                      # pull and restart (IMAGE_TAG in .env, default latest)
set -eu
cd "$(dirname "$0")"

# Refresh compose.yaml, the edge site file and this script from main, so the server never drifts.
raw=https://raw.githubusercontent.com/avinash-p05/wallet-api/main/deploy
curl -fsSL "$raw/compose.yaml" -o compose.yaml.new && mv compose.yaml.new compose.yaml
curl -fsSL "$raw/wallet.caddy" -o wallet.caddy.new && mv wallet.caddy.new wallet.caddy
# Takes effect next run (mv swaps the file; this run keeps reading the old one).
curl -fsSL "$raw/deploy.sh" -o deploy.sh.new && chmod +x deploy.sh.new && mv deploy.sh.new deploy.sh

if ! cmp -s wallet.caddy ~/edge/sites/wallet.caddy; then
  echo "Note: wallet.caddy changed. Apply it: cp wallet.caddy ~/edge/sites/ && ~/edge/reload.sh"
fi

docker compose pull
docker compose up -d --no-build --remove-orphans
docker image prune -f > /dev/null

echo "Waiting for Wallet API to report healthy..."
for _ in $(seq 1 60); do
  id=$(docker compose ps -q app)
  if [ "$(docker inspect "$id" --format '{{.State.Health.Status}}')" = healthy ]; then
    echo "Wallet API is up: $(docker inspect "$id" --format '{{.Config.Image}} (commit {{index .Config.Labels "org.opencontainers.image.revision"}})')"
    exit 0
  fi
  sleep 3
done
echo "Wallet API did not become healthy in 3 minutes; check: docker compose logs --tail=100 app" >&2
exit 1
