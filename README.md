# Tidewater

Tidewater-Idempotent Ingest and Merge Service.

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

After deployment, replace `$APP_URL` with the generated HTTPS URL and verify:

```sh
curl --fail "$APP_URL/actuator/health/readiness"
curl --fail "$APP_URL/"
curl --fail "$APP_URL/status"
curl --fail "$APP_URL/v3/api-docs"
```

The repository provides local smoke verification through `./scripts/smoke.sh` and Docker Compose. Railway deployment status cannot be verified from this repository without the project URL and authorized Railway access.

## Local verification

Copy `.env.example` to `.env`, replace local-only values, then run:

```sh
docker compose up --build
./scripts/smoke.sh
```

The Compose PostgreSQL volume is persistent and migrations are applied by the application. `docker compose down` preserves the volume; use `docker compose down -v` only when intentionally destroying local synthetic data.

Railway provisioning, private networking, secrets, rollback, and PostgreSQL backup/restore procedures are in [docs/deployment.md](docs/deployment.md). No Railway credentials, source exports, or member data belong in this repository.
