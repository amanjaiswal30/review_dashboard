-- Generic schema: nothing here names a vendor. Sources and reviewers are ids from config.

create table repo (
    id          bigserial primary key,
    source_id   text not null,
    full_name   text not null,
    sync_cursor timestamptz,
    unique (source_id, full_name)
);

create table pull_request (
    id              bigserial primary key,
    repo_id         bigint not null references repo (id),
    external_id     text not null,
    number          int not null,
    title           text not null,
    author          text not null,
    url             text not null,
    state           text not null,
    is_draft        boolean not null,
    additions       int not null default 0,
    deletions       int not null default 0,
    changed_files   int not null default 0,
    ci_state        text not null default 'NONE',
    created_at      timestamptz not null,
    ready_at        timestamptz,
    first_review_at timestamptz,
    merged_at       timestamptz,
    closed_at       timestamptz,
    updated_at      timestamptz not null,
    synced_at       timestamptz not null default now(),
    unique (repo_id, external_id)
);

create index pull_request_open_idx on pull_request (state) where state = 'OPEN';

create table pr_reviewer (
    pr_id        bigint not null references pull_request (id) on delete cascade,
    login        text not null,
    requested    boolean not null,
    state        text,
    responded_at timestamptz,
    primary key (pr_id, login)
);

create table finding (
    id          bigserial primary key,
    pr_id       bigint not null references pull_request (id) on delete cascade,
    reviewer_id text not null,
    external_id text not null,
    thread_id   text,
    path        text,
    line        int,
    severity    text not null,
    category    text not null,
    summary     text not null,
    url         text not null,
    is_resolved boolean not null,
    created_at  timestamptz,
    first_seen  timestamptz not null default now(),
    unique (pr_id, reviewer_id, external_id)
);

create index finding_open_idx on finding (pr_id) where not is_resolved;
create index finding_reviewer_idx on finding (reviewer_id, created_at);
