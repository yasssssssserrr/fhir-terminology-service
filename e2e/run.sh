#!/usr/bin/env bash
# End to end: the fhir-isik-mii-validator CLI validates three Observations against a running terminology service.
# usage: e2e/run.sh <validator jar> <service base url, e.g. http://localhost:8080/fhir>
set -u
jar=$1
tx=$2
dir=$(cd "$(dirname "$0")" && pwd)
out=$(mktemp -d)
fail=0

check() { # description, command that must succeed
  if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi
}

run() { # name; sets $exit_code, report in $out/<name>.txt and $out/<name>.sarif
  java -jar "$jar" validate "$dir/$1.json" --tx-server "$tx" --sarif "$out/$1.sarif" > "$out/$1.txt" 2>&1
  exit_code=$?
}

run known-code
check "a code of the sample passes" "[ $exit_code -eq 0 ] && ! grep -q 'Remote Terminology' '$out/known-code.sarif'"

run wrong-display
check "a wrong display is a warning with the service's message" \
  "[ $exit_code -eq 0 ] && grep -q \"Wrong display 'Kreatinin' for http://loinc.org#2160-0\" '$out/wrong-display.sarif'"

run unknown-code
check "an unknown code is an error" \
  "[ $exit_code -eq 1 ] && grep -q \"not in the code system 'http://loinc.org'\" '$out/unknown-code.txt'"

exit $fail
