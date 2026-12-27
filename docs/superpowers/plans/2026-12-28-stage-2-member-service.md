# Tidewater Stage 2 Member Service Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver an authenticated, tenant-isolated Tidewater member service that safely ingests source files, serves explainable care-manager worklists, persists outcomes, and is ready for Railway deployment.

**Architecture:** Keep source facts, provenance, lifecycle states, and outcomes in PostgreSQL. Use a file adapter and deterministic domain services for identity resolution, event-time merge, claim reconciliation, and versioned worklist policy. Serve bounded tenant-scoped REST APIs with Spring Security opaque Bearer tokens; allow anonymous read-only business access only under a synthetic demo profile.

**Tech Stack:** Java 21, Spring Boot 3.5.16, Maven, Spring Security, JDBC/HikariCP, PostgreSQL 16, Flyway, Actuator, Docker, Railway.

**Spec:** `docs/superpowers/specs/2026-12-28-stage-2-member-service-design.md`

**Acceptance scenarios (write as executable tests before implementation):**

1. Given the same complete source files are ingested twice, when the second run completes, then member/claim/gap business values and counts are unchanged while a second run record is visible.
2. Given a newer field event has been stored, when an older snapshot is replayed, then the newer value and its provenance remain.
3. Given two possible identity candidates or a shared phone, when a source row is resolved, then the service does not force a merge and marks ambiguity for review.
4. Given an informational or unmatched claim, when claims reconcile, then no gap is closed and unmatched claims remain visible for retry.
5. Given unknown/revoked consent or deceased status, when an actionable worklist is requested, then the member remains searchable but is excluded with a stable reason code.
6. Given a caller authenticated to tenant A requests tenant B data, when the API responds, then no tenant B record or mutation is accessible.
7. Given a valid reviewer records an outcome, when the same idempotency key is replayed, then the outcome is persisted once and last-contact state follows event time.
8. Given the Railway service is deployed with synthetic data, when a reviewer opens the HTTPS root and readiness URL without signing in, then the status landing page and readiness are reachable without exposing tenant records or secrets.

## Global Constraints

- Source exports stay outside the public repository and Docker image unless publication is explicitly authorized.
- Never log PHI or put PHI/member identifiers in URLs; derive tenant from the authenticated principal.
- Anonymous business data access is read-only and limited to a fixed synthetic demo tenant/profile.
- Unknown/revoked consent, deceased, inactive attribution, ambiguous identity, no open gaps, and invalid/missing phone for phone outreach are excluded from actionable phone worklists.
- The scoring formula is provisional, externalized, versioned, and evaluated with an injectable Clock; assessment reference date is 2026-12-16.
- Replaying files cannot change business counts or values; run audit history may grow.
- Do not automatically re-ingest at startup; ingestion is authenticated multipart and explicitly invoked.
- Railway uses one app replica, same-project PostgreSQL, private networking, persistent storage, and readiness health check. No Kafka, Redis, or Kubernetes.
- Do not claim deployment, tests, performance, or access checks unless actually verified.
- Commit incrementally after each completed vertical slice. Keep commits small and traceable; messages must state the business flow or engineering decision and what changed. Do not mention Codex or AI in commit messages. Examples: `feat(merge): preserve newer member values`, `feat(worklist): explain priority decisions`, `build(deploy): configure Railway readiness checks`.

## Review Focus

- Equal-time consent conflicts or unknown values must not loosen consent; test restrictive deterministic choice and conflict flag.
- Old snapshot replay after newer claim closure/outcome must preserve newer business state; test a complete replay after both events.
- Ambiguous matching and shared/malformed phone data must not cause false merges or outreach; test candidates remain separate and phone is non-unique.
- Demo access must never escape the fixed synthetic tenant and must never write outcomes; test attempts to supply another tenant and to mutate as anonymous.
- Partial/malformed multipart ingestion must not mark a snapshot complete or deactivate absent members; test validation/reject and unchanged attribution.

---

### Task 1: Deployable skeleton and database foundation

**Files:**
- Modify: `pom.xml`
- Modify: `src/main/resources/application.yml`
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `src/main/resources/db/migration/V2__member_service_schema.sql`
- Create: `src/main/resources/db/migration/V3__tenant_security.sql`
- Create: `Dockerfile`
- Create: `.dockerignore`
- Create: `docker-compose.yml`
- Create: `.env.example`
- Create: `railway.toml`
- Create: `.github/workflows/ci.yml`
- Test: `src/test/java/com/tidewater/persistence/SchemaMigrationTest.java`

