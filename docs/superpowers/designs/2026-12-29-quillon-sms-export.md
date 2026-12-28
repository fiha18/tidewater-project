# Quillon SMS Export — Stage 3 Design

## Intent

Provide Mateo with a safe, repeatable daily CSV export from tenant-scoped golden records for Quillon Health SMS outreach before 06:00 Pacific.

## Approach

Use one protected administrator endpoint, `GET /api/v1/admin/exports/quillon-sms`, backed by PostgreSQL queries over existing golden records. Return the file directly; do not add a scheduler, queue, SMS service, or new infrastructure within the 40-minute stage.

## Stakeholder decisions

- Export only members with at least one open gap in `GSD`, `COL-E`, or `CBP`.
- `outreach_consent` is the SMS consent field. `revoked` excludes; `unknown` and missing consent remain eligible when the other rules pass.
- Use the English and Spanish template IDs listed in the Quillon stage spec. The current local file does not show their literal values, so implementation must use configured values and must not invent IDs.
- Tomorrow's handoff is an authenticated CSV download that an operator pushes to Quillon SFTP. No email or automatic transport is added without credentials and an approved destination.
- Export one row per golden record. Ambiguous source identities remain separate golden records; shared phones are not deduplicated. Count affected rows in reconciliation metadata.
- Eligibility is evaluated at generation time. Later revocation/death drops from the next export because no recall channel exists.
- Retain export metadata and counts, not the generated PHI-bearing file.

## Export contract

- Content type: `text/csv; charset=UTF-8`.
- Filename: `tidewater_sms_YYYYMMDD.csv`.
- Exact columns: `recipient_ref,phone_e164,language,template_id,first_name`.
- `recipient_ref`: stable golden-member UUID, treated as opaque.
- `phone_e164`: normalized phone number; invalid numbers are excluded.
- `language`: `preferred_language` when it is `en` or `es`; unsupported languages are excluded and counted rather than guessed.
- `template_id`: configured English/Spanish value from the Quillon stage spec; no invented fallback.
- `first_name`: included only when present.
- Rows are sorted by `recipient_ref` for deterministic replay.

## Eligibility and safety

Export only members with at least one open `GSD`, `COL-E`, or `CBP` gap, non-revoked consent, non-deceased status, valid phone number, supported language, and the authenticated administrator's tenant. Existing member search, worklist, ingestion, and outcome behavior remains unchanged. Unknown/missing consent is intentionally retained per Mateo's decision. Shared-phone rows are retained per golden record and are counted rather than deduplicated.

## Reconciliation and delivery assumptions

Persist or return metadata containing rows considered, rows exported, and exclusion counts by reason, including unsupported language, invalid phone, revoked consent, deceased status, no qualifying gap, and shared-phone rows. Do not retain the generated file by default. SFTP delivery is deferred until Quillon credentials and destination details are supplied; the download is the handoff for tomorrow.

## Verification

Add tests for authorized export, unauthorized access, exact header/filename, E.164 normalization, consent/deceased/phone/language exclusions, tenant isolation, deterministic ordering, and non-regression of existing tests. Deploy the endpoint and smoke-test the downloaded CSV against the Quillon contract.
