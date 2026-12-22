#!/usr/bin/env bash
# Runs ./gradlew with the given arguments, and runs it again when it failed because a dependency
# or plugin couldn't be downloaded. A repository that is briefly unreachable for a runner used to
# fail the whole release. Any other failure, a failing test above all, is final the first time.
set -uo pipefail

ATTEMPTS=${GRADLE_ATTEMPTS:-3}
WAIT=${GRADLE_RETRY_WAIT:-30}
LOG=$(mktemp)
trap 'rm -f "$LOG"' EXIT

# Once a build has got as far as running tests or compiling, its failure is about the code.
CODE_FAILURE='There were failing tests|Compilation error|> Task .*(compile|test|verifyPaparazzi)[A-Za-z]* FAILED'
DOWNLOAD_FAILURE='was not found in any of the following sources|Could not (resolve|GET|HEAD|download|find) |Read timed out|Connection reset|(connect|connection) timed out'

extra=()
for ((n = 1; ; n++)); do
  ./gradlew "$@" ${extra[@]+"${extra[@]}"} 2>&1 | tee "$LOG"
  status=${PIPESTATUS[0]}
  [ "$status" -eq 0 ] && exit 0
  if grep -qE "$CODE_FAILURE" "$LOG" || ! grep -qE "$DOWNLOAD_FAILURE" "$LOG"; then
    exit "$status"
  fi
  if [ "$n" -ge "$ATTEMPTS" ]; then
    echo "::error::A dependency still couldn't be downloaded after $n attempts."
    exit "$status"
  fi
  echo "::warning::A dependency couldn't be downloaded (attempt $n of $ATTEMPTS). Trying again in $((WAIT * n)) seconds."
  sleep $((WAIT * n))
  # Gradle remembers that a module was missing; make it ask the repositories again.
  extra=(--refresh-dependencies)
done
