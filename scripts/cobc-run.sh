#!/bin/sh
# Compile and run one COBOL file with GnuCOBOL inside the dev image.
# Usage: scripts/cobc-run.sh path/to/program.cbl < stdin > stdout
set -u
if [ "$#" -ne 1 ]; then
    echo "usage: $0 <file.cbl>" >&2
    exit 2
fi
root=$(cd "$(dirname "$0")/.." && pwd)
file=$1
dir=$(cd "$(dirname "$file")" && pwd)
name=$(basename "$file")

if ! docker image inspect seance-cobc-dev >/dev/null 2>&1; then
    docker build -t seance-cobc-dev -f "$root/Dockerfile.dev" "$root" >&2 || exit 2
fi

# Fixed script text; the file name arrives as $1 and is never spliced into it.
script='set -e
d=$(mktemp -d)
cp "/src/$1" "$d/prog.cbl"
cd "$d"
if ! cobc -x -o prog prog.cbl 2>cobc.err; then
    echo "COMPILE ERROR"
    cat cobc.err >&2
    exit 1
fi
exec ./prog'

exec docker run --rm -i --network none -v "$dir:/src:ro" seance-cobc-dev sh -c "$script" sh "$name"
