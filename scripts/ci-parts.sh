#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Prints what the workflow "CI" has to do, as lines for $GITHUB_OUTPUT.
#
#   ci-parts.sh EVENT DRAFT [OFTEN [TESTS [TIMES]]]      (in a checkout of the merge commit of a pull request with its first parent)
#
# Only a pull request leaves something out, and only for paths that are known to be harmless: everything else, also a
# file nobody has thought of, runs all.
#
# The rest comes from a run by hand. OFTEN (true or false): every emulator test several times, as at night. TESTS (names,
# with spaces or commas): only these, TIMES times each (3 to 5, default 3); the others run once.
set -euo pipefail
event=$1 draft=${2:-false} often=${3:-false} tests=${4:-} named=${5:-3}
app=true e2e=true apis='[30, 36]'

if [ "$event" = pull_request ]; then
  # From the base to the merge commit. No line at all would mean that something is wrong here, so it runs all.
  changed=$(git diff --name-only --no-renames HEAD^1 HEAD)
  if [ -n "$changed" ]; then
    rest=$(grep -vE '^(docs/|branding/|web/|LICENSE$|[^/]*\.md$|(android|shared|scripts)/([^/]+/)*[^/]*\.md$)' <<< "$changed" || true)
    if [ -z "$rest" ]; then e2e=false; fi
    if [ -z "$rest" ] && ! grep -q '^web/' <<< "$changed"; then app=false; fi
  fi
  if [ "$draft" = true ]; then apis='[36]'; fi
fi

# How often each emulator test runs, and how often at night.
declare -A night=([emulator]=5 [apps]=5 [finding]=3 [teacher]=3 [blocks]=3 [pupil]=3) times=()
for name in "${!night[@]}"; do
  times[$name]=1
  if [ "$event" = schedule ] || [ "$often" = true ]; then times[$name]=${night[$name]}; fi
done
[[ "$named" =~ ^[3-5]$ ]] || { echo "3 to 5 times, not \"$named\"" >&2; exit 1; }
for name in ${tests//,/ }; do
  # A wrong name must not look like several good runs.
  if [ -z "${night[$name]:-}" ]; then echo "no test \"$name\"; there are: $(printf '%s\n' "${!night[@]}" | sort | xargs)" >&2; exit 1; fi
  if [ "$named" -gt "${times[$name]}" ]; then times[$name]=$named; fi
done
count() { seq -s, "$1" | sed 's/.*/[&]/'; }
# The job "pupil" has two tests: it counts as far as the one that runs more often, and leaves out the rest of the other.
most=$((times[blocks] > times[pupil] ? times[blocks] : times[pupil]))
leave_out=
for name in blocks pupil; do
  for ((try = times[$name] + 1; try <= most; try++)); do leave_out+="${leave_out:+,}{\"test\":\"$name\",\"try\":$try}"; done
done

echo "app=$app"
echo "e2e=$e2e"
echo "apis=$apis"
for name in emulator apps finding teacher; do echo "try_$name=$(count "${times[$name]}")"; done
echo "try_pupil=$(count "$most")"
echo "pupil_leaves_out=[$leave_out]"
