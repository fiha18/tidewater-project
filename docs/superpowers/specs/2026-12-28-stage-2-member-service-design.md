# Tidewater Stage 2 Member Service Design

## Intent

Build the Stage 2 work sample as an authenticated, deployable backend that ingests Quillon member and claim exports, maintains tenant-scoped golden member records, and serves care managers a safe, explainable view of outreach work. Members excluded from outreach remain in the golden-record store and general authorized search so future business policy changes do not erase or hide source facts.

## Goals

- Ingest all supplied JSON exports with replay-safe counts and values, event-time conflict resolution, visible rejects, and safe handling of ambiguous identities.
- Isolate tenants in storage, authorization, APIs, and admin status.
- Provide member lookup, care-manager search, prioritized actionable worklists, and persisted member outcomes.
- Keep source and lifecycle facts distinct from configurable policy decisions. Compute eligibility and priority from policy at read time and explain decisions in responses.
- Provide readiness and health endpoints, PHI-free structured logs, a minimal ingest status/admin view, Docker packaging, tests, and deployment documentation.
- Use only synthetic assessment data in the public repository and deployment.

## Non-goals and anti-goals

- No care-manager worklist UI, clinical measure engine, personal Gmail export, or personal-phone outreach.
- No fabricated fields such as full date of birth or practice ID.
- No hard deletion when a member is absent from a snapshot.
- No automatic outreach. Consent eligibility is a gate on actionable worklists, not authorization to contact through this service.
- Do not present the provisional ranking heuristic as clinically validated or as an official CMS formula.
- Do not claim deployment, performance, or compliance results without evidence.

## Current repository and constraints

The repository has a Java 21 / Spring Boot 3.5.16 Maven foundation, Spring Web, JDBC/HikariCP, Flyway, PostgreSQL driver, Actuator, Security, an application entry point, and a placeholder migration. There is no domain schema, ingestion path, API, test suite, Docker setup, or deployment config yet. Existing source exports are outside the repository and must not be copied or published without explicit authorization. Use the seven supplied JSON files as local inputs when available, recording their observed counts and data issues without logging PHI.

The source dataset is a full member snapshot dated 2026-12-10 (five pages totaling 115 rows) plus eight recent claims and metadata. Metadata is configuration, not member data. The vendor URL is fictional. Claims described as incremental contain received dates before the snapshot, so use actual event semantics and document the discrepancy. A claim closes a gap only when it explicitly says `closes_gap`, matches a member and measure, and has a service date that supersedes the relevant gap snapshot. Informational claims do not close gaps; unmatched claims remain visible for later resolution.

## Approaches considered

1. **Source facts plus read-time policy evaluation (chosen).** Persist member/source facts, consent, attribution, identity-review state, gap state, and outcomes independently. A policy service applies configurable eligibility and scoring when creating worklists. This retains excluded members in search and allows future policy changes without rewriting identity or source history.
2. **Persist a computed actionable flag.** Simpler worklist SQL, but mixes business policy with member facts and requires recomputation after every policy change. Not chosen because the user wants later business decisions to be configurable.

## Domain and data design

Use PostgreSQL as the system of record. Add tenant-scoped tables for tenants, golden members, source-member mappings, source events/fingerprints, care gaps, claims, outcomes, ingestion runs, and rejects. Use composite tenant keys/foreign keys and tenant-aware indexes. Keep raw payloads out of logs and minimize retained raw data; store field provenance (source and event time) for relevant values. Enforce tenant scope from authenticated principal, never from a caller-controlled tenant header alone. Apply PostgreSQL RLS with a non-owner runtime role, alongside application-level tenant predicates.

Identity resolution prefers retaining separate records over false merges. Match existing tenant/source/member mappings first. For new source IDs, use deterministic normalized multi-attribute evidence; phone is supporting evidence only and never a unique key. Ambiguous candidates remain separate and receive an identity-review state. Keep matching deterministic across file order. A verified complete newer snapshot may mark absent members inactive under a documented attribution assumption; never hard-delete or apply this to partial imports.

