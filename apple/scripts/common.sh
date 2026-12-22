# Sourced by the two scripts beside it.
set -euo pipefail
apple="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
command -v xcodegen >/dev/null || brew install xcodegen
(cd "$apple" && xcodegen generate --quiet)

# xcodebuild's full log is thousands of lines: show the end, and every error when it fails.
run_xcodebuild() {
    local log code=0
    log="$(mktemp)"
    xcodebuild -project "$apple/Fylz.xcodeproj" -scheme Fylz -derivedDataPath "$apple/../build/xcode" \
        CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO "$@" > "$log" 2>&1 || code=$?
    if [ "$code" -ne 0 ]; then
        grep -nE 'error:|failed:|ld: |Undefined symbols|XCTAssert|No such module|Assertion Failure' "$log" | sort -u -t: -k2 | head -80 || true
    fi
    tail -25 "$log"
    return "$code"
}
