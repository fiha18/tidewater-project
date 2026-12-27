# Deployment runbook

## Railway provisioning

Create one Railway project with two services:

1. Add a PostgreSQL service using Railway's managed PostgreSQL offering. Keep its volume managed by Railway and do not expose PostgreSQL publicly.
2. Add the application from this repository. Set the builder to `Dockerfile`, replicas to `1`, and the public HTTPS domain on the application service only.
3. Attach the application to the PostgreSQL service through the same project/private network. Set `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` from the private PostgreSQL connection details. Do not use a public database URL.
4. Set `PORT` to Railway's injected port if present, otherwise `8080`. Set `TIDEWATER_FEATURES_ENABLED=false` until the correctness gates below are complete.
5. Configure the deployment health check as `/actuator/health/readiness`. Flyway runs during application startup; a failed connection or failed migration makes the process fail and Railway restarts it.
6. If enabling authenticated feature slices later, configure `REVIEWER_API_TOKEN` and `ADMIN_API_TOKEN` as Railway secrets. Never put them in the repository, Docker build arguments, or logs.

The repository does not contain Railway credentials or a live project identifier. Live provisioning requires an authorized Railway account and must be recorded separately from this configuration.

## Rollback

Rollback the application to the previous immutable image/deployment revision in Railway. Do not roll back the database by deleting or editing migration history. If a migration is backward-incompatible, deploy the compatible application first, restore only after the incident decision is approved, and use a forward migration for the permanent fix.

## PostgreSQL backup and restore

Run these commands from an authorized operator environment. Substitute values through a secret manager or shell environment; do not paste credentials into tickets or commit them.

```sh
pg_dump --format=custom --no-owner --no-acl "$DATABASE_URL" > tidewater-$(date -u +%Y%m%dT%H%M%SZ).dump
pg_restore --clean --if-exists --no-owner --no-acl --dbname="$DATABASE_URL" tidewater-YYYYMMDDTHHMMSSZ.dump
```

Before restore, stop writes, verify the dump checksum and target database, and record the restore operator/time. After restore, start the application and verify Flyway history, readiness, tenant isolation, and the anonymous access rules. Railway-managed PostgreSQL backups remain the primary recovery mechanism; `pg_dump` is the portable verification/restore procedure.

## Release gate

Only synthetic fixtures may be used in CI, Docker build contexts, Railway seed data, and smoke checks. Production launch remains blocked until:

- source-member-key/UUID identity round trip is corrected;
- every ingestion path uses `upsertAtEventTime`;
- the full ingestion lifecycle runs inside `inTenantTransaction`; and
- PostgreSQL integration tests verify replay ordering, duplicate claims, and advisory-lock behavior.

Current status: **Infrastructure and deployment path verified; business functionality remains incomplete and is not production-ready.**