Member source facts and operational states remain queryable regardless of outreach eligibility. Store consent as a distinct state (granted, revoked, unknown) with authoritative event time/provenance; null cannot erase known consent. Unknown cannot replace confirmed consent absent an explicit authoritative event. Equal-time/unreliable conflicts choose the restrictive value and flag the conflict. Do not infer consent time from last contact. Store deceased status/date, attribution state, phone validity/remediation state, identity-review state, gaps, outcomes, and provenance separately. Never put PHI in paths, logs, error messages, SQL bind logs, or telemetry.

## Configurable worklist policy

Implement an independent policy service with externalized, versioned configuration and an injectable `Clock`. The assessment reference date is 2026-12-16; production uses UTC time. Eligibility is evaluated before scoring. Initial policy excludes from actionable outreach: revoked or unknown consent, deceased members, inactive attribution, ambiguous identity, members with no open gaps, and invalid/missing phone numbers for phone-based outreach. Keep each member searchable and return stable reason codes in authorized search and/or worklist exclusion views. Consent verification is routed only through an approved organizational workflow.

Initial provisional scoring is risk tier × 100 (tier 4 highest), plus 10 points per distinct open gap, plus contact-recency points: never 30; >90 days 25; 61–90 days 20; 31–60 days 15; 8–30 days 5; within 7 days 0. Sort by score descending, open-gap count descending, never contacted then oldest contact, and stable golden ID ascending. Return score contributions, eligibility/reason codes, and policy version. Wrong-number outcome triggers contact remediation and suppresses repeated phone outreach until resolved. A failed contact remains distinct from successful engagement. These are provisional assessment assumptions, configurable and explicitly documented as not clinically validated.

## Ingestion and merge behavior

Provide authenticated, explicit ingestion of the seven files; do not automatically reimport on app startup. Validate envelope, types, page completeness, and expected inputs. File adapter is sufficient; no call to the fictional vendor URL. Canonical event fingerprints and tenant/source-scoped unique constraints make replay safe. Use transactions, conditional event-time upserts, and a DB-backed per-tenant lock for overlapping runs. Null/invalid values do not erase valid values. Snapshot date is the event time for fields without finer timestamps; last_contact_at applies to outreach fields; claim service_date applies to claim evidence. Equal-time conflicts resolve deterministically and conservatively for consent/death. Replaying an old snapshot must not erase newer gap closures or local outcomes. Run history may grow on replay; business state/counts must not.

Expose rejects with reason codes and opaque internal references, never raw PHI in logs or the admin view. Persist unmatched claims for later retry. Keep the admin status surface tenant-authorized and show run status/timing, file names, received/inserted/updated/unchanged/quarantined/ambiguous counts, and reject reasons.

## API and security

Implement Spring Security with opaque Bearer API tokens. Provision separate reviewer and administrator credentials through environment variables and map each validated token to a server-side principal with tenant identity and roles. Never accept tenant identity from caller parameters. A dedicated synthetic-data demo profile may assign anonymous read-only requests to a fixed demo tenant. Anonymous business access is disabled outside that profile. Reviewer credentials are required for outcome persistence; administrator credentials are required for ingestion and administrative operations. Keep reviewer credentials out of the public repository and deliver them only through the authorized submission channel.

Implement tenant-scoped APIs for member lookup, care-manager member search, actionable prioritized worklists, outcome creation, ingest administration, and ingest-run status. Put PHI-bearing lookup/search parameters in POST bodies; do not include member identifiers or PHI in URLs. Bound result sizes and use stable pagination. Responses should expose only fields needed by the caller, set sensitive results to no-store, and explain eligibility/priority without exposing unnecessary source payloads. Persist outcomes as separate idempotent events and update last-contact state only when the outcome event time is newer. The anonymous synthetic demo principal is read-only.

Health is status-only. Readiness includes database availability; liveness does not. Structured logs include opaque tenant/run identifiers and aggregate counts, never PHI. Keep SQL statement and bind logging disabled.

## Deployment and operations