**Interfaces:**
- Produces tenant-scoped schema for every later repository; all domain rows carry tenant identity and composite foreign-key integrity.

- [ ] **Step 1: Add runtime configuration** for environment-based PostgreSQL settings, `PORT`, Flyway, no SQL/bind logging, and Actuator readiness.
- [ ] **Step 2: Add Docker and local Compose** with Java 21 build/runtime, non-root container, PostgreSQL 16 healthcheck and persistent volume; add Railway Docker/readiness config and CI build/test workflow.
- [ ] **Step 3: Start the skeleton locally** using Compose and confirm application startup plus database readiness; deploy this skeleton to Railway when authorized access is available, recording the actual result.
- [ ] **Step 4: Write migration tests** proving Flyway creates tenant/member/source/gap/claim/outcome/run/reject schema with tenant-scoped uniqueness and foreign keys; run `mvn -B -Dtest=SchemaMigrationTest test` and confirm failure.
- [ ] **Step 5: Implement migrations** with indexes, constraints, counters, provenance, unmatched-claim state, and RLS/non-owner runtime role strategy.
- [ ] **Step 6: Run** `mvn -B -Dtest=SchemaMigrationTest test`; confirm migrations pass on PostgreSQL integration fixture.
- [ ] **Step 7: Review the diff** for unnecessary infrastructure, unsafe defaults, and secret/PHI inclusion; commit the runnable skeleton/schema slice.

### Task 2: Domain model and source validation

**Files:**
- Create: `src/main/java/com/tidewater/member/domain/MemberRecord.java`
- Create: `src/main/java/com/tidewater/member/domain/ConsentState.java`
- Create: `src/main/java/com/tidewater/member/domain/AttributionState.java`
- Create: `src/main/java/com/tidewater/member/domain/CareGap.java`
- Create: `src/main/java/com/tidewater/ingest/domain/SourceMember.java`
- Create: `src/main/java/com/tidewater/ingest/domain/SourceClaim.java`
- Create: `src/main/java/com/tidewater/ingest/validation/SourceFileValidator.java`
- Test: `src/test/java/com/tidewater/ingest/validation/SourceFileValidatorTest.java`

**Interfaces:**
- `SourceFileValidator.validate(List<MultipartFile>) -> ValidatedSourceBatch` requires metadata, five member pages, and claims; checks page envelopes/consistency and record types without assuming full page sizes.

- [ ] **Step 1: Write validator tests** for 25/25/25/25/15 page lengths, absent/duplicate page, malformed JSON, bad fields, and metadata not counted as member rows.
- [ ] **Step 2: Run** the focused test and confirm expected failures.
- [ ] **Step 3: Implement** immutable domain/value types and validation results with stable reason codes; avoid raw PHI in error strings.
- [ ] **Step 4: Run** focused tests and confirm all pass.
- [ ] **Step 5: Commit** validation/domain slice.

### Task 3: Conservative identity resolution and event-time merge

**Files:**
- Create: `src/main/java/com/tidewater/member/merge/IdentityResolver.java`
- Create: `src/main/java/com/tidewater/member/merge/MemberMergeService.java`
- Create: `src/main/java/com/tidewater/member/merge/FieldValue.java`
- Create: `src/main/java/com/tidewater/member/merge/MergeDecision.java`
- Test: `src/test/java/com/tidewater/member/merge/IdentityResolverTest.java`
- Test: `src/test/java/com/tidewater/member/merge/MemberMergeServiceTest.java`

**Interfaces:**
- `IdentityResolver.resolve(SourceMember, List<MemberRecord>) -> IdentityResolution` returns MATCH, NEW, or AMBIGUOUS deterministically.
- `MemberMergeService.merge(MemberRecord, SourceMember, Instant eventTime) -> MergeResult` applies per-field event-time and null-preservation rules.

