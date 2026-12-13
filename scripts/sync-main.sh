#!/bin/sh
# Keep the local main branch exactly on origin/main, without leaving the branch you are working on.
#   scripts/sync-main.sh                       update main
#   scripts/sync-main.sh --rebase-experimental update main, then rebase experimental onto it
set -e
cd "$(dirname "$0")/.."
git fetch origin --prune

# Update main wherever it is checked out (current branch, another worktree, or not checked out at all).
if [ "$(git symbolic-ref --quiet --short HEAD 2>/dev/null || true)" = main ]; then
    git merge --ff-only origin/main
else
    main_wt=$(git worktree list --porcelain | awk '/^worktree /{w=$2} /^branch refs\/heads\/main$/{print w; exit}')
    if [ -n "$main_wt" ]; then
        git -C "$main_wt" merge --ff-only origin/main
    elif git show-ref --verify --quiet refs/heads/main; then
        git fetch origin main:main
    else
        git branch main origin/main
    fi
fi
echo "main is at $(git rev-parse --short main) ($(git log -1 --format=%s main))"

if [ "${1:-}" = "--rebase-experimental" ]; then
    if [ "$(git symbolic-ref --quiet --short HEAD 2>/dev/null || true)" != experimental ]; then
        git switch experimental
    fi
    git rebase main
fi
