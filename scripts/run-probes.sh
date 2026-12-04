#!/bin/sh
# Run every verification/*.cbl through cobc-run.sh and compare with <probe>.expected.
# Usage: scripts/run-probes.sh [--record]
set -u
root=$(cd "$(dirname "$0")/.." && pwd)
record=0
[ "${1:-}" = "--record" ] && record=1
fail=0
for cbl in "$root"/verification/*.cbl; do
    base=${cbl%.cbl}
    name=$(basename "$base")
    out=$(mktemp)
    if [ -f "$base.in" ]; then
        "$root/scripts/cobc-run.sh" "$cbl" <"$base.in" >"$out" 2>/dev/null
    else
        "$root/scripts/cobc-run.sh" "$cbl" </dev/null >"$out" 2>/dev/null
    fi
    if [ "$record" -eq 1 ]; then
        cp "$out" "$base.expected"
        echo "RECORDED $name"
    elif cmp -s "$out" "$base.expected"; then
        echo "PASS $name"
    else
        echo "FAIL $name"
        fail=1
    fi
    rm -f "$out"
done
exit $fail