Deploy on Railway with a PostgreSQL service in the same project, private database networking, persistent database storage, one application replica, and a Railway-managed public HTTPS domain. Use Java 21 and the multi-stage Dockerfile, with a non-root runtime. Configure secrets through Railway environment variables and use the readiness endpoint as the deployment health check. Do not add Kafka, Redis, Kubernetes, or other infrastructure for core scope. Add local Compose with PostgreSQL 16 and a persistent volume, `.dockerignore`, `.env.example` with placeholders only, and CI for Maven verification and Docker build. The public root URL opens without login and presents a minimal status landing page with Swagger and health links. Allow anonymous access to the landing page, aggregate-only status dashboard, Swagger, health, and readiness. Anonymous business operations are allowed only inside the synthetic demo profile and fixed demo tenant. Do not build a care-manager or worklist UI. Keep the deployment running throughout assessment review. Publish a public GitHub repository with synthetic data only; do not include source exports or credentials.

## Tests and acceptance

Test duplicate pages and full replay, file-order permutations, event-time precedence, null preservation, equal-time conflicts, ambiguous identity, qualifying/informational/unmatched claims, distinct gap counts, consent/deceased/attribution/phone eligibility, risk/gap/contact scoring, wrong-number remediation, deterministic tie-breaking, outcome idempotency and precedence, cross-tenant reads/writes, reject visibility, and readiness behavior. Verify business state is unchanged on replay while run history may change. Use generated fixtures in the public repository.

The README must contain actual run instructions and verified curl examples, assumptions, observed data issues, cuts, an architecture note of at most 300 words explaining queue/backpressure and PostgreSQL tradeoffs/partitioning/measurement at 5M records per tenant, and a truthful AI-use note of at most 150 words. State unresolved facts and actual verification results. Before submission verify public HTTPS access from an incognito browser, application and database readiness, seven-file ingestion, replay safety, tenant isolation, consent enforcement, deterministic priority, outcome persistence, persistence across application redeployment, passing tests, and absence of PHI and credentials from logs, URLs, and the public repository. If Railway or GitHub account access is unavailable, prepare configuration and exact manual steps; do not fabricate deployment status, URLs, test results, or benchmarks.

## Scaling note

For the 5M-record-per-tenant target, insert a durable queue between a rate-limited fetcher and merge workers, use bounded batches, honor 429 `Retry-After` with jitter, apply backpressure based on queue lag and database saturation, checkpoint durably, and acknowledge only after commit. Retain transactional idempotency and coordinate identity resolution across aliases. PostgreSQL provides transactions, joins, and integrity constraints but gives up easy horizontal write scaling and incurs index/WAL/vacuum overhead. Begin with tenant-aware indexes and keyset pagination; consider tenant partitioning and hash subpartitioning only after measuring. Benchmark synthetic data with `EXPLAIN (ANALYZE, BUFFERS)` and concurrent reads/ingestion, reporting hardware and p50/p95/p99; do not claim speedup before measurement. At the stated 25 records/page and 5 requests/second, the source ceiling is 125 records/second, so 5M records require at least 11.11 hours for a full pull. Real-time freshness requires incremental feeds or vendor changes.

## Finalized implementation decisions and access boundaries

- Hosting is Railway with a same-project PostgreSQL service, private networking, persistent storage, one app replica, public HTTPS, and readiness health check. No extra queue/broker/cache infrastructure is in core scope.
- Authentication uses environment-provisioned opaque reviewer/admin Bearer tokens mapped to server-side tenant principals. Anonymous read-only business access exists only in the fixed synthetic demo tenant/profile. Reviewer access writes outcomes; administrator access ingests and manages data.
- Source exports are available locally but are not committed. Validate the file adapter against them when available and authorized. Keep them out of the public repository and Docker image unless publication is explicitly authorized. Ingest all seven files before submission; never re-ingest automatically at startup.
- Core run audit persists run ID, tenant, status, start/completion, files processed, source records received, inserted/updated/unchanged/rejected/ambiguous counts, rejection reason codes, and unmatched claims. Public status exposes aggregate operational information only. Field provenance required for merge correctness is core; detailed field-level history, metrics, and durable dead-letter infrastructure are stretch.
- Railway provisioning, GitHub publication, and credential configuration require the corresponding account access. If unavailable, prepare deploy configuration and precise manual steps. Never claim unperformed deployment or verification.
