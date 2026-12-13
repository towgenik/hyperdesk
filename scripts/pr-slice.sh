#!/bin/sh
# Slice commits out of experimental into a small PR branch based on main (see docs/WORKFLOW.md).
set -eu
cd "$(dirname "$0")/.."

die() { echo "pr-slice: $*" >&2; exit 1; }

usage() {
    cat <<'EOF'
usage: scripts/pr-slice.sh [options] <branch> <commit>...
       scripts/pr-slice.sh --list

Turn a slice of the experimental branch into a small PR branch based on main.
The branch is checked out in a sibling worktree, so experimental stays where it is.

  --list          list commits on experimental that are not in main yet
  --base <rev>    base the slice on this revision instead of origin/main (for stacked PRs)
  --pr            push the branch and open a draft pull request with gh
  --title <text>  PR title (default: the first commit's subject)

examples:
  scripts/pr-slice.sh pr/taskbar-snap 3f2a1c 8b9d2e
  scripts/pr-slice.sh pr/taskbar-snap 3f2a1c^..8b9d2e --pr
EOF
}

branch="" base="origin/main" open_pr=0 title="" list=0
commits=""
while [ $# -gt 0 ]; do
    case "$1" in
        --list) list=1; shift ;;
        --base) [ $# -ge 2 ] || die "--base needs a revision"; base=$2; shift 2 ;;
        --pr) open_pr=1; shift ;;
        --title) [ $# -ge 2 ] || die "--title needs a value"; title=$2; shift 2 ;;
        -h|--help) usage; exit 0 ;;
        -*) die "unknown option: $1 (try --help)" ;;
        *)
            if [ -z "$branch" ]; then branch=$1; else commits="$commits $1"; fi
            shift ;;
    esac
done

git fetch origin --prune

if [ "$list" = 1 ]; then
    git rev-parse --verify --quiet experimental >/dev/null || die "there is no experimental branch"
    git log --reverse --format='%h %s' origin/main..experimental
    exit 0
fi

[ -n "$branch" ] && [ -n "$commits" ] || { usage >&2; exit 2; }
case "$branch" in main|experimental) die "refusing to slice into $branch";; esac
git show-ref --verify --quiet "refs/heads/$branch" && die "branch $branch already exists"
git rev-parse --verify --quiet "$base" >/dev/null || die "unknown base revision: $base"

# The commits the slice applies, oldest first, exactly as cherry-pick will apply them.
slice_commits() {
    for rev in $commits; do
        case "$rev" in
            *..*) git rev-list --reverse "$rev" ;;
            *) git rev-parse --verify "$rev^{commit}" ;;
        esac
    done
}

revs=$(slice_commits)
[ -n "$revs" ] || die "no commits match: $commits"
first=$(printf '%s\n' "$revs" | head -n 1)
last=$(printf '%s\n' "$revs" | tail -n 1)

# AGENTS.md is agent tooling for the experimental branch; PRs carry only real changes.
agents_md=""
for c in $revs; do
    if git diff-tree --no-commit-id --name-only -r "$c" | grep -qx 'AGENTS.md'; then
        agents_md="$agents_md $c"
    fi
done
[ -z "$agents_md" ] || die "the slice includes AGENTS.md (commits:$agents_md); it stays on experimental only. Slice a range without it."

root=$(git rev-parse --show-toplevel)
slug=$(printf '%s' "$branch" | sed 's|^pr/||; s|/|-|g')
wt=$(dirname "$root")/$(basename "$root")-pr/$slug
[ -e "$wt" ] && die "$wt already exists"
mkdir -p "$(dirname "$wt")"

git worktree add -q -b "$branch" "$wt" "$base"
if ! git -C "$wt" cherry-pick -x $revs; then
    echo "pr-slice: cherry-pick stopped; resolve it in $wt, then: git -C $wt cherry-pick --continue" >&2
    exit 1
fi

echo
echo "Slice $branch is in $wt (based on $base)."
# Same patches as experimental? The -x trailer changes the message, so compare the diffs themselves.
pr_ids=$(for c in $(git -C "$wt" rev-list --reverse "$base..$branch"); do git -C "$wt" show "$c" | git patch-id --stable | awk '{print $1}'; done)
exp_ids=$(for c in $revs; do git show "$c" | git patch-id --stable | awk '{print $1}'; done)
if [ "$pr_ids" = "$exp_ids" ]; then
    echo "The PR commits match experimental (same patches; the cherry-pick trailer is the only message change)."
else
    echo "warning: the PR commits differ from experimental:" >&2
    git -C "$wt" range-diff --no-color "$base..$branch" "$first^..$last" >&2 || true
fi

[ "$open_pr" = 1 ] || exit 0
git -C "$wt" push -u origin "$branch"
[ -n "$title" ] || title=$(git log -1 --format=%s "$first")
body=$(git -C "$wt" log --reverse --format='- %s (`%h`)' "$base..$branch")
body="$body

Sliced from the \`experimental\` branch ($(git rev-parse --short "$first")..$(git rev-parse --short "$last"))."
(cd "$wt" && gh pr create --draft --base "${base#origin/}" --head "$branch" --title "$title" --body "$body")
