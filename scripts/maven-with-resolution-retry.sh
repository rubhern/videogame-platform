#!/usr/bin/env bash
set -euo pipefail

# Retry transient Maven Central resolution failures within the CI job budget.
log="$(mktemp)"
trap 'rm -f -- "$log"' EXIT

transient_status='(429|502|503|504)'
central_url='\(https://repo\.maven\.apache\.org/maven2\)'
central_missing="Could not find artifact .* in central $central_url"
central_throttled="Could not transfer artifact .* from/to central $central_url: (HTTP Status|status code): $transient_status([^0-9]|$)"
central_resolution_error="($central_missing|$central_throttled)"

maven_distribution='https://repo\.maven\.apache\.org/maven2/org/apache/maven/apache-maven/[^/[:space:]]+/apache-maven-[^/[:space:]]+-bin\.(tar\.gz|zip)$'

# Some plugins (including Spotless) omit the HTTP status from the final error.
# Match the descriptor coordinates to the failed download, ignoring unrelated warnings.
descriptor_download_failed() {
  awk -v status="$transient_status" '
    /\[WARNING\] GET request to https:\/\/repo\.maven\.apache\.org\/maven2\// &&
      $0 ~ ("due to status " status "([^0-9]|$)") {
        url = $0
        sub(/^.*GET request to /, "", url)
        sub(/ .*/, "", url)
        failed[url] = 1
      }
    /\[ERROR\].*Failed to read artifact descriptor for / {
      sub(/^.*Failed to read artifact descriptor for /, "")
      split($1, parts, ":")
      group = parts[1]
      gsub(/\./, "/", group)
      version = parts[4]
      url = "https://repo.maven.apache.org/maven2/" group "/" parts[2] "/" version "/" parts[2] "-" version ".pom"
      if (url in failed) matched = 1
    }
    END { exit !matched }
  ' "$log"
}

is_resolution_failure() {
  grep -Eq "java\.io\.IOException: Server returned HTTP response code: $transient_status for URL: $maven_distribution" "$log" ||
    { grep -Eq "(wget|curl): Failed to fetch $maven_distribution" "$log" &&
      grep -Eq "(ERROR |returned error: |response\.\.\. )$transient_status([^0-9]|$)" "$log"; } ||
    grep -Eq "Non-resolvable parent POM.*$central_resolution_error" "$log" ||
    { grep -Eq 'Plugin .* or one of its dependencies could not be resolved:' "$log" &&
      grep -Eq "$central_resolution_error" "$log"; } ||
    { grep -Eq 'Could not resolve dependencies for project |Failed to collect dependencies at |Plugin .* or one of its dependencies could not be resolved:' "$log" &&
      { grep -Eq "$central_throttled" "$log" || descriptor_download_failed; }; }
}

# Limit transport retries on every invocation so the first attempt leaves time to retry.
transport_retry=-Daether.transport.http.retryHandler.count=1
retry_options=("$transport_retry")
for delay in 5 15 30 0; do
  # The wrapper suppresses wget/curl HTTP status codes in quiet mode.
  if MVNW_VERBOSE=true ./mvnw "${retry_options[@]}" "$@" 2>&1 | tee "$log"; then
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
