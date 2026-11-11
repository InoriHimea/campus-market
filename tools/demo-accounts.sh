#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
JAVA="${JAVA_HOME:-/home/coder/dev/jdk}/bin/java"
JAR="app/target/campus-market-1.0.0.jar"
[[ -f "$JAR" ]] || { echo 'Build the application JAR first (mvn -DskipTests package).' >&2; exit 1; }
TEMP=$(mktemp -d)
trap 'rm -rf "$TEMP"' EXIT
python3 - "$JAR" "$TEMP" <<'PY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as archive:
    for name in archive.namelist():
        if name.startswith('BOOT-INF/lib/') and any(x in name for x in ['spring-security-crypto-', 'spring-jcl-', 'postgresql-']):
            archive.extract(name, sys.argv[2])
PY
"$JAVA" --class-path "$TEMP/BOOT-INF/lib/*" tools/DemoAccounts.java "$@"
