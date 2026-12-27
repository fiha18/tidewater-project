# Task 3 Report

## Status

Implemented conservative identity resolution hardening and event-time member merge.

## Changes

- Preserved source-key precedence and deterministic normalized multi-field matching.
- Prevented malformed/shared-phone data from forcing identity matches; ambiguity remains reviewable.
- Added field-level event-time decisions, provenance, null preservation, and stale-event rejection.
- Added restrictive equal-time consent conflict handling (`REVOKED` then `UNKNOWN` then `GRANTED`) with a conflict flag.

## Verification

- Focused: `mvn -q -Dtest=IdentityResolverTest,MemberMergeServiceTest test` — passed.
- Full suite: `mvn -q test` — passed, including PostgreSQL/Testcontainers migration tests.

## Concerns

The current Task 2 `MemberRecord` and `SourceMember` types expose only one record-level timestamp and no per-field source timestamps. The merge service therefore carries field provenance in `MergeResult` and uses `lastContactAt` as the available existing event-time anchor. Persistence wiring for these provenance values remains a later integration concern.

## Fix Round 1

- Shared phone is never sufficient for a match, even when normalized name also matches.
- Added tenant-scoped resolution overload; source-key precedence is retained inside the tenant.
- Merge results now include provenance for applied, preserved, and consent values.
- Added permutation stability, tenant isolation, equal-time unknown-consent, and separate-ambiguity regression coverage.

Focused and full Maven suites passed. Claim/gap/outcome replay was intentionally left to Tasks 4 and 8.

## Fix Round 2

- Restored `MATCH` for exactly one normalized name-and-phone candidate when the normalized phone is not shared within the tenant.
- Shared phones cannot identify a member, including when one shared-phone candidate has a matching name; such cases remain `AMBIGUOUS`.
- Removed the unscoped `resolve(source, members)` API. Resolution now requires a non-null tenant scope and filters candidates before source-key or field matching.
- Added focused coverage for unique matching, shared-phone matching names, tenant isolation, candidate permutation stability, equal-time `UNKNOWN` consent, separate ambiguity, and applied/preserved/restrictive provenance decisions.
- Kept claim/gap/outcome replay for Tasks 4 and 8.

Focused: `mvn -q -Dtest=IdentityResolverTest,MemberMergeServiceTest test` — passed.
Full suite: `mvn -q test` — passed, including PostgreSQL/Testcontainers migration tests.
