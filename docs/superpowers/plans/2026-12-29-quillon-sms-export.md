# Quillon SMS Export Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Add a protected, deterministic CSV export of contactable golden records in Quillon Health's exact SMS recipient format without changing existing ingest, merge, or read APIs.

**Architecture:** Add a read-only export service and administrator-only controller over the existing tenant-scoped `member` and `care_gap` tables. The service selects members with an open GSD/COL-E/CBP gap, excludes revoked consent and deceased members, normalizes valid phones, emits only the five Quillon columns, and returns the CSV directly without a scheduler or new infrastructure.

**Tech Stack:** Java 21, Spring Boot 3.5.16, Spring JDBC, PostgreSQL, Spring Security, JUnit/MockMvc/Testcontainers.

**Spec:** `docs/superpowers/designs/2026-12-29-quillon-sms-export.md`, based on `docs/superpowers/specs/2026-12-28-stage-2-member-service-design.md` and `/Users/fihae/Downloads/quillon_sms_spec.md`.

## Global Constraints

- Use the exact Quillon columns: `recipient_ref,phone_e164,language,template_id,first_name`.
- Use filename pattern `tidewater_sms_YYYYMMDD.csv`.
- Exclude revoked consent and deceased members without exceptions; unknown/missing consent remains eligible per stakeholder decision.
- Export only members with at least one open gap in `GSD`, `COL-E`, or `CBP`.
- Keep tenant identity derived from the authenticated administrator principal.
- Do not add a scheduler, queue, SMS service, or new infrastructure.
- Do not log PHI, credentials, or CSV contents.
- Preserve existing ingest, merge, read APIs and all existing tests.
- Never commit real credentials or source exports.

## Review Focus

- Phone normalization must produce E.164 and exclude malformed/zero numbers — test formatted US numbers, invalid numbers, and deterministic output.
- Consent/deceased exclusions must be unconditional — test granted, revoked, unknown, and deceased combinations.
- Unsupported language must not be guessed — test `en`, `es`, and unsupported values.
- Tenant predicates must prevent cross-tenant export — test two tenants with distinct rows.
- CSV escaping must preserve names safely without adding columns — test commas, quotes, and blank first names.

### Task 1: Quillon SMS export service and administrator endpoint

**Files:**
- Create: `src/main/java/com/tidewater/export/QuillonSmsExportService.java`
- Create: `src/main/java/com/tidewater/export/api/QuillonSmsExportController.java`
- Create: `src/test/java/com/tidewater/export/QuillonSmsExportTest.java`
- Create: `src/test/java/com/tidewater/export/QuillonSmsExportApiTest.java`
- Modify: `src/main/resources/application.yml` only if a template property is needed

**Interfaces:**
- `QuillonSmsExportService.export(UUID tenantId, LocalDate exportDate) -> CsvExport`
- `CsvExport` contains UTF-8 bytes, filename, and row/exclusion counts for internal testing/logging only.
- `GET /api/v1/admin/exports/quillon-sms?date=YYYY-MM-DD` requires `ADMIN` and returns `text/csv; charset=UTF-8` with `Content-Disposition: attachment; filename="tidewater_sms_YYYYMMDD.csv"`.
- Template properties must be configured from the literal English/Spanish IDs in the Quillon stage spec; do not invent a fallback ID.
- Unsupported languages are excluded and included in reconciliation counts.
- Shared phone numbers are not deduplicated; one row per golden record, with affected rows counted.
- Export metadata records rows considered/exported and exclusion counts; generated CSV files are not retained by default.
- SFTP delivery is deferred until Quillon credentials and destination details are available; authenticated download is the initial handoff.

- [ ] **Step 1: Write failing service tests** for exact header, open GSD/COL-E/CBP gap selection, no-gap exclusion, revoked/deceased exclusions, unknown/missing consent inclusion, phone/language exclusions, E.164 normalization, stable recipient ordering, CSV escaping, shared-phone retention/counting, and tenant isolation.
- [ ] **Step 2: Run focused tests and confirm failure.**
- [x] **Step 3: Implement** a tenant-scoped JDBC query joining open qualifying gaps, apply configured language-specific template IDs, write standard CSV escaping, select only the five required fields, and use a stable opaque golden-record reference.
- [ ] **Step 4: Write failing MockMvc tests** for admin success, reviewer/anonymous denial, content type, filename, and date validation.
- [x] **Step 5: Implement the controller** using `@AuthenticationPrincipal TenantPrincipal`, `Cache-Control: no-store`, and no PHI in errors/logs.
- [ ] **Step 6: Run focused tests.** Expected: all export service/API tests pass.
- [ ] **Step 7: Commit** with `feat(export): generate Quillon SMS recipient file`.

### Task 2: Regression, documentation, and release verification

**Files:**
- Modify: `README.md`
- Modify: `docs/superpowers/plans/2026-12-29-quillon-sms-export.md` with completion evidence
- Modify: the SDD ledger under `.superpowers/sdd/2026-12-28-stage-2-member-service/progress.md`

- [ ] **Step 1: Add README curl examples** for the protected export, expected filename/columns, token usage, and safe local verification.
- [x] **Step 1a: Document stakeholder assumptions**: generation-time eligibility, operator SFTP handoff, no file retention, shared-phone handling, unsupported-language exclusions, and deferred STOP receipt ingestion.
- [ ] **Step 2: Run `mvn -B test` and `mvn -B package`.** Expected: all existing and export tests pass.
- [ ] **Step 3: Build the Docker image and inspect the diff** for credentials, PHI, generated files, or unrelated changes.
- [ ] **Step 4: Push the incremental commits** to `stage-2-member-service-work`.
- [ ] **Step 5: Verify the deployed endpoint** with the authorized admin token if Railway access is available; record URL, status, headers, filename, and row count without storing the token or CSV.
- [x] **Step 6: Write the Stage 3 change note** in 120 words or fewer, stating what changed, what was deferred, and risks.

## Current completion evidence

- Implementation commit: `7a8f86e08b1159d3d5d58f0a85ab263127c7cd4c`.
- Design and stakeholder decisions: commit `5c9dfcad720b7965393f12e96634895f83661d95`.
- README includes the export route, change note, and AI-assisted/spec-driven process note.
- Maven verification remains pending because the local Maven repository is blocked by a shared `.m2` lock; no test result is claimed here.
- Railway redeployment and live export smoke verification remain environment-dependent and are not claimed without an actual probe.
