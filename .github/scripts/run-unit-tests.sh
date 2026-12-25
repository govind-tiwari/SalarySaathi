#!/usr/bin/env bash
# Run this inside "firebase emulators:exec --only firestore,auth --project demo-no-project".
set -euo pipefail

# A cold emulator can make the first test time out, so this run only warms it up. The full run decides the result.
./gradlew :app:testDebugUnitTest --tests '*SaveResultCallbackEmulatorTest' --no-daemon ||
  echo "Warm-up failed. The full run follows."

set +e
./gradlew :app:testDebugUnitTest --no-daemon 2>&1 | tee /tmp/gradle-test.log
GRADLE_EXIT=${PIPESTATUS[0]}
set -e
test $GRADLE_EXIT -eq 0 || {
  python3 - <<'PY'
  import glob, xml.etree.ElementTree as ET
  for fn in glob.glob('app/build/test-results/testDebugUnitTest/*.xml'):
      r=ET.parse(fn).getroot()
      for tc in r.iter('testcase'):
          for fail in list(tc):
              if fail.tag in ('failure','error'):
                  msg=(fail.get('message') or '')[:500].replace(chr(10),' ')
                  print(f"::error::{tc.get('classname')}.{tc.get('name')} :: {msg}")
  PY
  grep -E "^e: |FAILED|error:|What went wrong" -A2 /tmp/gradle-test.log | head -40 | while IFS= read -r line; do echo "::error::$line"; done
  exit 1
}
