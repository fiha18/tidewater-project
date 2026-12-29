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

## SDLC decisions taken

### Discovery and planning

- Used the supplied Stage 2 design and Quillon file specification as the authority.
- Used spec-driven development with a written design and implementation plan before coding.
- Used stakeholder clarification to resolve consent, gap eligibility, language, delivery, identity, cutoff, and retention questions.
- Used incremental commits with business-flow and decision-focused messages.

### Architecture and implementation

- Kept the existing Java 21, Spring Boot, PostgreSQL, Flyway, Spring Security, and Docker architecture.
- Added one protected export endpoint instead of introducing a new SMS service, queue, scheduler, or infrastructure.
- Reused tenant-scoped golden records and care-gap data.
- Preserved existing ingestion, merge, read, worklist, and outcome APIs.
- Used a stable opaque golden-record reference and one CSV row per golden record.
- Kept shared phone numbers as separate recipient rows.

### Security and privacy

- Derived tenant identity from the authenticated server-side principal rather than caller input.
- Restricted ingestion and SMS export to administrator credentials.
- Kept reviewer operations separate from administrator operations.
- Avoided logging credentials, PHI, or generated CSV contents.
- Used synthetic data only and kept source exports and secrets outside the public repository.
- Added Swagger bearer-token documentation without exposing token values.

### SMS business decisions

- Export only members with open GSD, COL-E, or CBP gaps.
- Exclude deceased members and revoked consent unconditionally.
- Treat unknown or missing consent as eligible because only revoked consent is confirmed as opt-out.
- Exclude unsupported languages instead of guessing a template.
- Configure English and Spanish template IDs through environment variables; never invent vendor-approved IDs.
- Evaluate eligibility at file-generation time.

### Delivery and operations

- Provide an authenticated CSV download for the initial handoff.
- Defer automated SFTP until Quillon credentials and destination details are available.
- Defer scheduling, STOP-receipt ingestion, and persistent file retention.
- Return a controlled `503 EXPORT_NOT_CONFIGURED` response when template IDs are absent, while allowing the application to start.
- Use Railway with PostgreSQL, private database networking, environment-based secrets, health checks, and a single initial application replica.

### Verification decisions

- Added focused tests for eligibility, consent, deceased status, phone normalization, CSV escaping, tenant isolation, authorization, date validation, missing configuration, and template selection.
- Preserved tests for ingestion rollback, replay safety, locking, ambiguity, audit counts, and unauthorized requests.
- Ran the complete Maven suite and package build after the configuration and Swagger changes.
- Did not claim live deployment verification without probing the actual HTTPS service.

## Useful links

- Service: https://tidewater-backend-production.up.railway.app
- Swagger: https://tidewater-backend-production.up.railway.app/swagger-ui/index.html
- Branch: https://github.com/fiha18/tidewater-project/tree/stage-2-member-service-work
