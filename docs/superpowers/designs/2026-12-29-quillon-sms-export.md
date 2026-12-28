# Quillon SMS Export — Stage 3 Design

## Intent

Provide Mateo with a safe, repeatable daily CSV export from tenant-scoped golden records for Quillon Health SMS outreach before 06:00 Pacific.

## Approach

Use one protected administrator endpoint, `GET /api/v1/admin/exports/quillon-sms`, backed by PostgreSQL queries over existing golden records. Return the file directly; do not add a scheduler, queue, SMS service, or new infrastructure within the 40-minute stage.

## Export contract

- Content type: `text/csv; charset=UTF-8`.
- Filename: `tidewater_sms_YYYYMMDD.csv`.
- Exact columns: `recipient_ref,phone_e164,language,template_id,first_name`.
- `recipient_ref`: stable golden-member UUID, treated as opaque.
- `phone_e164`: normalized phone number; invalid numbers are excluded.
- `language`: `preferred_language` when it is `en` or `es`; unsupported languages are excluded rather than guessed.
- `template_id`: configured value with default `tidewater_gap_sms_v1`.
- `first_name`: included only when present.
- Rows are sorted by `recipient_ref` for deterministic replay.

## Eligibility and safety

Export only members with granted consent, non-deceased status, valid phone numbers, supported language, and the authenticated administrator's tenant. Revoked or unknown consent and deceased members are always excluded. Existing member search, worklist, ingestion, and outcome behavior remains unchanged. The export is contactability-based rather than requiring an open care gap, because the Quillon brief requires an SMS recipient file and does not state a gap-only restriction; this can be tightened after Mateo confirms the business scope.

## Verification

Add tests for authorized export, unauthorized access, exact header/filename, E.164 normalization, consent/deceased/phone/language exclusions, tenant isolation, deterministic ordering, and non-regression of existing tests. Deploy the endpoint and smoke-test the downloaded CSV against the Quillon contract.
