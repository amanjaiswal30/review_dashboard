# Review Dashboard

A plug-and-play code review dashboard. Point it at any GitHub (github.com, Enterprise Cloud or
Enterprise Server), plug in whichever AI code review tools you use, and get one ranked review queue
plus a scorecard of what each AI reviewer actually finds.

Nothing in the core knows about a specific vendor. Code hosts, AI reviewers and notifiers are
**plugins**, selected by a `type:` key in one config file.

```
            config/reviewlens.yaml
                     │
   ┌─────────────────┼──────────────────────┐
   ▼                 ▼                      ▼
SourceConnector   ReviewerAdapter        Notifier          ← ports (core module, no vendor code)
 github            comment-pattern        log
 (gitlab…)         check-annotations      (slack…)
                   (custom…)
   │                 │
   └──► sync engine ─┴──► Postgres ──► REST API ──► React UI
```

## Quick start

Prerequisites: JDK 17 or newer, Docker (for Postgres), Node 20+ (only to rebuild the UI).

```bash
# 1. Database
docker compose -f infra/docker-compose.yml up -d

# 2. Config and secrets
cp config/reviewlens.example.yaml config/reviewlens.yaml   # edit repos, bot logins, check names
cp .env.example .env                                       # set SOURCE_TOKEN

# 3. UI (optional; the API works without it)
cd frontend && npm install && npm run build && cd ..

# 4. Run
./gradlew :app:bootRun
```

Open http://localhost:8080. The **Setup & health** page (and the start-up log) shows a readiness report:
whether each code host is reachable with your token, and what each AI reviewer is matching.
API docs: http://localhost:8080/swagger-ui.html

### Token

Create a fine-grained token (or a classic token with `repo` read scope) with read access to
**Pull requests, Contents, Checks and Metadata** on the repos you list. Put it in `.env` as
`SOURCE_TOKEN`; never commit it.

| Host | `graphqlUrl` |
| --- | --- |
| github.com / Enterprise Cloud | `https://api.github.com/graphql` |
| Enterprise Cloud with data residency (GHE.com) | `https://api.<subdomain>.ghe.com/graphql` |
| Enterprise Server | `https://<host>/api/graphql` |

## Demo mode: see a fully populated dashboard

A real repo needs months of history before the numbers mean anything. Demo mode generates that history: two repos (`acme/payments-service`, `acme/web-app`), about 650 PRs over 180 days, and three AI reviewers with different track records. It runs through the same sync, classification, escape detection, gate and replay code as real data. Use its own database, so demo data never mixes with yours:

```bash
docker compose -f infra/docker-compose.yml exec postgres createdb -U reviews reviews_demo
DB_URL=jdbc:postgresql://localhost:5432/reviews_demo REVIEWLENS_CONFIG=config/demo.yaml ./gradlew :app:bootRun
```

(PowerShell: `$env:DB_URL="jdbc:postgresql://localhost:5432/reviews_demo"; $env:REVIEWLENS_CONFIG="config/demo.yaml"; ./gradlew :app:bootRun`)

The first sync takes under a minute. Escape detection runs automatically shortly after start-up; you can also trigger it from the Warnings → bugs page. What to look for:

| Bot | Behaviour | What the dashboard should show |
| --- | --- | --- |
| `sharp-ai` | few comments, mostly acted on | high fix rate, low noise, trusted by the merge gate |
| `chatty-ai` | many comments, mostly nits | low fix rate, high noise, many findings per PR, never trusted by the gate |
| `trial-ai` | installed 30 days ago | little data, close to the trust threshold |

On the Test on past bugs page, run `heuristic-baseline`. The rule-based baseline lands near chance, `sharp-ai`'s recorded findings do much better, and `chatty-ai` looks good on recall only because it comments on everything (check its findings per PR and on-target share).

Links in demo PRs point to `example.invalid`; they go nowhere.

## Getting real numbers from your own repo

The scorecard only counts findings whose story has ended: the PR merged or closed, or someone fixed, dismissed or resolved the comment. Until then every rate shows "–". To read more history:

