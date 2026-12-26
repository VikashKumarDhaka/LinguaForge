#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 tools/verify_content.py
mkdir -p build/core-checks
app_sources=app/src/main/java/dev/phrasecraft/english
javac --release 17 -d build/core-checks \
    "$app_sources/ReviewSchedule.java" "$app_sources/PeerPractice.java" "$app_sources/MatchLinks.java" tools/CoreChecks.java
java -cp build/core-checks dev.phrasecraft.english.CoreChecks
