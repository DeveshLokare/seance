#!/bin/sh
# Rewrites samples/<name>.explain.json with fresh model explanations (free OpenRouter models only).
# Needs SEANCE_LLM_API_KEY; SEANCE_LLM_MODEL and SEANCE_LLM_FALLBACK_MODELS are optional.
# Usage (from anywhere): SEANCE_LLM_API_KEY=... scripts/regenerate-explanations.sh
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
if [ -z "${SEANCE_LLM_API_KEY:-}" ]; then
  echo "SEANCE_LLM_API_KEY is not set" >&2
  exit 2
fi
mvn -q -pl seance-web -am package -DskipTests
exec java -cp seance-web/target/seance-web.jar \
  -Dloader.main=dev.seance.web.llm.RegenerateExplanations \
  org.springframework.boot.loader.launch.PropertiesLauncher samples
