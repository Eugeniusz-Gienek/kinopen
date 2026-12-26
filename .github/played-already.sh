#!/usr/bin/env bash
# played-already.sh <commit>: whether "Playing on a phone" went well for exactly this commit on main. It says so to the
# workflow (already=yes). Whatever goes wrong here only means that the videos are played once more.
commit=$1
runs=$(gh api "repos/$GITHUB_REPOSITORY/actions/workflows/build.yml/runs?branch=main&event=push&status=success&head_sha=$commit" \
          --jq '.workflow_runs[].id') || runs=
for run in $runs; do
    played=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$run/jobs?per_page=100" \
                --jq '.jobs[] | select(.name == "Playing on a phone") | .conclusion') || continue
    if [ "$played" = success ]; then
        echo "This commit has played on main: https://github.com/$GITHUB_REPOSITORY/actions/runs/$run"
        echo "already=yes" >> "${GITHUB_OUTPUT:-/dev/stdout}"
        exit 0
    fi
done
echo "Not yet, so it plays now"
