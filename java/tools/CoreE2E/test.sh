#!/usr/bin/env bash
# Offline build from populated caches. Only run.py executes the test workloads.
set -euo pipefail
cd "$(dirname "$0")/../.."
cache="${NUGET_PACKAGES:-$HOME/.nuget/packages}"
for project in EmptyCore CoreE2E; do
    dotnet build "tools/$project" --source "$cache" -p:NuGetAudit=false -v:q >&2
done
./mvnw -o -B -ntp -pl openbullet-migration -am -DskipTests package >&2
python3 -I tools/CoreE2E/test_sandbox.py >&2
exec python3 -I tools/CoreE2E/run.py