1. In `config/reviewlens.yaml`, set `sync.backfillDays` (for example 180) and, under `escapes:`, `lookbackDays: 180` and `maxFixPrs: 100`.
2. Clear the sync cursor so older PRs are fetched (raising `backfillDays` alone does nothing once a repo has synced):
   ```bash
   docker compose -f infra/docker-compose.yml exec postgres psql -U reviews -d reviews -c "update repo set sync_cursor = null;"
   ```
3. Restart, click **Fetch latest PRs** (a large repo can take a while), then **Look for new ones** on the Warnings → bugs page.

Numbers are most meaningful on a repo you work on, where the AI reviewer has been installed for a few months.

## AI reviewer scorecard (outcome tracking)

For every finding from every configured AI reviewer, the dashboard decides what happened to it,
using only the normalised data, so it works the same for any reviewer:

| Outcome | Rule |
| --- | --- |
| **FIXED** | The code the comment points at changed in a later commit (GitHub marks the thread *outdated*), or an annotation disappeared from the latest commit |
| **DISMISSED** | A human replied with a dismissal phrase ("false positive", "won't fix", "by design", …) or the comment has more 👎 than 👍 |
| **ACKNOWLEDGED** | Thread resolved without a code change or an objection |
| **IGNORED** | PR merged while the finding was still open and untouched |
| **ABANDONED** | PR closed without merging (excluded from rates) |
| **OPEN** | Still open on an open PR |

Precedence: DISMISSED > FIXED > ACKNOWLEDGED > PR state. Every outcome change is kept in
`finding_event`, so history is never lost.

The **AI reviewers** page shows, per reviewer and window (7/30/90 days): fix rate, noise rate,
ignore rate, findings per 100 changed lines, and a breakdown by severity and category with example
findings for each outcome. Rates are over closed findings and always shown with their counts.

Dismissal phrases can be customised under `outcomes.dismissPhrases` in the config.

**Known limits:** "outdated" also fires when nearby code is reformatted or moved, so FIXED can be
slightly over-counted; a fix made in a different file than the comment points at shows as
ACKNOWLEDGED (if resolved) or IGNORED (if merged). Treat rates as trends, and read the examples.

API: `GET /api/reviewers?days=30`, `GET /api/reviewers/{id}/breakdown?by=severity|category`,
`GET /api/reviewers/{id}/findings?outcome=FIXED`.

## Escape detection

Every few hours (and on demand from the **Escapes** page) the dashboard:

1. finds merged **bug-fix PRs**: title starts with revert / fix / hotfix / bugfix, or a label such as
   `bug`, `hotfix`, `regression` (configurable under `escapes:`);
2. reads each fix's diff and takes the lines it changed in the old code;
3. runs **git blame** (GitHub GraphQL) on those lines to find which PR last wrote them;
4. marks AI findings on that PR, **in the same file**, that people ignored, dismissed or acknowledged
   without a change, as **ESCAPED**.

The scorecard gains an **escape rate**: of the findings people did not act on, how many a later fix
suggests were right. The Warnings → bugs page lists each one with the original PR and the fix PR.

**Precision:** matching is by PR and file, not by exact line, because line numbers shift between the
original PR and the fix. A large file touched by both a finding and an unrelated fix can produce a
false escape, so each entry links to both PRs for a quick check. Fix detection relies on titles and
labels, so repos that don't label fixes will show fewer escapes.

## Comparing reviewers and cost

The **Compare** page puts two AI reviewers side by side, counting only PRs where **both** left
findings, so neither gets credit for code the other never saw. It shows fix, noise and ignore rates,
escapes, overlap (same PR and file within 3 lines), findings only one reviewer caught, and of those,
how many were useful (fixed or escaped): the clearest signal of unique value.

Add an optional cost to any reviewer to get **cost per useful finding** on the scorecard:

```yaml
reviewers:
  - id: my-ai-bot
    type: comment-pattern
    cost: { monthly: 300, currency: USD }
```

Cost is pro-rated to the window (30-day month); useful = fixed + escaped.

## Notifications and the merge gate

**Digest.** A daily message, sent through any notifier (`slack-webhook`, `teams-webhook`, a generic `webhook`, or `log`):

- PRs waiting longer than the review SLA for a first human review
- PRs merged in the last day with open or ignored high-severity AI findings
- New escapes
- One line per AI reviewer: findings, % fixed, % dismissed, escapes

Preview it, or send it now, from the **Setup & health** page (`GET /api/digest/preview`, `POST /api/digest/send`). Set `digest.enabled: true` to schedule it.

