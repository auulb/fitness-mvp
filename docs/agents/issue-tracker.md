# Issue tracker: GitHub

Repo: `auulb/fitness-mvp`（私有仓库）。

Issues and specs for this repo live as GitHub issues. Use the `gh` CLI for all operations.

## Conventions

- **Create an issue**: `gh issue create --title "..." --body "..."`. Use a heredoc for multi-line bodies.
- **Read an issue**: `gh issue view <number> --json number,title,body,labels,comments`.
- **List issues**: `gh issue list --state open --json number,title,body,labels,comments --jq '[.[] | {number, title, body, labels: [.labels[].name], comments: [.comments[].body]}]'` with appropriate `--label` and `--state` filters.
- **Make an issue a sub-issue of a parent**: `gh issue create --parent <parent> ...`, or `gh issue edit <parent> --add-sub-issue <child>` afterwards. Older `gh`: `gh api --method POST repos/<owner>/<repo>/issues/<parent>/sub_issues -F sub_issue_id=<child-db-id>` (database id). Without sub-issues, put `Part of #<parent>` at the top of the child body.
- **Blocking**: GitHub's **native issue dependencies** are the canonical, UI-visible representation. Add an edge with `gh issue create --blocked-by <n>,<n> ...` or `gh issue edit <child> --add-blocked-by <blocker>`. Fallback API: `gh api --method POST repos/<owner>/<repo>/issues/<child>/dependencies/blocked_by -F issue_id=<blocker-db-id>` where `<blocker-db-id>` is numeric database id. Where unavailable, use `Blocked by: #<n>, #<n>` line at top of child body. A ticket is unblocked when every blocker is closed.
- **Count open blockers**: `gh api repos/<owner>/<repo>/issues/<n> --jq .issue_dependencies_summary.blocked_by` (0 means startable).
- **Comment on an issue**: `gh issue comment <number> --body "..."`
- **Apply / remove labels**: `gh issue edit <number> --add-label "..."` / `--remove-label "..."`
- **Close**: post the explanation with `gh issue comment <number> --body "..."`, then `gh issue close <number>`.

Infer the repo from `git remote -v`. File issues only into `auulb/fitness-mvp` (the user's own repo).

## Pull requests as a triage surface

**PRs as a request surface: no.**

GitHub shares one number space across issues and PRs, so a bare `#42` may be either: resolve with `gh pr view 42` and fall back to `gh issue view 42`.

## Wayfinding operations

Used by `/wayfinder`. The **map** is a single issue with **child** issues as tickets.

- **Map**: a single issue labelled `wayfinder:map`, holding Destination / Notes / Decisions-so-far / Not yet specified / Out of scope. Refer to the map and tickets by their **title** (wrap the issue link inside the name), never by bare `#number`.
- **Child ticket**: an issue linked to the map as a GitHub sub-issue. Labels: ONLY `wayfinder:<type>` (`research`/`prototype`/`grilling`/`task`) — never attach triage labels to wayfinder issues. Once claimed, the ticket is assigned to the driving dev (`@me`).
- **Blocking**: native issue dependencies (`--blocked-by` / `--add-blocked-by`).
- **Frontier query**: list the map's open sub-issues with no assignee and no open blocker, in map order; the first wins:
  `gh api --paginate repos/auulb/fitness-mvp/issues/<map>/sub_issues --jq '.[] | select(.state == "open" and (.assignees | length) == 0 and .issue_dependencies_summary.blocked_by == 0) | "#\(.number) \(.title)"'`
- **Claim**: `gh issue edit <n> --add-assignee @me`, the session's first write on that ticket.
- **Resolve**: `gh issue comment <n> --body "<answer>"`, then `gh issue close <n>`, then add a context pointer (one-line gist + linked ticket name) under the map's `## Decisions so far` heading.
- **Labels**: only `wayfinder:map`, `wayfinder:research`, `wayfinder:prototype`, `wayfinder:grilling`, `wayfinder:task` go on map/tickets. Research prototypes and research findings live on throwaway `research/<name>` / `prototype/<name>` branches (pushed, no PR, never merged into `main`); production implementation happens after wayfinding hands off.