- [ ] **Step 1: Write tests** for source mapping precedence, safe multi-field match, shared phone non-match, ambiguous candidates, permutation stability, old-event rejection, null preservation, and equal-time restrictive consent.
- [ ] **Step 2: Run** merge tests and confirm failures.
- [ ] **Step 3: Implement** deterministic candidate normalization, separate ambiguous records, field-level source/time provenance, and restrictive consent conflict handling.
- [ ] **Step 4: Run** merge tests; confirm order-independent decisions.
- [ ] **Step 5: Commit** merge slice.

### Task 4: Claims reconciliation and persistence repositories

**Files:**
- Create: `src/main/java/com/tidewater/claim/ClaimReconciliationService.java`
- Create: `src/main/java/com/tidewater/member/persistence/MemberRepository.java`
- Create: `src/main/java/com/tidewater/ingest/persistence/IngestionRepository.java`
- Create: `src/main/java/com/tidewater/claim/persistence/ClaimRepository.java`
- Test: `src/test/java/com/tidewater/claim/ClaimReconciliationServiceTest.java`
- Test: `src/test/java/com/tidewater/ingest/persistence/ReplayPersistenceTest.java`

**Interfaces:**
- `ClaimReconciliationService.reconcile(TenantId, List<SourceClaim>, LocalDate measurementYearEnd) -> ReconciliationResult` closes only matching explicit qualifying gaps and retains unmatched claims.
- Repositories require `TenantId` in every read/write API and use transaction-safe unique keys/upserts.

- [ ] **Step 1: Write tests** for qualifying `closes_gap`, informational, unmatched, out-of-period, duplicate claim, and replay after newer closure.
- [ ] **Step 2: Run** focused tests and confirm failures.
- [ ] **Step 3: Implement** JDBC repositories and reconciliation with tenant predicates, idempotency fingerprints, conditional event-time updates, and a database-backed tenant ingestion lock.
- [ ] **Step 4: Run** PostgreSQL integration tests for duplicate/reordered replay and assert business values/counts stay unchanged.
- [ ] **Step 5: Commit** persistence/reconciliation slice.

### Task 5: Ingestion orchestration and audit

**Files:**
- Create: `src/main/java/com/tidewater/ingest/FileSourceAdapter.java`
- Create: `src/main/java/com/tidewater/ingest/IngestionService.java`
- Create: `src/main/java/com/tidewater/ingest/IngestionResult.java`
- Create: `src/main/java/com/tidewater/ingest/api/IngestionController.java`
- Test: `src/test/java/com/tidewater/ingest/IngestionServiceTest.java`

**Interfaces:**
- `IngestionService.ingest(TenantId, List<MultipartFile>) -> IngestionRunSummary` validates, locks tenant, processes transactionally, and persists run counters/rejects/unmatched claims.
- `POST /api/v1/admin/ingest` accepts multipart fields named `files`, admin role only.

- [ ] **Step 1: Write tests** for seven-file ingestion, duplicate replay, malformed file reject, incomplete snapshot behavior, persisted run counters, and no startup import.
- [ ] **Step 2: Run** tests and confirm failure.
- [ ] **Step 3: Implement** file adapter/orchestration, transaction and lock handling, run lifecycle, aggregate counters, stable reject codes, and safe structured logs.
- [ ] **Step 4: Run** focused integration tests; confirm audit counts and replay invariants.
- [ ] **Step 5: Commit** ingestion slice.

### Task 6: Configurable worklist eligibility and scoring

**Files:**
- Create: `src/main/java/com/tidewater/worklist/WorklistPolicyProperties.java`
- Create: `src/main/java/com/tidewater/worklist/WorklistPolicy.java`
- Create: `src/main/java/com/tidewater/worklist/WorklistScoringService.java`
- Create: `src/main/java/com/tidewater/worklist/WorklistEntry.java`
- Test: `src/test/java/com/tidewater/worklist/WorklistScoringServiceTest.java`

**Interfaces:**
- `WorklistPolicy.evaluate(MemberRecord, LocalDate today, WorklistPurpose purpose) -> EligibilityDecision` runs before score calculation.
- `WorklistScoringService.score(MemberRecord, LocalDate today) -> PriorityBreakdown` returns total, risk/gap/recency contributions, stable order keys, and policy version.