**Merge gate.** A gate plugin (`github-status`) posts a commit status on each open PR's head commit. The status is:

- **failure** while a *trusted* AI reviewer has open findings of the blocking severities
- **success** otherwise

A reviewer is trusted only when, over the last 90 days, at least `minFixRate`% of its closed findings were fixed, with at least 10 closed. That is the point of the outcome data: a bot whose comments get ignored can't block anyone, and one that is usually right can.

Safety defaults:

- `repos` is required, so the gate is opt-in per repository.
- `dryRun` is on: decisions are stored and shown on the PR page, but nothing is posted.
- A status is only re-posted when the decision or the head commit changes.

To enforce it, turn dry run off, then add the context (`review-dashboard/ai-findings`) as a required status check in the branch protection rules. The gate's token needs **Commit statuses: write** on those repos. To unblock a PR, people fix the code, reply with a dismiss phrase, or resolve the thread, exactly as they would anyway.

## Replay evaluation

Live outcome tracking tells you how a reviewer did on the PRs it happened to see. Replay asks a sharper question: **given the PRs that later turned out to contain bugs, which reviewer would have caught them?**

1. **Cases come from escape detection.** Each merged bug fix is traced (git blame) to the earlier PRs that wrote the lines it changed, and to those files. That gives a set of real past PRs with known-buggy files, built from your own history with no labelling.
2. **Replay.** Each case PR is fetched with its original diff and fed to a *replayable* reviewer (`replayers:` in the config). The reviewer never sees the fix.
3. **Score.** A case file is **caught** if the reviewer raised any finding on it. The scores are:
   - **file recall:** buggy files flagged ÷ buggy files
   - **PR recall:** PRs with at least one buggy file flagged
   - **findings per PR:** the volume you'd have to read
   - **on target:** the share of findings that landed on a buggy file

The live AI reviewers get the same scores from what they *actually said at the time* ("recorded"), counted only over PRs they reviewed. That makes the table a like-for-like comparison: the bot you pay for, a local model, a rule-based baseline, or a new tool you're trialling, all on the same bugs.

`command-replay` runs any command. The PR arrives as JSON on stdin:

```json
{"repo": "o/r", "number": 12, "title": "...", "body": "...", "files": [{"path": "src/a.c", "status": "modified", "patch": "@@ ..."}]}
```

It writes findings to stdout, either as an array or as `{"findings": [...]}`:

```json
{"findings": [{"path": "src/a.c", "line": 42, "severity": "high", "category": "memory", "summary": "..."}]}
```

Two free examples are in `examples/replay/`:

