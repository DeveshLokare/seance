#!/bin/sh
# Runs the full build (mvn -q clean verify) inside the test image, so every @Tag("cobc") test runs on Linux.
# Usage: scripts/test-in-docker.sh [--cpus N] [--thorough] [-- <extra Maven arguments>]
set -u
usage() {
    echo "usage: $0 [--cpus N] [--thorough] [-- <extra Maven arguments>]" >&2
    exit 2
}
cpus=""
thorough=0
while [ "$#" -gt 0 ]; do
    case $1 in
        --cpus)
            [ "$#" -ge 2 ] || usage
            cpus=$2
            shift 2
            ;;
        --thorough)
            thorough=1
            shift
            ;;
        --)
            shift
            break
            ;;
        *)
            usage
            ;;
    esac
done
if [ -n "$cpus" ]; then
    printf '%s\n' "$cpus" | grep -Eq '^[0-9]+(\.[0-9]+)?$' || usage
fi
if [ "$thorough" -eq 1 ]; then
    set -- -Pthorough "$@"
fi
root=$(cd "$(dirname "$0")/.." && pwd)
if ! docker image inspect seance-cobc-dev >/dev/null 2>&1; then
    docker build -t seance-cobc-dev -f "$root/Dockerfile.dev" "$root" >&2 || exit 2
fi
if ! docker image inspect seance-test >/dev/null 2>&1; then
    docker build -t seance-test -f "$root/Dockerfile.test" "$root/scripts/docker" >&2 || exit 2
fi
# --init runs a tiny init as PID 1 that reaps the processes the tests kill; without it they stay as zombies.
if [ -n "$cpus" ]; then
    exec docker run --rm --init --cpus "$cpus" -v "$root:/src:ro" -v seance-m2:/home/probe/.m2 \
        seance-test seance-test-build "$@"
fi
exec docker run --rm --init -v "$root:/src:ro" -v seance-m2:/home/probe/.m2 seance-test seance-test-build "$@"