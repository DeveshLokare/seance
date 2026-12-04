#!/bin/sh
# Smoke test of a running Séance instance. Uses only curl and POSIX shell tools.
# Usage: scripts/smoke-test.sh <base-url>     e.g. scripts/smoke-test.sh https://seance.example.com
set -u

if [ $# -ne 1 ]; then
  echo "usage: smoke-test.sh <base-url>" >&2
  exit 2
fi
BASE=${1%/}

fail() {
  echo "FAILED: $1" >&2
  exit 1
}

# request <name> <method> <path> [body]: sets BODY and STATUS, prints the elapsed time.
request() {
  name=$1; method=$2; path=$3
  if [ $# -ge 4 ]; then
    out=$(printf '%s' "$4" | curl -sS -X "$method" -H 'Content-Type: application/json' --data-binary @- \
      --max-time 120 -w '\n%{http_code} %{time_total}' "$BASE$path") || fail "$name (curl error)"
  else
    out=$(curl -sS -X "$method" --max-time 60 -w '\n%{http_code} %{time_total}' "$BASE$path") \
      || fail "$name (curl error)"
  fi
  meta=$(printf '%s\n' "$out" | tail -n 1)
  BODY=$(printf '%s\n' "$out" | sed '$d')
  STATUS=${meta%% *}
  echo "$name: HTTP $STATUS in ${meta#* } s"
}

request health GET /api/health
[ "$STATUS" = 200 ] || fail "health (HTTP $STATUS)"
printf '%s' "$BODY" | grep -q '"status":"UP"' || fail "health (status is not UP)"
printf '%s' "$BODY" | grep -q '"cobcAvailable":true' || fail "health (cobcAvailable is not true)"

request samples GET /api/samples
[ "$STATUS" = 200 ] || fail "samples (HTTP $STATUS)"
ID=$(printf '%s' "$BODY" | sed -n 's/^\[{"id":"\([a-z0-9-]*\)".*/\1/p')
[ -n "$ID" ] || fail "samples (no sample listed)"

request "sample $ID" GET "/api/samples/$ID"
[ "$STATUS" = 200 ] || fail "sample source (HTTP $STATUS)"
# The body is {"id":"...","source":"..."} on one line; keep the JSON string of the source and the closing }.
SOURCE_REST=$(printf '%s' "$BODY" | sed 's/^{"id":"[a-z0-9-]*","source"://')
[ "$SOURCE_REST" != "$BODY" ] || fail "sample source (unexpected response shape)"

request translate POST /api/translate "{\"source\":$SOURCE_REST"
[ "$STATUS" = 200 ] || fail "translate (HTTP $STATUS)"
printf '%s' "$BODY" | grep -q '"java":"[^"]' || fail "translate (empty java)"

request "verify (50 runs)" POST /api/verify "{\"runs\":50,\"source\":$SOURCE_REST"
[ "$STATUS" = 200 ] || fail "verify (HTTP $STATUS)"
printf '%s' "$BODY" | grep -q '"verdict":"PASSED"' || fail "verify (verdict is not PASSED)"

request explain POST /api/explain "{\"source\":$SOURCE_REST"
[ "$STATUS" = 200 ] || fail "explain (HTTP $STATUS)"
printf '%s' "$BODY" | grep -q '"status":"OK"' || fail "explain (status is not OK)"

# The runtime jar for downloaded Java: HTTP 200, a jar attachment, and a non-empty body.
HEADERS=$(curl -sS --max-time 60 -o /dev/null -D - -w 'downloaded=%{size_download} time=%{time_total}\n' \
  "$BASE/download/seance-runtime.jar") || fail "runtime jar (curl error)"
echo "runtime jar: $(printf '%s\n' "$HEADERS" | head -n 1 | tr -d '\r'), $(printf '%s\n' "$HEADERS" | tail -n 1)"
printf '%s\n' "$HEADERS" | head -n 1 | grep -q ' 200' || fail "runtime jar (not HTTP 200)"
printf '%s\n' "$HEADERS" | grep -qi '^content-type: application/java-archive' || fail "runtime jar (content type)"
printf '%s\n' "$HEADERS" | grep -qi '^content-disposition: attachment; filename="seance-runtime.jar"' \
  || fail "runtime jar (not an attachment)"
printf '%s\n' "$HEADERS" | grep -q '^downloaded=0 ' && fail "runtime jar (empty body)"
echo "All smoke checks passed for $BASE"
