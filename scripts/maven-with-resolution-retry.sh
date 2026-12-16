#!/usr/bin/env bash
set -euo pipefail

# Retry transient Maven Central resolution failures within the CI job budget.
log="$(mktemp)"
trap 'rm -f -- "$log"' EXIT

central_url='\(https://repo\.maven\.apache\.org/maven2\)'
central_missing="Could not find artifact .* in central $central_url"
central_throttled="Could not transfer artifact .* from/to central $central_url: (HTTP Status|status code): 429([^0-9]|$)"
central_resolution_error="($central_missing|$central_throttled)"

surefire_test_goal='Failed to execute goal .*maven-surefire-plugin:[^[:space:]]+:test '
surefire_provider='Failed to collect dependencies at org\.apache\.maven\.surefire:surefire-junit-platform:'
maven_distribution='https://repo\.maven\.apache\.org/maven2/org/apache/maven/apache-maven/[^/[:space:]]+/apache-maven-[^/[:space:]]+-bin\.(tar\.gz|zip)$'

is_resolution_failure() {
  grep -Eq "java\.io\.IOException: Server returned HTTP response code: 429 for URL: $maven_distribution" "$log" ||
    grep -Eq "Non-resolvable parent POM.*$central_resolution_error" "$log" ||
    { grep -Eq 'Plugin .* or one of its dependencies could not be resolved:' "$log" &&
      grep -Eq "$central_resolution_error" "$log"; } ||
    grep -Eq "$surefire_test_goal.*$surefire_provider.*$central_throttled" "$log"
}

# Limit transport retries on every invocation so the first attempt leaves time to retry.
transport_retry=-Daether.transport.http.retryHandler.count=1
retry_options=("$transport_retry")
for delay in 5 15 30 0; do
  if ./mvnw "${retry_options[@]}" "$@" 2>&1 | tee "$log"; then
    exit 0
  else
    result=("${PIPESTATUS[@]}")
  fi

  if (( result[1] != 0 )); then
    exit "${result[1]}"
  fi
  if (( delay == 0 )) || ! is_resolution_failure; then
    exit "${result[0]}"
  fi

  printf 'Maven Central could not resolve a build artifact. Retrying in %s seconds.\n' "$delay" >&2
  sleep "$delay"
  retry_options=(--update-snapshots "$transport_retry")
done
