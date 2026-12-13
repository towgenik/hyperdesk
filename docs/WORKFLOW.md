# Branch and PR workflow

Long-lived work happens on `experimental`; `main` only ever mirrors `origin/main`. Changes reach `main` as small
pull requests sliced out of `experimental`, so a maintainer can review them one at a time instead of one giant diff.

```
origin/main ──●──●───────────────●────────●── main (mirror only)
                \               /        /
   experimental  ●──●──●──●──●──●        /     long-lived work branch
                         \              /
   PR branches            ●───●────────●       pr/<topic>, merged one by one
```

## Branches

| Branch | Purpose | Rules |
| --- | --- | --- |
| `main` | Mirror of `origin/main` | Never commit here. Fast-forward only. |
| `experimental` | All day-to-day work | Commit in small, self-contained steps (see below). |
| `pr/<topic>` | One reviewable slice | Created from `origin/main` (or from another PR branch when stacked). |

`scripts/sync-main.sh` keeps `main` exactly on `origin/main` without switching branches, and
`scripts/sync-main.sh --rebase-experimental` then rebases `experimental` onto it (already-merged slices drop out).

## Committing on experimental

A slice can only be as clean as the commits it is made of. While working on `experimental`:

- **One change per commit.** A bug fix with its test, a feature with its docs, a build tweak on its own. If a commit
  needs "and also" in its message, it is probably two commits.
- **Prefix the subject** with the kind of change: `fix:`, `feat:`, `build:`, `docs:`, `refactor:`, `perf:`, `test:`,
  `chore:`. The prefix survives into the PR title and changelog.
- **Leave the tree buildable.** Run `./gradlew :app:assembleDebug` before committing if the change touches code.
- **Keep unrelated churn out.** Reformatting or renaming mixed into a fix makes the slice unreviewable.

Nothing is committed directly on `main`.

### Experimental-only files

Some things belong to the working branch and never to a PR: `AGENTS.md` (instructions for coding agents) is
the first. `scripts/pr-slice.sh` refuses a slice that touches it, so keep such commits separate from the code
they come with. The workflow scripts and this document are normal candidates for a tooling PR if the
maintainer wants them; `AGENTS.md` is not.

## Sending a slice as a PR

```sh
# 1. main is up to date
scripts/sync-main.sh

# 2. see what is waiting on experimental (oldest first)
scripts/pr-slice.sh --list

# 3. slice commits into a PR branch (created in a sibling worktree, so experimental stays checked out)
scripts/pr-slice.sh pr/taskbar-snap 3f2a1c 8b9d2e
scripts/pr-slice.sh pr/taskbar-snap 3f2a1c^..8b9d2e

# 4. same, but also push and open a draft PR with gh
scripts/pr-slice.sh pr/taskbar-snap 3f2a1c^..8b9d2e --pr
```

The script:

1. creates `pr/<topic>` from `origin/main` in `<repo>-pr/<topic>/` (a git worktree),
2. cherry-picks the commits with `-x` (the PR keeps a link to the original commit),
3. checks every commit's patch against `experimental` (same patch-id; the only message change is the
   `-x` cherry-pick trailer) and shows a `git range-diff` when something differs,
4. with `--pr`: pushes the branch and opens a **draft** PR titled after the first commit, with the commit list as
   the body.

Review and polish the PR in its worktree (`cd ../hyperdesk-pr/<topic>`), mark it ready, and merge it when the
maintainer is happy. Keep PRs small: one topic, one question for the reviewer.

### Stacked PRs

When slice B needs slice A, base B on A's branch instead of `main`:

```sh
scripts/pr-slice.sh pr/taskbar-snap --base pr/taskbar-snap-base b10b00
```

Review B while A is still open; once A merges, retarget B:

```sh
gh pr edit <number> --base main
```

## After a PR merges

```sh
scripts/sync-main.sh --rebase-experimental
```

`main` moves to the merged `origin/main`, and `experimental` is rebased on top; the merged commits disappear from
`experimental` because their patches are already upstream. Resolve conflicts once, here, and keep working.

## Cleaning up a slice

```sh
git worktree remove ../hyperdesk-pr/<topic>    # after the PR is merged or closed
git branch -d pr/<topic>
```

## Why this helps the maintainer

- Each PR is a single topic with its own tests, so it can be reviewed and reverted on its own.
- `git range-diff` proves the PR is the same code that ran on `experimental`.
- `experimental` can keep moving forward; already-merged slices drop out on rebase, and only unmerged ones remain.
