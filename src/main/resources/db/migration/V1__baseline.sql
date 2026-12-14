-- Baseline schema. Portable types only: the same file runs on H2 (tests) and
-- PostgreSQL (deployment). Hibernate validates the mapping against this schema,
-- so the entity classes and this file must stay in step.

create table members (
    id uuid not null primary key,
    username varchar(64) not null unique,
    password_hash varchar(100) not null,
    full_name varchar(120) not null,
    date_of_birth date,
    government_id_number varchar(512),
    primary_phone varchar(32),
    accessibility_notes varchar(1024),
    guardian_name varchar(120),
    guardian_phone varchar(32),
    status varchar(20) not null,
    role varchar(20) not null,
    suspension_reason varchar(200),
    outstanding_fines_amount numeric(38, 2),
    outstanding_fines_currency varchar(3),
    total_fees_paid_amount numeric(38, 2),
    total_fees_paid_currency varchar(3),
    mfa_enabled boolean not null default false,
    mfa_secret varchar(64),
    marketing_consent boolean not null default false,
    analytics_consent boolean not null default false,
    deleted boolean not null default false,
    version bigint not null default 0,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone,
    created_by_staff_id varchar(64),
    updated_by_staff_id varchar(64)
);

create index idx_members_deleted_updated on members (deleted, updated_at);

create table book_copies (
    id uuid not null primary key,
    title varchar(200) not null,
    available boolean not null default true
);

create table loans (
    id uuid not null primary key,
    member_id uuid,
    copy_id uuid,
    borrowed_at timestamp(6) with time zone,
    due_at date,
    returned boolean not null default false
);

create index idx_loans_member on loans (member_id);

create table payment_transactions (
    id uuid not null primary key,
    member_username varchar(64) not null,
    amount_value numeric(38, 2),
    amount_currency varchar(3),
    refunded_value numeric(38, 2),
    refunded_currency varchar(3),
    status varchar(24) not null,
    provider varchar(32) not null,
    provider_ref varchar(80),
    card_last4 varchar(4),
    idempotency_key varchar(100) not null unique,
    description varchar(200),
    failure_reason varchar(120),
    next_action_url varchar(300),
    version bigint not null default 0,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone
);

create index idx_payment_tx_member on payment_transactions (member_username);
create index idx_payment_tx_provider_ref on payment_transactions (provider_ref);
create index idx_payment_tx_created on payment_transactions (created_at);

create table payment_methods (
    id uuid not null primary key,
    member_username varchar(64) not null,
    provider varchar(32) not null,
    token varchar(512) not null,
    brand varchar(20) not null,
    last4 varchar(4) not null,
    exp_month integer not null,
    exp_year integer not null,
    fingerprint varchar(64) not null,
    active boolean not null default true,
    created_at timestamp(6) with time zone not null,
    constraint uk_payment_method_member_fingerprint unique (member_username, fingerprint)
);

create table payment_refunds (
    id uuid not null primary key,
    transaction_id uuid not null,
    amount_value numeric(38, 2),
    amount_currency varchar(3),
    reason varchar(200),
    status varchar(16) not null,
    provider_ref varchar(80),
    failure_reason varchar(120),
    created_at timestamp(6) with time zone not null
);

create index idx_payment_refund_tx on payment_refunds (transaction_id);
create index idx_payment_refund_ref on payment_refunds (provider_ref);

create table payment_webhook_events (
    event_id varchar(100) not null primary key,
    type varchar(60) not null,
    received_at timestamp(6) with time zone not null
);

create table payment_locks (
    lock_key varchar(120) not null primary key,
    lock_owner varchar(64) not null,
    expires_at timestamp(6) not null
);

create table shared_state (
    store_key varchar(200) not null primary key,
    store_value varchar(2048) not null,
    expires_at timestamp(6) with time zone not null
);

create index idx_shared_state_expiry on shared_state (expires_at);