- `heuristic_reviewer.py`: a few regex rules and no setup. It's the floor any real reviewer should clear.
- `ollama_reviewer.py`: a local model through [Ollama](https://ollama.com), using only the standard library.

Runs execute one at a time in the background; start them from the **Test on past bugs** page or with `POST /api/eval/runs?reviewer=<id>&maxPrs=25`.

**Read the numbers with care:**

- Matching is by file, because blame maps a fix to files. A reviewer can flag the right file for the wrong reason, and the fix may touch lines that weren't the bug. Treat recall as an estimate for comparing reviewers on the *same* cases, and look at the per-case details.
- Models trained on public code may already have seen the later fix, which flatters them on open-source repos.
- Case PRs need their diff from the code host: replay makes REST calls per PR, so start small.

## Public benchmark: AI reviewers on real past bugs in open-source repos

A command-line tool (module `benchmark`, no database needed) that answers: *across public repos, which AI reviewer
would have warned about bugs that actually happened?* It uses the same plugins and scoring as the dashboard's replay page.

```bash
cp config/benchmark.example.yaml config/benchmark.yaml      # list repos, bots and replayers
./gradlew :benchmark:run --args="discover config/benchmark.yaml"
./gradlew :benchmark:run --args="run config/benchmark.yaml"
```

1. **`discover`** samples the 30 most recently updated PRs of each repo and lists which bots comment there, with their exact logins.
   Keep repos where an AI reviewer is active and copy the logins into `bots:`.
2. **`run`**, for each repo:
   - finds merged bug fixes, traces them with git blame to the earlier PRs and files they changed (the test cases),
   - fetches just those PRs,
   - scores each installed bot on what it said at the time, counting only PRs it commented on,
   - replays the cases through any `replayers` (rule-based baseline, a local model…), giving them the original diff only,
   - writes `benchmark-results/leaderboard.md`, `cases.csv` and `results.json`.

Everything fetched is cached under `benchmark-results/cache/`, so re-scoring after a config change is free and an interrupted
run resumes; add `--refresh` to fetch again. The token comes from `SOURCE_TOKEN` in `.env`; public repos need no extra scopes.
Budget roughly one GraphQL call per fix plus one blame call per changed file, so start with a few repos and
`maxFixPrsPerRepo: 50`.

The leaderboard carries its own method and caveats: file-level matching, blame noise, and public fixes that models may
have been trained on. Keep them with any published numbers.

## Plugging in an AI reviewer

Most AI review tools either post inline review comments or publish check-run annotations.
Both are handled by config alone:

```yaml
reviewers:
  - id: my-ai-bot                 # any name; shown in the UI
    type: comment-pattern         # bots that post review comments
    match: { authors: ["<bot-login>"] }
    severity:                     # first matching rule wins, else UNKNOWN
      CRITICAL: "(?i)\\bcritical\\b"
      HIGH: "(?i)\\b(high|major)\\b"
      LOW: "(?i)\\b(nit|minor)\\b"
    category:
      security: "(?i)injection|xss|secret"

  - id: my-ai-check
    type: check-annotations       # tools that report via check runs
    match: { checkNames: ["<check-name>"] }
```

Tuning tip: collect 10–20 real comments from the bot, restart, and look at the **Unknown severity**
column on the overview page. Adjust regexes until it is under about 10%.

## Writing a new plugin

1. Create a module under `plugins/` that depends only on `:core`.
2. Implement the port (`SourceConnector`, `ReviewerAdapter` or `Notifier`) and a `PluginFactory`
   whose `type()` is the YAML name.
3. Register the factory in `src/main/resources/META-INF/services/dev.reviewlens.core.port.PluginFactory`.
4. Test it by extending the contract kit, e.g. `class MyReviewerTest extends ReviewerAdapterContract`
   (from `testFixtures(project(":core"))`).
5. Either add it to `app/build.gradle.kts` as `runtimeOnly`, or build its JAR and drop it into
   `plugins-runtime/`, then start the app with
   `java -Dloader.path=plugins-runtime -jar app/build/libs/review-dashboard.jar`.

A reviewer adapter is a pure function from a PR snapshot to findings, so it needs no network code:
the source plugin has already fetched every comment and annotation.

## What the screens call things

The UI uses everyday words; the code, API and this README's architecture section use the technical ones.

| On screen | In code / API | Meaning |
| --- | --- | --- |
| PRs to review | review queue | open PRs ranked by wait × risk |
| Bot report card | scorecard | what happened to each bot's comments |
| AI comment | finding | one comment from an AI reviewer |
| Fixed / Rejected / Noted, not fixed / Ignored / PR closed / Waiting | FIXED / DISMISSED / ACKNOWLEDGED / IGNORED / ABANDONED / OPEN | outcomes |
| Became a bug, Warnings → bugs | ESCAPED, escapes | ignored or rejected, then a later bug fix changed that file |
| Acted on / Rejected / Ignored / Became bugs | fixRate / noiseRate / ignoreRate / escapeRate | shares of finished comments |
| Test on past bugs | replay evaluation | run a bot on old PRs that later needed fixes |
| Bug files spotted / Comments on a bug file | fileRecall / onTargetShare | replay scores |
| Merge check, trial mode | gate, dryRun | pass/fail status on PRs |
| Daily summary message | digest | daily message to notifiers |
| Setup & health, Fetch latest PRs | plugins page, sync | connections and manual sync |

## Architecture

### Overall shape

The system is a **hexagonal (ports and adapters) monolith**. A small core defines the data model and a handful of
interfaces ("ports"). Everything that touches the outside world (a code host, an AI reviewer, Slack, a merge check) is a
**plugin** that implements one port. The Spring Boot app wires plugins together from one YAML file, runs the pipelines,
stores results in Postgres, and serves a REST API and a React UI.

```mermaid
flowchart LR
    subgraph Outside
        GH[(Code host<br/>GitHub / demo)]
        BOT[AI reviewers<br/>comments / annotations]
        CMD[Replay commands<br/>scripts, local models, CLIs]
        CHAT[Slack / Teams / webhooks]
    end
    subgraph Plugins
        SRC[SourceConnector]
        RA[ReviewerAdapter]
        RR[ReplayableReviewer]
        NT[Notifier]
        GT[Gate]
    end
    subgraph App[Spring Boot app]
        CFG[Config loader +<br/>Plugin registry]
        SYNC[Sync engine]
        CLS[Outcome classifier]
        ESC[Escape detection]
        GATE[Gate service]
        EVAL[Replay evaluation]
        DIG[Digest]
        API[REST API]
    end
    DB[(Postgres)]
    UI[React UI]

    GH --> SRC --> SYNC
    BOT -. comments live in PRs .-> GH
    SYNC --> RA --> CLS --> DB
    SRC --> ESC --> DB
    SRC --> EVAL
    CMD --> RR --> EVAL --> DB
    SYNC --> GATE --> GT --> GH
    DB --> DIG --> NT --> CHAT
    CFG -.builds.-> SRC & RA & RR & NT & GT
    DB --> API --> UI
```

Three rules hold everywhere:

1. **The core knows no vendor.** `core` has no HTTP client, no GitHub types, no Spring. A plugin translates a vendor's
   data into core records (`PullRequestSnapshot`, `Finding`, `FixTrace`) and back.
2. **Reviewer adapters are pure functions.** `extract(PullRequestSnapshot) → List<Finding>` makes no network calls. The
   source fetches once per PR and every adapter reads the same snapshot, so adding a reviewer costs no API quota.
3. **Every number is recomputed from stored facts.** Outcomes are re-derived on every sync of a PR, and scores are SQL
   over the stored findings. Nothing is a hand-maintained counter, so changing a rule and re-syncing fixes history.

### Modules

| Module | Role | Depends on |
| --- | --- | --- |
| `core` | Model records, ports, `PluginConfig`, outcome classifier, escape helpers; contract test kit in `testFixtures` | nothing (JDK only) |
| `plugins/source-github` | `github` source (GraphQL + REST) and `github-status` gate | core, Jackson |
| `plugins/source-demo` | `demo` source: deterministic synthetic history | core |
| `plugins/reviewer-comment-pattern` | `comment-pattern` adapter: bots that comment on PRs | core |
| `plugins/reviewer-check-annotations` | `check-annotations` adapter: tools that annotate CI check runs | core |
| `plugins/reviewer-command` | `command-replay` replayable reviewer: any command, JSON in/out | core, Jackson |
| `plugins/notifier-log` | `log` notifier and `log` gate (for trials and demos) | core |
| `plugins/notifier-webhook` | `slack-webhook`, `teams-webhook`, generic `webhook` notifiers | core |
| `app` | Spring Boot: config, registry, pipelines, Postgres store, REST API, serves the UI | core (plugins only at runtime) |
| `benchmark` | Command-line public benchmark over open-source repos (no database) | core, plugins at runtime |
| `frontend` | React 18 + Vite + TanStack Query; built into the app's static resources | REST API |

The app depends on plugins only as `runtimeOnly`: it never imports a plugin class. Extra plugin JARs can be dropped into
`plugins-runtime/` and are picked up through `loader.path` without rebuilding.

### Plugin system

```mermaid
flowchart LR
    Y[reviewlens.yaml] --> L[Config loader<br/>placeholders, validation]
    L --> R[Plugin registry]
    SL[ServiceLoader<br/>META-INF/services] --> R
    R -->|type + port → factory| F[PluginFactory.create]
    F --> P[Plugin instance]
    P --> H[check → HealthReport<br/>readiness report]
```

- **Ports** (in `core/port`): `SourceConnector`, `ReviewerAdapter`, `ReplayableReviewer`, `Notifier`, `Gate`. All extend
  `Plugin` (`id()` and `check()`).
- **Factories**: each plugin ships a `PluginFactory<P>` declaring its `type` (the string used in YAML) and its port. The
  registry finds factories with Java's `ServiceLoader` and refuses to start if two claim the same type for the same port.
- **Config**: `ReviewLensConfigLoader` reads the YAML with SnakeYAML, resolves `${ENV_VAR}` placeholders (auto-quoting bare
  ones so YAML doesn't choke), and hands each plugin block to its factory as a `PluginConfig`. A `PluginConfig` is a
  typed view over the raw map (`string`, `integer`, `duration`, `stringList`, `section`); each factory validates its own
  keys and fails start-up with a message naming the plugin and key.
- **Readiness**: after start-up every plugin's `check()` runs (GitHub: token valid, repos reachable, server features;
  command reviewer: executable present), and the result is logged and shown on the Setup & health page.
- **Capabilities**: sources declare what they can do (`RESOLVABLE_THREADS`, `CHECK_ANNOTATIONS`, `FIX_HISTORY`, ...), so
  features degrade gracefully on hosts that lack something.

### Source connectors

The contract: `repositories()`, `changedSince(repo, since)` returning normalised `PullRequestSnapshot`s, and optionally
`traceFixes(repo, since, rules)` and `replayInput(repo, number)`.

**GitHub** (`source-github`):

- **Two-phase sync.** A cheap LIST query pages through PRs sorted by `updatedAt` and stops at the cursor. Only changed
  PRs go to the DETAIL query, fetched in batches of 10 with `nodes(ids:)`: review threads (resolved/outdated flags,
  comments, reactions), reviews and requests, CI rollup, head commit, and optionally check-run annotations.
- **Server probing.** At start-up it introspects the GraphQL schema, so the same plugin works on github.com, GHE.com
  and GitHub Enterprise Server versions that lack newer fields.
- **Rate limits.** Every response's `rateLimit` is tracked; the client paces itself and waits (up to a configured
  limit) instead of failing. Transient errors are retried with backoff.
