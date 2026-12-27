# Task 2 Report: Domain model and source validation

## Status

Implemented the in-memory typed source/domain model and seven-file Quillon contract validator.

## Changes

- Added immutable member, gap, source-member, source-claim, metadata, batch, and validation-issue types.
- Added `SourceFileValidator` with stable reason codes for missing/duplicate files, malformed JSON, invalid envelopes/records, wrong types, and invalid metadata.
- Validates metadata, five numbered member pages, and claims without requiring fixed page sizes.
- Ensures metadata rows are never counted as member records and does not include source values in validation errors.
- Added focused tests for 25/25/25/25/15 pages, missing/duplicate pages, malformed JSON, invalid fields, metadata handling, and envelope consistency.

## Verification

- Focused: `mvn -B -Dtest=SourceFileValidatorTest test` — 3 tests passed.
- Full: `mvn -B test` — 4 tests passed, 0 failures.
- Diff check: `git diff --check` passed.

## Concerns

- The implementation assumes the contract envelope fields are `type`, `page_number`, `page_count`, and `records`, with `metadata.snapshot_date` and `claims` record fields matching the current design brief. No supplied source exports were present in the repository to cross-check additional vendor fields.
- Build output under `target/` was generated during verification and was not included in the commit.

## Fix round 1

### Status

Reviewer findings addressed for Task 2.

### Changes

- Invalid claims are rejected with stable `MISSING_CLAIM_FIELD`, `INVALID_CLAIM_DATE`, and `INVALID_CLAIM_STATE` codes; rejected claims are never returned as usable records.
- Required member fields and phone format are validated with stable, value-free issue codes.
- Non-numeric and out-of-range pages return `INVALID_PAGE_NUMBER` and never contribute records. Duplicate valid pages return `DUPLICATE_MEMBER_PAGE` without appending duplicate rows.
- `ValidatedSourceBatch` defensively copies all list components.
- Added regression tests for invalid claims/dates, member-field and phone failures, invalid pages, duplicate pages, and absence of malformed source values in errors.

### Verification

- Focused: `mvn -B -Dtest=SourceFileValidatorTest test` — 6 tests passed.
- Full: `mvn -B test` — 7 tests passed, 0 failures.
- `git diff --check` passed.

### Concerns

- The validator uses the current contract's allowed claim states: `qualifying`, `informational`, and `unmatched`.

## Fix round 2

### Status

Addressed the remaining member-field validation finding.

### Changes

- `member_id`, `first_name`, and `last_name` now reject blank and whitespace-only strings using the existing stable `MISSING_MEMBER_FIELD` code.
- Added a focused regression test covering each required member field and confirming errors do not echo malformed values.

### Verification

- Red test: `mvn -B -Dtest=SourceFileValidatorTest#rejectsWhitespaceOnlyRequiredMemberFieldsWithoutEchoingValues test` — failed as expected because three whitespace-only records were accepted.
- Focused: `mvn -B -Dtest=SourceFileValidatorTest test` — `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`; `BUILD SUCCESS`.
