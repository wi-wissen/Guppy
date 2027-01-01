#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Prints what the workflow "CI" has to do, as lines for $GITHUB_OUTPUT, and says in one line of the run's summary
# ($GITHUB_STEP_SUMMARY) how much that is: nobody should take the run of a draft for a full one.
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
[ "$event" = pull_request ] || draft=false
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

# How often each emulator test runs, and how often at night. A new one needs its name here, a line "try_..." in the job
# "parts" of ci.yml and that in its matrix. "emulator" names the three parts of that job together.
declare -A night=([rules]=5 [lessons]=5 [setups]=5 [finding]=3 [teacher]=3 [blocks]=3 [pupil]=3 [exam]=3 [school_apps]=5 [notices]=3 [tap]=3 [arrange]=3 [bar]=3 [localsend]=3 [updates]=3 [websites]=3 [web_kiosk]=3 [archives]=3 [accounts]=3) times=()
for name in "${!night[@]}"; do
  times[$name]=1
  if [ "$event" = schedule ] || [ "$often" = true ]; then times[$name]=${night[$name]}; fi
done
[[ "$named" =~ ^[3-5]$ ]] || { echo "3 to 5 times, not \"$named\"" >&2; exit 1; }
tests=" ${tests//,/ } "
for name in ${tests// emulator / rules lessons setups }; do
  # A wrong name must not look like several good runs.
  if [ -z "${night[$name]:-}" ]; then echo "no test \"$name\"; there are: $(printf '%s\n' "${!night[@]}" | sort | xargs)" >&2; exit 1; fi
  if [ "$named" -gt "${times[$name]}" ]; then times[$name]=$named; fi
done
count() { seq -s, "$1" | sed 's/.*/[&]/'; }
# several JOB TEST...: a job with several tests in its matrix counts as far as the one that runs most often, and leaves out
# the rest of the others.
several() {
  local job=$1 name try most=1 out=; shift
  for name in "$@"; do if [ "${times[$name]}" -gt "$most" ]; then most=${times[$name]}; fi; done
  for name in "$@"; do
    for ((try = times[$name] + 1; try <= most; try++)); do out+="${out:+,}{\"test\":\"$name\",\"try\":$try}"; done
  done
  echo "try_$job=$(count "$most")"
  echo "${job}_leaves_out=[$out]"
}

on="both versions, Android 11 and 16"
if [ "$draft" = true ]; then on="Android 16 only"; fi
if [ "$draft" = true ]; then said="Draft: $on"; else said="Full: $on"; fi
if [ "$e2e" = false ]; then said="Website only, without the tests of the app; the installer on $on"; fi
if [ "$app" = false ]; then said="Documentation only: no app, no emulator"; fi
echo "**$said**" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

echo "draft=$draft"
echo "app=$app"
echo "e2e=$e2e"
echo "apis=$apis"
for name in finding school_apps teacher websites; do echo "try_$name=$(count "${times[$name]}")"; done
several emulator rules lessons setups
several pupil blocks pupil exam notices tap arrange bar localsend updates web_kiosk archives accounts
