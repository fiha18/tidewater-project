# Tidewater

Tidewater-Idempotent Ingest and Merge Service.

## Deployment status

**Infrastructure and deployment path verified; business functionality remains incomplete and is not production-ready.**

The application shell runs Flyway migrations at startup, exposes `/` and `/actuator/health/readiness`, and denies unfinished `/api/**` routes by default. Use only synthetic fixtures. Claims ingestion is not production-ready until the source-member-key/UUID round trip, `upsertAtEventTime` coverage, `inTenantTransaction` lifecycle, and PostgreSQL replay/duplicate/advisory-lock integration gates are complete.

## Local verification

Copy `.env.example` to `.env`, replace local-only values, then run:

```sh
docker compose up --build
./scripts/smoke.sh
```

The Compose PostgreSQL volume is persistent and migrations are applied by the application. `docker compose down` preserves the volume; use `docker compose down -v` only when intentionally destroying local synthetic data.

Railway provisioning, private networking, secrets, rollback, and PostgreSQL backup/restore procedures are in [docs/deployment.md](docs/deployment.md). No Railway credentials, source exports, or member data belong in this repository.
