# Wallet API

[![CI](https://github.com/avinash-p05/wallet-api/actions/workflows/ci.yml/badge.svg)](https://github.com/avinash-p05/wallet-api/actions/workflows/ci.yml)

A small wallet service. Accounts hold a balance in **paise** and money moves between them.
Java 25, Spring Boot 4, PostgreSQL 17.

**Live demo:** https://wallet-api-app.duckdns.org (interactive Swagger UI)

Try it in a minute: open the link, then use **Try it out** on each step:
1. `POST /accounts` twice to create two accounts, and copy their `id`s.
2. `POST /accounts/{id}/deposits` with `{"amountPaise": 10000}` (₹100) into the first account.
3. `POST /transfers` 2500 paise from the first account to the second, then `GET /accounts/{id}` to see both balances.
4. Transfer more than the remaining balance: refused with `422 INSUFFICIENT_FUNDS`, and nothing changes.
5. Repeat a transfer with the same `Idempotency-Key`: you get the original response back
   (`Idempotent-Replayed: true`), and the money moves only once.

It's a public demo with no authentication, so please don't enter real personal data.

## Run it

```bash
docker compose up --build
```

Open `http://localhost:8080`, which redirects to the interactive **Swagger UI**
(OpenAPI spec at `/v3/api-docs`). Data lives in a Docker volume, so it survives restarts.
`docker compose down -v` wipes it.

**Tests** need JDK 25 and a running Docker daemon (Testcontainers starts a real Postgres):

```bash
./mvnw test
```

## API

| Method | Path                      | Body                                          | Success |
|--------|---------------------------|-----------------------------------------------|---------|
| POST   | `/accounts`               | `{"ownerName": "Asha"}`                       | 201     |
| GET    | `/accounts/{id}`          |                                               | 200     |
| POST   | `/accounts/{id}/deposits` | `{"amountPaise": 10000}`                      | 200     |
| POST   | `/transfers`              | `{"fromAccountId", "toAccountId", "amountPaise"}` | 201 |

All `POST`s accept an optional `Idempotency-Key` header.

Errors use [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem JSON with a machine-readable `code`:

| Status | When |
|--------|------|
| 400 | Invalid input: amount not a positive integer, same source and destination, bad UUID, bad key |
| 404 | Account not found |
| 422 | `INSUFFICIENT_FUNDS`, or `IDEMPOTENCY_KEY_REUSED` with a different body |

```bash
A=$(curl -s -XPOST localhost:8080/accounts -H 'Content-Type: application/json' -d '{"ownerName":"Asha"}' | jq -r .id)
B=$(curl -s -XPOST localhost:8080/accounts -H 'Content-Type: application/json' -d '{"ownerName":"Ravi"}' | jq -r .id)
curl -s -XPOST localhost:8080/accounts/$A/deposits -H 'Content-Type: application/json' -d '{"amountPaise":10000}'
curl -s -XPOST localhost:8080/transfers -H 'Content-Type: application/json' -H 'Idempotency-Key: t-1' \
     -d "{\"fromAccountId\":\"$A\",\"toAccountId\":\"$B\",\"amountPaise\":2500}"
curl -s localhost:8080/accounts/$A
```

## How it stays correct

**Money is an integer.** Balances and amounts are `BIGINT` paise. JSON input is strict: `100.5` and `"100"` are
rejected rather than silently coerced. Amounts must be in `1 … 100 crore rupees`.

**No overdraft, even under concurrency.** A transfer runs in one transaction:

1. `SELECT … WHERE id IN (from, to) ORDER BY id FOR UPDATE` locks both rows.
2. The balance check happens **while holding the lock**, so two parallel transfers can't both spend the same paise.
3. Debit, credit, and insert the transfer and two ledger entries.

The rows are locked in primary-key order, so A→B and B→A running at the same moment can't deadlock.
As a backstop, the table has `CHECK (balance_paise >= 0)`, so even a bug in the code can't store a negative balance.

**Every change is in a ledger.** `ledger_entries` is append-only. For every account,
`balance_paise == SUM(ledger_entries.amount_paise)`. The tests assert this.

**Idempotency.** A request with an `Idempotency-Key` claims the key with `INSERT … ON CONFLICT DO NOTHING`
**inside the same transaction** as the money movement, then stores the response there too.
- A retry gets the original response back, with the `Idempotent-Replayed: true` header.
- If duplicates arrive at the same instant, Postgres blocks the second insert on the unique index until the
  first one commits. The second then replays the stored result, so money moves exactly once.
- A refused transfer is remembered as refused. Retrying it after a deposit doesn't quietly turn it into a success.
- If the transaction rolls back (crash, DB error), the key is released too, so the client can safely retry.
- Reusing a key with a different body is rejected with 422.

## Tests

The integration tests boot the real app on a random port and call it over HTTP against a real Postgres. 24 tests in total:

- `WalletApiTest`: a successful transfer, a **refused transfer that would go below zero**, exact-balance transfer,
  validation (zero, negative, fractional, string, overflow), 404s.
- `IdempotencyTest`: sequential and **concurrent** duplicate requests move money once; a reused key with a different body is rejected.
- `ConcurrentTransferTest`:
  - 1,000 random transfers between 8 accounts from 32 threads. The total money is unchanged,
    no balance is negative, every balance matches its ledger, and no request returns 5xx.
  - 50 parallel transfers of 10 paise from an account holding 100: exactly 10 succeed.

**I checked that these tests catch a real bug:** with the `FOR UPDATE` lock removed, both concurrency
tests fail. 437 of the 1,000 transfers hit the DB `CHECK` constraint and returned errors.

## Layout

```
account/      Account model, repository, ledger, service, controller
transfer/     Transfer service (locking + checks) and controller
idempotency/  IdempotentExecutor: owns the transaction and the Idempotency-Key logic
common/       Error type, RFC 9457 handler, money limits, OpenAPI config
db/migration/ Flyway schema
```

I used plain SQL through Spring `JdbcClient` instead of JPA, so the locking and the conditional writes
are visible in the code rather than hidden behind an ORM.

## Deployment

The live demo runs on my own VPS, on a small shared platform I set up so each of my projects deploys
on its own without touching the others:

- **Edge:** one Caddy gateway for every app. It handles HTTPS (Let's Encrypt), CrowdSec IP bans and
  per-IP rate limits. For this API it also caps `POST`s at 60 per minute per IP and hides every actuator
  endpoint except `/actuator/health`, because the demo has no authentication.
- **Platform:** a shared PostgreSQL 17 where each app gets its own database and role, included in nightly
  off-site backups.
- **This app:** a single container on its own private Docker network, shared only with the gateway
  and Postgres. It publishes no ports to the host.

GitHub Actions runs the tests on every push and pushes the image to `ghcr.io/avinash-p05/wallet-api`.
The server never builds: `./deploy.sh` pulls the image, restarts the app and waits for the health check.
Setup and rollback steps are in [`deploy/DEPLOY.md`](deploy/DEPLOY.md).

## What I'd change next

- **Add authentication (the main one).** Right now anyone who knows an account's ID can deposit into it or
  transfer out of it. That's fine for a demo but not for a real wallet. I'd tie each account to an owner and
  only let that owner move money out.
- **Make the ledger fully double-entry.** Today a deposit creates money from nowhere: one ledger line with no
  opposite side. I'd add a system "external funding" account so every movement is two entries that sum to zero.
  The whole book could then be checked with a single `SUM() = 0`.
- **Scope and expire idempotency keys.** Keys are global and kept forever. With authentication they should be
  scoped per client, with a TTL (for example 24h) and a cleanup job.
- **Hot accounts.** Row locking makes all transfers out of one very busy account (say, a merchant) run one at a time.
  That's fine at this size. At scale I'd look at sharded sub-balances or queued settlement for those accounts.
- Also missing for production: per-client rate limiting (the demo only has per-IP limits at the proxy),
  transfer history and ledger endpoints with pagination, and metrics.

## How I built it

I built this with Claude Code as the coding agent (the brief suggested Codex). I had it plan from the brief first.
It suggested TypeScript + SQLite, and I pushed back to Spring Boot + Postgres for real multi-threaded concurrency
and proper transactions. I didn't take its tests on trust: removing the row lock makes the concurrency tests fail,
which shows they really guard the behaviour. For deployment, it packaged the API as another app on my existing
server (gateway, shared Postgres, CI). When the first CI run failed, it traced the cause to `mvnw` not being
executable in git because I'd committed from Windows.
