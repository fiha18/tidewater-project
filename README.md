# Tidewater

Tidewater-Idempotent Ingest and Merge Service.

## Deployed service

The public Railway service is available at:

```text
https://tidewater-backend-production.up.railway.app
```

Public pages:

- [Swagger UI](https://tidewater-backend-production.up.railway.app/swagger-ui/index.html)
- [Status](https://tidewater-backend-production.up.railway.app/status)
- [Readiness](https://tidewater-backend-production.up.railway.app/actuator/health/readiness)

Use synthetic data only. Reviewer and administrator tokens are Railway secrets and are intentionally not committed here.

## Installation and local setup

Prerequisites: Java 21, Maven, Docker Desktop, and Docker Compose.

```sh
git clone https://github.com/fiha18/tidewater-project.git
cd tidewater-project
git checkout stage-2-member-service-work
cp .env.example .env
docker compose up --build
```

The application runs on `http://localhost:8080`. Flyway creates the PostgreSQL schema during startup. To stop the services while preserving local data:

```sh
docker compose down
```

To intentionally remove the local database volume:

```sh
docker compose down -v
```

## Deployment status

The application runs Flyway migrations at startup, exposes `/` and `/actuator/health/readiness`, and uses synthetic data only. The public status page is available at `/status`. Business endpoints require the configured bearer tokens when the feature profile is enabled.

## Railway deployment

Create a Railway project with a PostgreSQL 16 service, connect this GitHub branch, and deploy with the repository `Dockerfile`. Configure these application variables exactly:

```text
DATABASE_URL=jdbc:postgresql://<private-postgres-host>:5432/<database>
DATABASE_USERNAME=<postgres-user>
DATABASE_PASSWORD=<postgres-password>
PORT=<Railway-injected-port-or-8080>
TIDEWATER_FEATURES_ENABLED=true
REVIEWER_API_TOKEN=<random-secret>
ADMIN_API_TOKEN=<different-random-secret>
API_TENANT_ID=<tenant-uuid>
SPRING_PROFILES_ACTIVE=demo
```

Set the Railway health check path to `/actuator/health/readiness`, generate a public HTTPS domain, and keep the PostgreSQL connection on Railway private networking. Do not commit tokens or source exports.

After deployment, set the deployed URL and token variables in your shell. Never paste real tokens into the README, shell history, URLs, or logs.

```sh
export APP_URL="https://tidewater-backend-production.up.railway.app"
export REVIEWER_API_TOKEN="<reviewer-token-from-authorized-secret-channel>"
export ADMIN_API_TOKEN="<admin-token-from-authorized-secret-channel>"
```

Verify the public endpoints:

```sh
curl --fail "$APP_URL/actuator/health/readiness"
curl --fail "$APP_URL/"
curl --fail "$APP_URL/status"
curl --fail "$APP_URL/v3/api-docs"
```

## API examples

Use `Authorization: Bearer` with reviewer credentials for member reads and outcome persistence. Administrator credentials are required for ingestion and ingestion-run administration. In the synthetic demo profile, read-only GET/POST business reads may be available without a token; authenticated examples are preferred.

Member lookup by original source ID:

```sh
curl --fail --silent -X POST "$APP_URL/api/v1/members/lookup" \
  -H "Authorization: Bearer $REVIEWER_API_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"sourceMemberId":"SYN-M-674745"}' | jq
```

`sourceMemberId` is the original source identifier. `memberId` must contain the golden-member UUID returned by the service.

Search members by care manager:

```sh
curl --fail --silent -X POST "$APP_URL/api/v1/members/search" \
  -H "Authorization: Bearer $REVIEWER_API_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"careManager":"Chandra P.","limit":25,"offset":0}' | jq
```

Request the prioritized actionable worklist:

```sh
curl --fail --silent -X POST "$APP_URL/api/v1/worklists/search" \
  -H "Authorization: Bearer $REVIEWER_API_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"careManager":"Chandra P.","limit":25,"offset":0}' | jq
```

Persist a reviewer outcome using the golden-member UUID:

```sh
curl --fail --silent -X POST "$APP_URL/api/v1/outcomes" \
  -H "Authorization: Bearer $REVIEWER_API_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"memberId":"<golden-member-uuid>","idempotencyKey":"review-0001","outcomeType":"reached","occurredAt":"2026-12-28T10:00:00Z"}' | jq
```

Ingest the seven synthetic source files as an administrator. Keep the files outside the public repository:

```sh
curl --fail --silent -X POST "$APP_URL/api/v1/admin/ingest" \
  -H "Authorization: Bearer $ADMIN_API_TOKEN" \
  -F 'files=@/secure/path/metadata.json' \
  -F 'files=@/secure/path/members_page_1.json' \
  -F 'files=@/secure/path/members_page_2.json' \
  -F 'files=@/secure/path/members_page_3.json' \
  -F 'files=@/secure/path/members_page_4.json' \
  -F 'files=@/secure/path/members_page_5.json' \
  -F 'files=@/secure/path/recent_claims.json' | jq
```

Review ingestion summaries:

```sh
curl --fail --silent "$APP_URL/api/v1/admin/ingest-runs" \
  -H "Authorization: Bearer $ADMIN_API_TOKEN" | jq
```

The repository provides local smoke verification through `./scripts/smoke.sh` and Docker Compose.

## Local verification

Copy `.env.example` to `.env`, replace local-only values, then run:

```sh
docker compose up --build
./scripts/smoke.sh
```

The Compose PostgreSQL volume is persistent and migrations are applied by the application. `docker compose down` preserves the volume; use `docker compose down -v` only when intentionally destroying local synthetic data.

Railway provisioning, private networking, secrets, rollback, and PostgreSQL backup/restore procedures are in [docs/deployment.md](docs/deployment.md). No Railway credentials, source exports, or member data belong in this repository.
