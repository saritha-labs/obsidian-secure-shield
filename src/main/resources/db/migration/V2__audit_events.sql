-- Durable security audit trail. The in-memory buffer is gone, so a restart or
-- a second instance cannot lose an audit entry.
create table audit_events (
    id uuid not null primary key,
    occurred_at timestamp(6) with time zone not null,
    correlation_id varchar(64),
    actor varchar(64) not null,
    action varchar(64) not null,
    target varchar(255)
);

create index idx_audit_occurred on audit_events (occurred_at);
create index idx_audit_action on audit_events (action);
