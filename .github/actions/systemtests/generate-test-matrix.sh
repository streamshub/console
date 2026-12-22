#!/usr/bin/env bash
set -xeuo pipefail

# Use env variables (set in workflow)
TESTCASE="${TESTCASE:-}"
PROFILE="${PROFILE:-}"

# --- CASE 1: specific testcase provided ---
if [[ -n "$TESTCASE" ]]; then
  echo "Single testcase detected: $TESTCASE"
  echo "matrix={\"include\":[{\"testcase\":\"$TESTCASE\",\"profile\":\"$PROFILE\"}]}" >> "$GITHUB_OUTPUT"
  exit 0
fi

# --- CASE 2: specific profile provided ---
echo "No specific testcase provided, generating matrix..."
FILES=$(find systemtests/src/test/java -type f -name '*ST.java' ! -name 'AbstractST.java' ! -name 'AbstractUpgradeST.java')

# Keep only the classes that carry a tag selected by the profile, so no cluster is created just to run zero tests.
# The tags must match the groups of the profiles in systemtests/pom.xml.
case "$PROFILE" in
  smoke)       TAGS="SMOKE" ;;
  acceptance)  TAGS="SMOKE|ACCEPTANCE" ;;
  regression)  TAGS="REGRESSION" ;;
  olm-upgrade) TAGS="OLM_UPGRADE" ;;
  yaml-upgrade) TAGS="YAML_UPGRADE" ;;
  upgrade)     TAGS="OLM_UPGRADE|YAML_UPGRADE" ;;
  *)           TAGS="" ;;
esac

if [[ -n "$TAGS" ]]; then
  # Class-level tags only: method-level @Tag annotations are indented
  FILES=$(grep -l -E "^@Tag\(TestTags\.($TAGS)\)" $FILES || true)
fi

if [[ -z "$FILES" ]]; then
  echo "No system test classes are tagged for profile '$PROFILE'"
  echo "matrix={\"include\":[]}" >> "$GITHUB_OUTPUT"
  exit 0
fi

MATRIX="["
SEP=""
for f in $FILES; do
  NAME=$(basename "$f" .java)
  if [[ -n "$PROFILE" ]]; then
    MATRIX+="${SEP}{\"testcase\":\"$NAME\",\"profile\":\"$PROFILE\"}"
  else
    MATRIX+="${SEP}{\"testcase\":\"$NAME\"}"
  fi
  SEP=","
done
MATRIX+="]"

echo "Matrix: $MATRIX"
echo "matrix={\"include\":$MATRIX}" >> "$GITHUB_OUTPUT"