- **Fix tracing** (escapes): lists merged PRs whose title or labels mark them as fixes, reads each fix's diff over REST,
  takes the lines it deleted or changed (`DiffLines`), and asks GraphQL `blame` on the fix's parent commit which PR last
  wrote those lines (`BlameMapper`). Output: `FixTrace(fix PR → [introducing PR, path, lines])`.
- **Replay input**: REST `pulls/{n}` and `pulls/{n}/files` (up to 300 files) give the title, description and per-file patch.
- **REST base** is derived from the GraphQL URL, so one setting covers all GitHub flavours.

**Demo** (`source-demo`): generates PRs, threads, replies and bug fixes from a seed, anchored to the current day so a
restart reproduces the same history. It implements the same three methods, so the rest of the system can't tell it apart.

### Reviewer adapters

An adapter turns comments already in the snapshot into `Finding(reviewerId, externalId, threadId, path, line, severity,
category, summary, url, resolved, ...)`.

- `comment-pattern`: matches thread comments by author login (bot logins differ per host), skips summaries via
  `ignoreIf`, and takes severity and category from the first matching regex rule. One config block per bot.
- `check-annotations`: reads annotations from named check runs and maps their level to a severity.

A shared contract test (`ReviewerAdapterContract` in `core` test fixtures) checks every adapter against the same
snapshots: no findings from an empty PR or from other people's comments, findings from its own bot, every field
filled, and ids unique within a PR.

