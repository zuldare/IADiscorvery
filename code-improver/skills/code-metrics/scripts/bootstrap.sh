#!/usr/bin/env bash
# Descarga los jars de PMD en ../lib si faltan. Idempotente.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LIB="$HERE/../lib"
PMD_VERSION="$(grep '^pmd.version=' "$HERE/versions.properties" | cut -d= -f2)"

if ls "$LIB"/pmd-java-"$PMD_VERSION".jar >/dev/null 2>&1; then
  echo "lib OK (pmd $PMD_VERSION)"
  exit 0
fi

mkdir -p "$LIB"
rm -f "$LIB"/*.jar
( cd "$HERE" && mvn -q -B dependency:copy-dependencies -Dpmd.version="$PMD_VERSION" -DoutputDirectory="$LIB" -DincludeScope=runtime )
echo "lib listo: $(ls "$LIB" | wc -l) jars (pmd $PMD_VERSION)"
