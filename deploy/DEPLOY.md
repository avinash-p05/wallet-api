# Deploying Wallet API

Wallet API runs on the shared server as one app module:

```
internet -> edge-caddy (~/edge, TLS, rate limits, CrowdSec)
              -> wallet-api:8080          app container: Swagger UI at /, API at /accounts, /transfers
              on network app-wallet, with
                   platform-postgres      database "wallet", role "wallet" (Flyway creates the schema)
```

GitHub Actions runs the tests and builds `ghcr.io/avinash-p05/wallet-api:{latest,<sha>}` on every
push to `main`. The server only pulls it.

## One-time setup

```sh
# 1. Private network, joined live by the shared services
#    (also listed in ~/platform/compose.yaml and ~/edge/compose.yaml, so it survives a recreate)
docker network create app-wallet
docker network connect app-wallet edge-caddy
docker network connect app-wallet platform-postgres

# 2. Database
APP_DB_PASSWORD=<DB_PASSWORD> ~/platform/create-app-db.sh wallet

# 3. App folder = this repo's deploy/ folder: compose.yaml, deploy.sh, wallet.caddy (+ .env)
mkdir ~/wallet && cd ~/wallet
curl -fsSLO https://raw.githubusercontent.com/avinash-p05/wallet-api/main/deploy/deploy.sh && chmod +x deploy.sh
echo DB_PASSWORD=<DB_PASSWORD> > .env && chmod 600 .env
./deploy.sh                 # downloads compose.yaml and wallet.caddy, pulls the image, starts it

# 4. Site on the edge proxy (DNS: wallet-api-app.duckdns.org -> the server)
cp wallet.caddy ~/edge/sites/ && ~/edge/reload.sh
```

## Updating and rolling back

```sh
cd ~/wallet && ./deploy.sh                     # latest image
echo IMAGE_TAG=<sha> >> .env && ./deploy.sh    # a specific commit
```

## Notes

- The API is a public demo with no auth. The edge limits POSTs to 60 per minute per IP on top of
  the gateway limits, and hides every actuator endpoint except `/actuator/health`.
- The database is in the nightly platform backup with every other app.
- Steady use is about 250 MB RAM (container limit 640 MB).