### Sync engine

```mermaid
sequenceDiagram
    participant S as Scheduler (every sync.interval)
    participant E as SyncEngine
    participant P as SourceConnector
    participant A as ReviewerAdapters
    participant C as OutcomeClassifier
    participant D as Postgres
    S->>E: runAll()
    E->>P: changedSince(repo, cursor)
    loop each changed PR
        E->>D: upsert pull_request, pr_reviewer
        E->>A: extract(snapshot)
        A-->>E: findings
        E->>C: classify(snapshot, finding)
        E->>D: replace findings, record outcome changes
    end
    E->>D: move cursor to newest updatedAt
    E->>D: mark escapes for this repo
    E->>E: evaluate gates for open PRs
```

- One worker per source (fixed thread pool, Java 17 compatible), repos sequentially within a source.
- **Cursor** per repo = newest `updatedAt` stored. It only moves after the whole batch is stored, so a crash re-reads
  rather than skips. First sync starts `backfillDays` back.
- **Idempotent writes**: PRs upsert on `(repo, number)`; findings are replaced per `(PR, reviewer)` with stable ids, so
  re-syncing never duplicates.
- Caches (`queue`, `summary`, Caffeine) are cleared after each sync.

### Outcome classifier (the core of the product)

A pure function in `core/outcome`: `(PR snapshot, finding) → Outcome`. Precedence:

