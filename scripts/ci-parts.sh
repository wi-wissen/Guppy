#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Prints what the workflow "CI" has to do, as lines for $GITHUB_OUTPUT.
#
#   ci-parts.sh EVENT DRAFT      (in a checkout of the merge commit of a pull request with its first parent)
#
# Only a pull request leaves something out, and only for paths that are known to be harmless: everything else, also a
# file nobody has thought of, runs all.
set -euo pipefail
event=$1 draft=${2:-false}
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

echo "app=$app"
echo "e2e=$e2e"
echo "apis=$apis"
