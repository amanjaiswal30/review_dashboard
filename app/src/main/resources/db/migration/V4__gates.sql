-- Merge gate decisions: one current decision per gate and PR, with whether it was published.

create table gate_decision (
    gate_id     text not null,
    pr_id       bigint not null references pull_request (id) on delete cascade,
    head_sha    text,
    state       text not null,
    description text not null,
    decided_at  timestamptz not null default now(),
    published   boolean not null default false,
    error       text,
    primary key (gate_id, pr_id)
);

-- The head commit is where a gate attaches its status.
alter table pull_request add column head_sha text;
