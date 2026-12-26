#!/bin/bash
# Puts this run's log and screenshots back on the branch, so they can be read without downloading an
# artifact. The log goes to e2e/last-run.md and the pictures to e2e/shots/, neither of which is
# ignored, and the transcript of this script is appended to the log so a failure explains itself.
set -u
cd "$(dirname "$0")/.."
br="${GITHUB_REF_NAME:-main}"

mkdir -p e2e/shots
{ cat e2e/result/result.txt 2>/dev/null || echo "no result.txt was written"; } > e2e/last-run.md
i=0
for f in e2e/*.jpg e2e/result/*.jpg; do
  [ -e "$f" ] || continue
  i=$((i + 1))
  cp "$f" "e2e/shots/$(basename "$f")"
done

git config user.name "upgrade test"
git config user.email "upgrade-test@users.noreply.github.com"

attempt() {
  git add -A e2e/last-run.md e2e/shots
  git commit -qm "Upgrade test: the log of this run" || return 0
  git fetch -q origin "$br" && git rebase -q "origin/$br" >/dev/null 2>&1
  git push -q origin "HEAD:$br"
}

attempt > /tmp/keep.txt 2>&1
rc=$?
{
  echo
  echo "---"
  echo "keep.sh: $i screenshots, push exit $rc"
  tail -20 /tmp/keep.txt 2>/dev/null
} >> e2e/last-run.md
if [ $rc -ne 0 ]; then
  attempt >> /tmp/keep.txt 2>&1
  echo "keep.sh done, second push exit $?"
else
  echo "keep.sh done"
fi
