CREATE TABLE tenant (
    tenant_id UUID PRIMARY KEY,
    tenant_key TEXT NOT NULL UNIQUE,
    display_name TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE member (
    tenant_id UUID NOT NULL,
    member_id UUID NOT NULL,
    source_member_key TEXT,
    first_name TEXT,
    last_name TEXT,
    phone TEXT,
    phone_valid BOOLEAN,
    consent_state TEXT NOT NULL DEFAULT 'unknown' CHECK (consent_state IN ('granted','revoked','unknown')),
    deceased BOOLEAN NOT NULL DEFAULT false,
    attribution_state TEXT NOT NULL DEFAULT 'active' CHECK (attribution_state IN ('active','inactive','unknown')),
    identity_review_state TEXT NOT NULL DEFAULT 'clear' CHECK (identity_review_state IN ('clear','ambiguous','reviewed')),
    last_contact_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, member_id),
    CONSTRAINT member_tenant_fk FOREIGN KEY (tenant_id) REFERENCES tenant (tenant_id)
);
CREATE UNIQUE INDEX member_source_key_uq ON member (tenant_id, source_member_key) WHERE source_member_key IS NOT NULL;

CREATE TABLE source_event (
    tenant_id UUID NOT NULL,
    event_id UUID NOT NULL,
    source_name TEXT NOT NULL,
    event_fingerprint TEXT NOT NULL,
    event_time TIMESTAMPTZ NOT NULL,
    payload JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, event_id),
    UNIQUE (tenant_id, event_fingerprint),
    FOREIGN KEY (tenant_id) REFERENCES tenant (tenant_id)
);

CREATE TABLE source_member_mapping (
    tenant_id UUID NOT NULL,
    source_name TEXT NOT NULL,
    source_member_key TEXT NOT NULL,
    member_id UUID NOT NULL,
    identity_state TEXT NOT NULL DEFAULT 'resolved' CHECK (identity_state IN ('resolved','ambiguous','unmatched')),
    PRIMARY KEY (tenant_id, source_name, source_member_key),
    FOREIGN KEY (tenant_id, member_id) REFERENCES member (tenant_id, member_id)
);

CREATE TABLE care_gap (
    tenant_id UUID NOT NULL,
    gap_id UUID NOT NULL,
    member_id UUID NOT NULL,
    measure_key TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('open','closed','unknown')),
    snapshot_date DATE,
    provenance JSONB,
    PRIMARY KEY (tenant_id, gap_id),
    UNIQUE (tenant_id, member_id, measure_key),
    FOREIGN KEY (tenant_id, member_id) REFERENCES member (tenant_id, member_id)
);

CREATE TABLE claim (
    tenant_id UUID NOT NULL,
    claim_id UUID NOT NULL,
    member_id UUID,
    external_claim_key TEXT NOT NULL,
    measure_key TEXT,
    service_date DATE,
    claim_state TEXT NOT NULL CHECK (claim_state IN ('qualifying','informational','unmatched')),
    closes_gap BOOLEAN NOT NULL DEFAULT false,
    payload JSONB,
    PRIMARY KEY (tenant_id, claim_id),
    UNIQUE (tenant_id, external_claim_key),
    FOREIGN KEY (tenant_id, member_id) REFERENCES member (tenant_id, member_id)
);

CREATE TABLE outcome (
    tenant_id UUID NOT NULL,
    outcome_id UUID NOT NULL,
    member_id UUID NOT NULL,
    idempotency_key TEXT NOT NULL,
    outcome_type TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    details JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, outcome_id),
    UNIQUE (tenant_id, idempotency_key),
    FOREIGN KEY (tenant_id, member_id) REFERENCES member (tenant_id, member_id)
);

CREATE TABLE ingestion_run (
    tenant_id UUID NOT NULL,
    run_id UUID NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('started','completed','failed','rejected')),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    files_processed INTEGER NOT NULL DEFAULT 0,
    records_received INTEGER NOT NULL DEFAULT 0,
    inserted_count INTEGER NOT NULL DEFAULT 0,
    updated_count INTEGER NOT NULL DEFAULT 0,
    unchanged_count INTEGER NOT NULL DEFAULT 0,
    rejected_count INTEGER NOT NULL DEFAULT 0,
    ambiguous_count INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, run_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant (tenant_id)
);

CREATE TABLE ingestion_reject (
    tenant_id UUID NOT NULL,
    reject_id UUID NOT NULL,
    run_id UUID NOT NULL,
    reason_code TEXT NOT NULL,
    source_reference TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, reject_id),
    FOREIGN KEY (tenant_id, run_id) REFERENCES ingestion_run (tenant_id, run_id)
);

CREATE INDEX member_tenant_name_idx ON member (tenant_id, last_name, first_name);
CREATE INDEX gap_worklist_idx ON care_gap (tenant_id, member_id, status);
CREATE INDEX claim_member_date_idx ON claim (tenant_id, member_id, service_date);
CREATE INDEX run_tenant_started_idx ON ingestion_run (tenant_id, started_at DESC);
