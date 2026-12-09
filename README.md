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

Open http://localhost:8080. The **Plugins** page (and the start-up log) shows a readiness report:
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

The first sync takes under a minute. Escape detection runs automatically shortly after start-up; you can also trigger it from the Escapes page. What to look for:

| Bot | Behaviour | What the dashboard should show |
| --- | --- | --- |
| `sharp-ai` | few comments, mostly acted on | high fix rate, low noise, trusted by the merge gate |
| `chatty-ai` | many comments, mostly nits | low fix rate, high noise, many findings per PR, never trusted by the gate |
| `trial-ai` | installed 30 days ago | little data, close to the trust threshold |

On the Replay page, run `heuristic-baseline`. The rule-based baseline lands near chance, `sharp-ai`'s recorded findings do much better, and `chatty-ai` looks good on recall only because it comments on everything (check its findings per PR and on-target share).

Links in demo PRs point to `example.invalid`; they go nowhere.

## Getting real numbers from your own repo

The scorecard only counts findings whose story has ended: the PR merged or closed, or someone fixed, dismissed or resolved the comment. Until then every rate shows "–". To read more history:

1. In `config/reviewlens.yaml`, set `sync.backfillDays` (for example 180) and, under `escapes:`, `lookbackDays: 180` and `maxFixPrs: 100`.
2. Clear the sync cursor so older PRs are fetched (raising `backfillDays` alone does nothing once a repo has synced):
   ```bash
   docker compose -f infra/docker-compose.yml exec postgres psql -U reviews -d reviews -c "update repo set sync_cursor = null;"
   ```
3. Restart, click **Sync now** (a large repo can take a while), then **Run detection now** on the Escapes page.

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
suggests were right. The Escapes page lists each one with the original PR and the fix PR.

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

Preview it, or send it now, from the **Plugins** page (`GET /api/digest/preview`, `POST /api/digest/send`). Set `digest.enabled: true` to schedule it.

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

Runs execute one at a time in the background; start them from the **Replay** page or with `POST /api/eval/runs?reviewer=<id>&maxPrs=25`.

**Read the numbers with care:**

- Matching is by file, because blame maps a fix to files. A reviewer can flag the right file for the wrong reason, and the fix may touch lines that weren't the bug. Treat recall as an estimate for comparing reviewers on the *same* cases, and look at the per-case details.
- Models trained on public code may already have seen the later fix, which flatters them on open-source repos.
- Case PRs need their diff from the code host: replay makes REST calls per PR, so start small.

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

## Project layout

| Module | What it is |
| --- | --- |
| `core` | Normalised model, ports, `PluginConfig`, contract test kit (`testFixtures`) |
| `plugins/source-github` | Any GitHub. Two-phase sync: a cheap list query finds changed PRs, then details are fetched only for those |
| `plugins/reviewer-comment-pattern` | Any AI bot that posts review comments |
| `plugins/reviewer-check-annotations` | Any tool that reports through check-run annotations |
| `plugins/notifier-log` | Logs notifications; template for Slack/Teams/email |
| `app` | Spring Boot: config loader, plugin registry, readiness report, sync engine, Postgres store, REST API |
| `frontend` | React + Vite UI: review queue, PR detail, plugins page |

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
