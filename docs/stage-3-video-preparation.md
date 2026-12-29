# Stage 3 Video Preparation — Tidewater and Quillon SMS Export

## Suggested 3-minute script

Hello, I’m Fihae. I built the Tidewater member service and then adapted it for the Quillon Health SMS export requirement.

The Stage 2 service ingests synthetic member and claims files, creates tenant-scoped golden records, preserves source-member mappings, supports member lookup and search, prioritizes care-gap worklists, records outcomes, and provides ingestion audit information. The service uses Java 21, Spring Boot, PostgreSQL, Flyway, Spring Security, and Docker, and is deployed on Railway.

For Stage 3, Mateo clarified that the SMS export must include only members with at least one open GSD, COL-E, or CBP quality gap. I added this authenticated administrator endpoint:

```text
GET /api/v1/admin/exports/quillon-sms?date=YYYY-MM-DD
```

The endpoint returns a UTF-8 CSV using Quillon’s exact five-column format:

```text
recipient_ref,phone_e164,language,template_id,first_name
```

The export is tenant-scoped through the authenticated administrator principal. It produces one row per golden record, uses a stable opaque recipient reference, normalizes phone numbers to E.164, and safely escapes CSV fields.

The eligibility decisions were explicit. Deceased members and members with revoked consent are always excluded. Unknown or missing consent remains eligible because Mateo confirmed that only revoked consent represents an opt-out. Members without an open qualifying gap are excluded. Unsupported languages are excluded rather than assigned an unapproved template. English and Spanish template IDs are supplied through Railway environment variables and are not hardcoded.

I also changed configuration behavior so missing template IDs do not prevent application startup. Instead, the export endpoint returns a controlled `503` response:

```json
{"code":"EXPORT_NOT_CONFIGURED"}
```

This preserves ingestion, merging, lookup, search, worklist, and outcome functionality when SMS configuration is incomplete.

For delivery, I implemented the authenticated CSV download required for the initial handoff. Automatic SFTP delivery was deferred because Quillon credentials and the destination were unavailable. Scheduling, STOP-receipt ingestion, and persistent CSV retention were also deferred. The generated file represents golden-record state at generation time, so a later consent revocation or death cannot recall a file already downloaded. That is an identified operational risk.

I used spec-driven development, incremental business-flow commits, focused tests, stakeholder clarification, and AI-assisted implementation and review. The full Maven suite passed with 86 tests, and the packaged application built successfully. The application is deployed through the Railway-connected branch, and Swagger exposes bearer-token authorization for protected API testing.

## Points to emphasize if asked follow-up questions

- Existing ingest, merge, read, worklist, and outcome APIs were preserved.
- Only synthetic data is used.
- Admin credentials are required for ingestion and SMS export.
- Reviewer credentials are used for reviewer operations and outcomes.
- Template IDs are configurable and must be supplied by Quillon; no vendor IDs were invented.
- The initial operational handoff is download-then-SFTP, not email.
- Shared phone numbers remain separate rows because households may share numbers.
- The generated CSV is not retained by the service by default.

## Useful links

- Service: https://tidewater-backend-production.up.railway.app
- Swagger: https://tidewater-backend-production.up.railway.app/swagger-ui/index.html
- Branch: https://github.com/fiha18/tidewater-project/tree/stage-2-member-service-work
