-- Escape detection: bug-fix PRs, the PRs they trace back to, and the findings that "escaped".

create table fix_pr (
    id        bigserial primary key,
    repo_id   bigint not null references repo (id),
    number    int not null,
    url       text not null,
    title     text not null,
    merged_at timestamptz,
    reason    text not null,
    traced_at timestamptz not null default now(),
    unique (repo_id, number)
);

create table fix_link (
    fix_id             bigint not null references fix_pr (id) on delete cascade,
    introducing_number int not null,
    path               text not null,
    lines              int not null,
    primary key (fix_id, introducing_number, path)
);

create table finding_escape (
    finding_id bigint not null references finding (id) on delete cascade,
    fix_id     bigint not null references fix_pr (id) on delete cascade,
    found_at   timestamptz not null default now(),
    primary key (finding_id, fix_id)
);

create index fix_link_intro_idx on fix_link (introducing_number, path);