- [ ] **Step 1: Write tests** for all exclusion reason codes, risk tiers 1–4, gap contributions 10/20/30, every recency boundary, never-contacted order, wrong-number remediation, and stable member-ID tie-break.
- [ ] **Step 2: Run** tests with fixed Clock/reference date and confirm failure.
- [ ] **Step 3: Implement** externalized policy properties and deterministic scoring; do not score ineligible members.
- [ ] **Step 4: Run** policy tests, including date boundary cases.
- [ ] **Step 5: Commit** worklist-policy slice.

### Task 7: Bearer authentication and tenant isolation

**Files:**
- Create: `src/main/java/com/tidewater/security/ApiTokenProperties.java`
- Create: `src/main/java/com/tidewater/security/ApiTokenAuthenticationFilter.java`
- Create: `src/main/java/com/tidewater/security/TenantPrincipal.java`
- Create: `src/main/java/com/tidewater/security/SecurityConfiguration.java`
- Create: `src/test/java/com/tidewater/security/TenantSecurityIntegrationTest.java`

**Interfaces:**
- Validated credentials yield `TenantPrincipal(TenantId tenantId, Set<Role> roles, boolean demo)`; caller tenant parameters are ignored/rejected.
- Env vars configure reviewer/admin token values and associated tenant IDs; demo profile binds anonymous read-only access to one fixed synthetic tenant.

- [ ] **Step 1: Write tests** for missing/invalid token, reviewer/admin route roles, anonymous demo read-only behavior, production anonymous denial, caller-supplied tenant spoofing, and two-tenant isolation.
- [ ] **Step 2: Run** security tests and confirm failures.
- [ ] **Step 3: Implement** constant-time token comparison, principal mapping, route authorization, demo profile, and PostgreSQL tenant context setup for RLS.
- [ ] **Step 4: Run** cross-tenant integration tests with two synthetic tenants; confirm no cross-read/write.
- [ ] **Step 5: Commit** security slice.

### Task 8: Member, search, worklist, outcome, and admin APIs

**Files:**
- Create: `src/main/java/com/tidewater/member/api/MemberController.java`
- Create: `src/main/java/com/tidewater/worklist/api/WorklistController.java`
- Create: `src/main/java/com/tidewater/outcome/OutcomeService.java`
- Create: `src/main/java/com/tidewater/outcome/api/OutcomeController.java`
- Create: `src/main/java/com/tidewater/admin/api/IngestionStatusController.java`
- Test: `src/test/java/com/tidewater/api/MemberApiIntegrationTest.java`
- Test: `src/test/java/com/tidewater/api/OutcomeApiIntegrationTest.java`

**Interfaces:**
- `POST /api/v1/members/lookup`, `/api/v1/members/search`, `/api/v1/worklists/search`, `/api/v1/outcomes` use JSON bodies; member routes are tenant-authenticated, outcome requires reviewer, worklist returns explainable eligibility/priority.
- `GET /api/v1/admin/ingest-runs` and `GET /api/v1/admin/ingest-runs/{runId}` require administrator and expose reason codes/aggregates only.

- [ ] **Step 1: Write API tests** for searchable excluded members, bounded stable pagination, actionable worklist only, policy explanations, idempotent outcome, reviewer write/admin read, no-store headers, and tenant checks.
- [ ] **Step 2: Run** API tests and confirm failure.
- [ ] **Step 3: Implement** request/response DTOs, controllers, outcome event idempotency and event-time updates, and admin status projections.
- [ ] **Step 4: Run** API integration suite and confirm the contract.
- [ ] **Step 5: Commit** API slice.

### Task 9: Public status landing page, health, and PHI-free logs

**Files:**
- Modify: `src/main/resources/application.yml`
- Create: `src/main/resources/static/index.html`
- Create: `src/main/java/com/tidewater/observability/StructuredLogConfiguration.java`
- Create: `src/test/java/com/tidewater/observability/HealthAndStatusTest.java`

- [ ] **Step 1: Write tests** for anonymous root/aggregate status/Swagger/health/readiness, readiness database dependency, and representative log output excluding seeded PHI values.
- [ ] **Step 2: Run** tests and confirm failure.
- [ ] **Step 3: Implement** minimal root status page with Swagger/health links, aggregate-only public status, readiness/liveness settings, and PHI-free structured logging.
- [ ] **Step 4: Run** tests; confirm public routes and readiness behavior.
- [ ] **Step 5: Commit** status/observability slice.

### Task 10: Packaging and deployment hardening

