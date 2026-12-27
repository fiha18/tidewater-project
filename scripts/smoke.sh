#!/usr/bin/env sh
set -eu

BASE_URL="${BASE_URL:-http://localhost:8080}"

status="$(curl --fail --silent --show-error "$BASE_URL/")"
printf '%s' "$status" | grep -F 'Infrastructure and deployment path verified' >/dev/null

readiness="$(curl --fail --silent --show-error "$BASE_URL/actuator/health/readiness")"
printf '%s' "$readiness" | grep -F '"status":"UP"' >/dev/null

code="$(curl --silent --output /dev/null --write-out '%{http_code}' "$BASE_URL/api/v1/members/search")"
test "$code" = 401 || test "$code" = 403

printf '%s\n' 'smoke checks passed: root, readiness, anonymous unfinished-endpoint denial'
