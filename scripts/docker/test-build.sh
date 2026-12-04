#!/bin/sh
# Runs inside the test image. Copies the read-only repository to a scratch directory and runs the full build
# there, so nothing is written to the mounted source. Extra arguments go to Maven.
set -eu
build=$(mktemp -d)
tar -C /src --exclude=./.git --exclude=./target --exclude='./*/target' --exclude='./*/.jqwik-database' -cf - . \
    | tar -C "$build" -xf -
cd "$build"
exec mvn -q clean verify "$@"