**Files:**
- Modify: `.gitignore`

- [ ] **Step 1: Review and tighten** the Docker/Compose/Railway/CI files created in Task 1, including `.gitignore` and source-export exclusions.
- [ ] **Step 2: Verify** `docker compose config`, `mvn -B clean verify`, and `docker build -t tidewater-service .`; report unavailable Docker as a blocker rather than claiming success.
- [ ] **Step 3: Review the diff** for runtime secrets, database exposure, container user, and readiness path; commit only hardening changes.

### Task 11: Source-data validation and documentation

**Files:**
- Modify: `README.md`
- Create: `src/test/resources/fixtures/` synthetic source fixtures only
- Test: integration tests from Tasks 2–9

- [ ] **Step 1: Add generated synthetic fixtures** matching observed source shapes, including 115 member rows across page sizes 25/25/25/25/15 and eight claims, with no actual supplied exports.
- [ ] **Step 2: Run** full `mvn -B clean verify`; record actual outcome.
- [ ] **Step 3: When local source files are available and authorized, ingest all seven through the adapter** and document aggregate counts/data issues without copying them into the repo or logs.
- [ ] **Step 4: Document** local run, env vars, endpoints and verified curl examples, assumptions, observed data issues, cuts, <=300-word scaling note, and truthful <=150-word AI-use note.
- [ ] **Step 5: Commit** docs/fixture slice.

### Task 12: Railway deployment and submission verification

**Files:**
- Modify: `README.md` with actual deployed URL and observed verification results only.

- [ ] **Step 1: Provision Railway app and PostgreSQL** in the same project, configure private networking, persistent DB storage, environment secrets, single replica, and readiness check when authorized account access is available.
- [ ] **Step 2: Deploy** the public synthetic demo and verify root, Swagger, health, and readiness through actual HTTPS.
- [ ] **Step 3: Ingest all seven authorized local files** into the deployed tenant and verify replay safety and audit counters.
- [ ] **Step 4: Verify** tenant isolation, consent policy, priority order, outcome persistence, and persistence across redeployment; check logs/URLs/repository for PHI and credentials.
- [ ] **Step 5: Record only observed URL/results** in README. If access is unavailable, stop at prepared config and provide exact manual steps without claiming deployment.

## Self-review coverage

- Schema, provenance, source validation, identity matching, event-time merging, claims, replay, audit, and unmatched claims: Tasks 1–5.
- Configurable eligibility, score explainability, recency, wrong-number remediation: Task 6.
- Bearer roles, synthetic demo, and two-tenant isolation: Task 7.
- All required business/API/admin operations and outcome persistence: Task 8.
- Public aggregate status, Swagger links, health/readiness, PHI-free logs: Task 9.
- Docker, Compose, CI, Railway readiness and runtime config: Task 10.
- Safe fixtures, README requirements and source-file validation: Task 11.
- Public deployment and every requested deployment check: Task 12.
- Detailed merge history, Prometheus metrics, and durable DLQ remain stretch and are not included in core tasks.

## Requirements traceability

Maintain this table as tasks complete; link the named tests and record observed evidence only.

| Requirement | Source | Owning task(s) | Evidence |
|---|---|---:|---|
| Seven-file validation, replay-safe merge, event-time precedence | Stage 2 brief | 2–5, 11 | Validator, merge, and replay test results; ingestion run summaries |
| Conservative identity and claims reconciliation | Stakeholder decisions / approved assumptions | 3–4 | Identity and claim test results |
| Tenant isolation and role-based access | Stage 2 brief / finalized decisions | 7–8 | Two-tenant read/write denial tests |
| Lookup, care-manager search, prioritized worklist | Stage 2 brief | 6, 8 | API contract tests and verified example requests |
| Consent/death eligibility and persisted outcomes | Stage 2 brief / approved assumptions | 6, 8 | Policy and outcome test results |
| Run status, counts, rejects, aggregate public status | Stage 2 brief / finalized decisions | 5, 9 | Ingestion audit and status endpoint/page checks |
| Health/readiness, PHI-free logs, Docker and Railway deployment | Stage 2 brief / finalized decisions | 1, 9–12 | Build, deployment, HTTPS, readiness and privacy verification evidence |
| README, architecture note, AI-use note | Submission requirements | 11–12 | README review against word limits and actual evidence |
