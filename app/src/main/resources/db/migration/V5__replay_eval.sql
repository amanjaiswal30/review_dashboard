-- Replay evaluation: run a reviewer against past PRs that later needed a bug fix, and record what it caught.
-- An eval case is (repo, introducing PR, file), taken from fix_link.

create table eval_run (
    id          bigserial primary key,
    reviewer_id text not null,
    status      text not null,          -- RUNNING, DONE, FAILED
    max_prs     int not null,
    started_at  timestamptz not null default now(),
    finished_at timestamptz,
    error       text
);

create table eval_pr (
    run_id         bigint not null references eval_run (id) on delete cascade,
    repo_id        bigint not null references repo (id),
    pr_number      int not null,
    findings       int not null default 0,
    on_buggy_files int not null default 0,
    error          text,
    primary key (run_id, repo_id, pr_number)
);

create table eval_result (
    run_id    bigint not null references eval_run (id) on delete cascade,
    repo_id   bigint not null references repo (id),
    pr_number int not null,
    path      text not null,
    caught    boolean not null,
    finding   text,
    primary key (run_id, repo_id, pr_number, path)
);
