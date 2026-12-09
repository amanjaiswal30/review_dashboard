-- Outcome tracking: what happened to each AI finding, plus its history.

alter table finding
    add column outcome    text not null default 'OPEN',
    add column outcome_at timestamptz;

update finding set outcome_at = first_seen where outcome_at is null;

create index finding_outcome_idx on finding (reviewer_id, outcome);

create table finding_event (
    id         bigserial primary key,
    finding_id bigint not null references finding (id) on delete cascade,
    outcome    text not null,
    at         timestamptz not null default now()
);

create index finding_event_finding_idx on finding_event (finding_id, id);