1. **DISMISSED**: a human reply contains a dismissal phrase ("false positive", "won't fix", "by design", ...; configurable),
   or the finding has more 👎 than 👍. Replies from the bot itself never count.
2. **FIXED**: the thread is *outdated*: the code it pointed at changed after the comment.
3. **ACKNOWLEDGED**: the thread was resolved without a code change.
4. Otherwise the PR's state decides: merged → **IGNORED**, closed → **ABANDONED**, open → **OPEN**.
5. **ESCAPED** is never assigned here. Escape detection sets it later, and it is sticky (a re-sync can't undo it).

Every change of outcome is appended to `finding_event`, so history (OPEN → FIXED, IGNORED → ESCAPED) is kept.

### Escape detection

Runs every `escapes.interval` and on demand. For each repo it asks the source for `traceFixes`, stores `fix_pr` and
`fix_link(fix → introducing PR, path)`, then one SQL statement marks findings as ESCAPED when the introducing PR had an
IGNORED, DISMISSED or ACKNOWLEDGED finding **in the same file**, linking them in `finding_escape`. Matching is by file
because blame lines live in the fix's coordinates, not the original PR's.

### Scorecard, compare and cost

All SQL over `finding`, windowed by days:

- **Rates** use only *closed* findings (fixed + dismissed + acknowledged + ignored + escaped). Open and abandoned are
  excluded, which is why a new install shows "–" until PRs finish. Under 10 closed findings, a reviewer is flagged
  *low sample*.
- **Per 100 changed lines** normalises volume by PR size.
- **Compare** restricts both reviewers to PRs where both left findings, and counts overlap as findings on the same file
  within ±3 lines.
- **Cost per useful finding** = monthly cost pro-rated to the window (30-day months) ÷ (fixed + escaped).

### Review queue

Open, non-draft PRs ranked by `priority = hours waiting × risk weight`. The weight starts at 1 and rises with open
critical/high findings, large diffs and failing CI. The function (`Ranking`) is pure and returns the factors that raised
the weight, so the UI can say *why* a PR ranks where it does.

### Merge gate

After each sync, `GateService` evaluates every open PR of the repo for each configured gate:

1. **Trusted reviewers** = those with 90-day fix rate ≥ `minFixRate` and not low sample.
2. **Decision** = FAILURE if a trusted reviewer has an OPEN finding in the blocking `severities`, else SUCCESS, with a
   description naming the reviewers.
3. The decision is stored in `gate_decision`. It is **published** (through the `Gate` plugin, e.g. a GitHub commit
   status on the PR's head commit) only when `dryRun` is false and the state, description or head commit changed.

`repos` is required (opt-in per repository) and `dryRun` defaults to true.

### Digest and notifiers

`DigestService` builds one message from SQL: PRs past the review SLA with no first review, PRs merged in the last day
with open/ignored high-severity findings, new escapes, and a one-line scorecard per reviewer. A cron task (Spring
6-field format) sends it to the chosen notifiers; it can also be previewed or sent from the UI. Notifier plugins only
format and deliver (`Notification(subject, text, link)`): Slack mrkdwn, Teams markdown, or generic JSON.

### Replay evaluation

```mermaid
flowchart LR
    FL[fix_link<br/>bug fix → earlier PR + file] --> CASES[Eval cases<br/>PR + buggy files]
    CASES --> IN[source.replayInput<br/>title, description, diff]
    IN --> RR[ReplayableReviewer<br/>e.g. command-replay]
    RR --> SC[Score: caught if any finding<br/>on a buggy file]
    SC --> DB[(eval_run / eval_pr / eval_result)]
    FIND[(finding table)] --> REC[Recorded score<br/>what live bots said at the time]
```

- **Cases** come from escape detection's fix links, newest first, excluding a fix traced to itself.
- **Runs** execute on a single background thread, one PR at a time, so a slow local model can't overload the machine.
  Per-PR failures (timeout, bad output) are recorded and the run continues; runs interrupted by a restart are marked
  failed at start-up.
- **`command-replay`** starts the configured process, writes the PR as JSON to stdin from a separate thread (no
  pipe deadlock), reads stdout and stderr with caps, enforces the timeout, and parses findings leniently
  (`path`/`file`, `summary`/`message`, common severity words).
- **Metrics**: file recall, PR recall, findings per PR, and on-target share. The same metrics are computed for live
  reviewers from their stored findings, counted only on PRs they actually reviewed, so replayed and live reviewers
  are compared on the same bugs.

### Storage

Postgres 16, schema managed by Flyway (`app/src/main/resources/db/migration`).

| Table | Holds | Written by |
| --- | --- | --- |
| `repo` | one row per source + repo, with the sync cursor | sync |
| `pull_request` | PR facts: state, times, size, CI, head commit, first review | sync |
| `pr_reviewer` | human reviewers requested / responded | sync |
| `finding` | one row per AI finding, with severity, category, outcome | sync, escapes |
| `finding_event` | outcome history per finding | sync, escapes |
| `fix_pr`, `fix_link` | bug-fix PRs and the earlier PRs/files they trace to | escapes |
| `finding_escape` | which finding escaped into which fix | escapes |
| `gate_decision` | current decision per gate and PR, and whether it was published | gates |
| `eval_run`, `eval_pr`, `eval_result` | replay runs, per-PR status, per-file caught/missed | replay |

Data access is plain SQL through Spring's `JdbcClient` (no ORM), so every number on screen traces to a readable query.

### API and UI

- REST under `/api`: `queue`, `summary`, `prs/{id}`, `prs/{id}/gates`, `plugins`, `plugins/check`, `sync`,
  `sync/status`, `reviewers` (+ `compare`, `{id}/breakdown`, `{id}/findings`), `escapes` (+ `status`, `run`), `gates`,
  `digest/preview`, `digest/send`, `eval` (+ `cases`, `runs`, `runs/{id}`). OpenAPI docs at `/swagger-ui.html`.
- The React app is built by Vite into the Spring Boot JAR's static resources and served from the same port. A forward
  controller maps client-side routes (`/reviewers`, `/escapes`, `/replay`, ...) to `index.html`. Data refreshes every minute,
  the sync status every 10 s, and replay pages every 5 s while a run is in progress.

### Scheduling and threads

| Work | Trigger | Thread |
| --- | --- | --- |
| Sync | every `sync.interval` (default 60 s) and "Fetch latest PRs" | one worker per source |
| Escape detection | every `escapes.interval` (default 6 h) and "Look for new ones" | scheduler |
| Gate evaluation | after each repo sync | sync worker |
| Digest | `digest.cron` | scheduler |
| Replay runs | "Run replay" / API | single dedicated worker |

### Security

- Tokens come only from environment variables (`.env`, git-ignored) via `${...}` placeholders; they never appear in the
  config file, logs or API responses.
- The source token needs read access only. The gate token is separate and needs only commit-status write on opted-in
  repos.
- `command-replay` runs commands you configure, with the environment you give it; nothing from a PR is executed.
- There is no login on the UI/API yet: run it on a private network.

### Extending it

Implement one port, add a `PluginFactory`, list it in `META-INF/services/dev.reviewlens.core.port.PluginFactory`,
and run the contract tests. See "Writing a new plugin".

## How the queue is ranked

`priority = hours waiting × risk weight`, where the weight starts at 1 and adds
`weightCritical` per open critical finding, `weightHigh` per open high finding, `weightLargeDiff` for
diffs over `largeDiffLines`, and `weightCiFailing` when CI fails. Every factor is shown next to the PR.
Weights live under `ranking:` in the config.

## Known limits (MVP)

- Per PR, the GitHub plugin reads the first 50 review threads (20 comments each), 50 reviews and the annotations of
  the latest commit (5 check suites × 10 runs × 20 annotations).
- Polling only (default every 60 s). Webhooks are on the roadmap.
- Bots that post as normal users (not GitHub Apps) count as human reviewers unless listed under
  `botLogins:` on the source.
- No authentication on the UI/API yet: run it on a private network.

## Roadmap

Line-level replay scoring, review analytics trends, webhook mode,
GitLab/Bitbucket/Azure DevOps sources, and a check-run gate with per-finding annotations.

## License

Apache License 2.0, see [LICENSE](LICENSE).
