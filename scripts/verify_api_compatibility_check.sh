#!/usr/bin/env bash
# Exercises the public API check (./gradlew checkApiCompatibility) against a baseline that this build
# records itself, so that the path a release depends on runs before the first release sets
# apiBaselineVersion, and keeps running after it:
#  1. the build compared with itself is compatible, with no additions, in every published module;
#  2. a kotlin-dsl baseline that also holds a public class, and a member of an existing class, fails, and the
#     failure names both;
#  3. against that baseline, the accepted-breaks file of the development line subtracts exactly the breaks it
#     lists: on a 0.N.0-SNAPSHOT line (accepted-breaks-0.N.txt) and on a major N.0.0-SNAPSHOT line
#     (accepted-breaks-N.0.txt) the check passes only when the file lists every break and nothing else, and on
#     a 0.N.M patch line, or with the file of another line, the file itself fails the check.
#     developmentVersion is overridden on the command line, and the file is written to kotlin-dsl/api for the run.
# The baseline is the Kotlin ABI dump that ./gradlew updateKotlinApiBaseline records as
# <module>/api/<module>-<apiBaselineVersion>.api, here for the throwaway version below. That task replaces every
# .api file in the directory, so each module's api directory is moved to a temporary directory for the run, and
# cleanup puts it back and removes what the script wrote.
#
# Usage: ./scripts/verify_api_compatibility_check.sh
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLEW="${REPO_ROOT}/gradlew"
# A version that no release has, so that no committed baseline dump has its name.
BASELINE_VERSION="0.0.0-api-check"
# The module whose baseline gets the breaks, and the package, as the dump writes it, of the class it gains.
BREAK_MODULE="kotlin-dsl"
REMOVED_PACKAGE="io/github/frikit/rdg/dsl"
REMOVED_CLASS="RemovedSinceBaseline"
REMOVED_MEMBER="public final fun removedSinceBaseline ()V"

cd "${REPO_ROOT}"
"${REPO_ROOT}/scripts/require_java21.sh"

PUBLISHED_MODULES="$(awk -F= '$1 == "publishedModules" { print substr($0, index($0, "=") + 1) }' gradle.properties)"
IFS=',' read -r -a MODULES <<< "${PUBLISHED_MODULES}"
[[ " ${MODULES[*]} " == *" ${BREAK_MODULE} "* ]] ||
    { echo "FAIL: ${BREAK_MODULE} is not in publishedModules (gradle.properties): ${PUBLISHED_MODULES}" >&2; exit 1; }

# The build compared with itself makes none of the breaks that a major line or a 0.N line accepts, and the
# check reports each as stale. Such a line has a release baseline, which exercises the check on every build.
shopt -s nullglob
for module in "${MODULES[@]}"; do
    for accepted in "${module}"/api/accepted-breaks-*.txt; do
        if grep -qvE '^[[:space:]]*(#|$)' "${accepted}"; then
            echo "Skipped: ${accepted} lists accepted breaks, which a build compared with itself does not make."
            exit 0
        fi
    done
done
shopt -u nullglob

WORK="$(mktemp -d "${TMPDIR:-/tmp}/random-data-generator-api-check.XXXXXX")"
OUTPUT="${WORK}/check.log"
touch "${OUTPUT}"
# The api directory of each module, with its committed baseline dump and any accepted-breaks file, is kept in
# ${WORK}/api/<module> meanwhile. PREPARED names each module whose directory was moved there or did not exist, so
# cleanup deletes and restores the directories of those modules only.
PREPARED=""
cleanup() {
    for module in ${PREPARED}; do
        rm -rf "${REPO_ROOT:?}/${module}/api"
        if [[ -d "${WORK}/api/${module}" ]]; then mv "${WORK}/api/${module}" "${REPO_ROOT}/${module}/api"; fi
    done
    rm -rf "${WORK}"
}
trap cleanup EXIT

step() { echo; echo "==> $*"; }
fail() {
    echo "FAIL: $*" >&2
    echo "Output of the last Gradle run:" >&2
    sed 's/^/  /' "${OUTPUT}" >&2
    exit 1
}

# Runs the check of every module against the baseline dumps, with any further Gradle arguments, and returns its
# exit status; the output goes to ${OUTPUT}. --continue runs the check of each module even when another fails.
check_api() {
    local status=0
    "${GRADLEW}" checkApiCompatibility --continue "$@" \
        -PapiBaselineVersion="${BASELINE_VERSION}" \
        --console=plain > "${OUTPUT}" 2>&1 || status=$?
    return "${status}"
}

step "Record the Kotlin ABI of this build as the baseline ${BASELINE_VERSION}"
mkdir -p "${WORK}/api"
for module in "${MODULES[@]}"; do
    if [[ -d "${module}/api" ]]; then mv "${module}/api" "${WORK}/api/${module}"; fi
    PREPARED="${PREPARED} ${module}"
done
"${GRADLEW}" updateKotlinApiBaseline -PapiBaselineVersion="${BASELINE_VERSION}" --console=plain > "${OUTPUT}" 2>&1 ||
    fail "updateKotlinApiBaseline did not record the baseline"
for module in "${MODULES[@]}"; do
    dump="${module}/api/${module}-${BASELINE_VERSION}.api"
    [[ -f "${dump}" ]] || fail "updateKotlinApiBaseline left no ${dump}"
done
BASELINE_DUMP="${BREAK_MODULE}/api/${BREAK_MODULE}-${BASELINE_VERSION}.api"

step "Compare the build with itself"
check_api || fail "the build is not compatible with itself"
for module in "${MODULES[@]}"; do
    COMPATIBLE="random-data-generator-${module}: compatible with the ${BASELINE_VERSION} public API (0 additions)."
    grep -qxF "${COMPATIBLE}" "${OUTPUT}" || fail "the check did not print: ${COMPATIBLE}"
    echo "OK: ${COMPATIBLE}"
done

step "Compare the build with a ${BREAK_MODULE} baseline that has a class and a member more"
# The member goes into the first class of the dump; the class is appended, in the package of the module.
grep -q "^public .* ${REMOVED_PACKAGE}/[^/ ]* " "${BASELINE_DUMP}" ||
    { echo "FAIL: ${BASELINE_DUMP} has no class in ${REMOVED_PACKAGE}" >&2; exit 1; }
MEMBER_CLASS="$(awk '/ \{$/ { sub(/ \{$/, ""); sub(/ : .*/, ""); n = split($0, words, " "); print words[n]; exit }' "${BASELINE_DUMP}")"
[[ -n "${MEMBER_CLASS}" ]] || { echo "FAIL: ${BASELINE_DUMP} has no class" >&2; exit 1; }
awk -v member="${REMOVED_MEMBER}" '{ print } / \{$/ && !done { print "\t" member; done = 1 }' "${BASELINE_DUMP}" \
    > "${WORK}/baseline.api"
printf '\npublic final class %s/%s {\n\tpublic fun <init> ()V\n}\n' "${REMOVED_PACKAGE}" "${REMOVED_CLASS}" \
    >> "${WORK}/baseline.api"
mv "${WORK}/baseline.api" "${BASELINE_DUMP}"

if check_api; then
    fail "the check passed although the baseline has ${REMOVED_PACKAGE}/${REMOVED_CLASS} and ${MEMBER_CLASS}.removedSinceBaseline"
fi
CLASS_BREAK="${REMOVED_PACKAGE//\//.}.${REMOVED_CLASS}: removed \`public final class ${REMOVED_PACKAGE}/${REMOVED_CLASS}\`"
MEMBER_BREAK="${MEMBER_CLASS//\//.}: removed \`${REMOVED_MEMBER}\`"
for expected in "${CLASS_BREAK}" "${MEMBER_BREAK}"; do
    grep -qF "${expected}" "${OUTPUT}" || fail "the failure does not name: ${expected}"
    echo "OK: reported ${expected}"
done
for module in "${MODULES[@]}"; do
    [[ "${module}" == "${BREAK_MODULE}" ]] && continue
    COMPATIBLE="random-data-generator-${module}: compatible with the ${BASELINE_VERSION} public API (0 additions)."
    grep -qxF "${COMPATIBLE}" "${OUTPUT}" || fail "the check did not print: ${COMPATIBLE}"
done
# The breaks exactly as the failure lists them, one per line, the form an accepted-breaks file lists.
BREAKS=()
while IFS= read -r found; do
    BREAKS+=("${found}")
done < <(awk '
    / breaks the .* public API \(/ { listing = 1; next }
    listing && /To fix it/ { exit }
    listing { sub(/^[[:space:]]+/, ""); print }' "${OUTPUT}")
[[ "${#BREAKS[@]}" -eq 2 ]] || fail "the failure does not list exactly the two breaks, one per line"
OTHER_BREAKS=()
for found in "${BREAKS[@]}"; do
    [[ "${found}" == "${MEMBER_BREAK}" ]] || OTHER_BREAKS+=("${found}")
done
[[ "${#OTHER_BREAKS[@]}" -eq 1 && "${OTHER_BREAKS[0]}" == "${CLASS_BREAK}" ]] ||
    fail "the failure does not list the removed class and the removed member on lines of their own"
BREAK_COUNT="${#BREAKS[@]}"
STALE_BREAK="${REMOVED_PACKAGE//\//.}.NeverInTheBaseline: removed \`public final class ${REMOVED_PACKAGE}/NeverInTheBaseline\`"

API_PATH="${BREAK_MODULE}/api"

# Writes kotlin-dsl/api/<file> with a header comment and the given entries, after removing every other
# accepted-breaks file of that module.
accept_breaks() {
    local file="$1"
    shift
    rm -f "${API_PATH}"/accepted-breaks-*.txt
    { echo "# Written by scripts/verify_api_compatibility_check.sh for one run of the check."; printf '%s\n' "$@"; } \
        > "${API_PATH}/${file}"
}

# Requires that the last run failed and printed the given text.
expect_failure() {
    local status="$1" expected="$2"
    [[ "${status}" -ne 0 ]] || fail "the check passed, although it should fail with: ${expected}"
    grep -qF "${expected}" "${OUTPUT}" || fail "the failure does not say: ${expected}"
    echo "OK: failed with ${expected}"
}

step "Accept listed breaks on a 0.N line and on a major line, and nothing else"
for line in "0.2:0.2.0-SNAPSHOT" "2.0:2.0.0-SNAPSHOT"; do
    LINE="${line%%:*}"
    LINE_VERSION="${line#*:}"
    FILE="accepted-breaks-${LINE}.txt"

    echo "-- development line ${LINE_VERSION}, ${FILE}"
    accept_breaks "${FILE}" "${OTHER_BREAKS[@]}"
    status=0
    check_api -PdevelopmentVersion="${LINE_VERSION}" || status=$?
    expect_failure "${status}" "random-data-generator-${BREAK_MODULE} breaks the ${BASELINE_VERSION} public API (1 incompatible change not listed in ${API_PATH}/${FILE}):"
    grep -qF "  ${MEMBER_BREAK}" "${OUTPUT}" || fail "the failure does not list the unlisted break: ${MEMBER_BREAK}"
    grep -qF "If the ${LINE}.0 plan names this break, add each line above to ${API_PATH}/${FILE}" "${OUTPUT}" ||
        fail "the failure does not say how to list a break of the ${LINE}.0 plan"

    # Indented, as a failure prints them: the check trims each entry.
    accept_breaks "${FILE}" "${BREAKS[@]/#/  }"
    check_api -PdevelopmentVersion="${LINE_VERSION}" || fail "the check rejected breaks that ${API_PATH}/${FILE} lists"
    ACCEPTED="random-data-generator-${BREAK_MODULE}: compatible with the ${BASELINE_VERSION} public API (0 additions; ${BREAK_COUNT} accepted breaks in ${API_PATH}/${FILE})."
    grep -qxF "${ACCEPTED}" "${OUTPUT}" || fail "the check did not print: ${ACCEPTED}"
    echo "OK: ${ACCEPTED}"

    accept_breaks "${FILE}" "${BREAKS[@]}" "${STALE_BREAK}"
    status=0
    check_api -PdevelopmentVersion="${LINE_VERSION}" || status=$?
    expect_failure "${status}" "${API_PATH}/${FILE} lists 1 break that random-data-generator-${BREAK_MODULE} no longer makes"
    grep -qF "  ${STALE_BREAK}" "${OUTPUT}" || fail "the failure does not list the stale entry: ${STALE_BREAK}"
done

# A 0.N.M patch line, a minor line from 1.0.0 on and 0.0.0 accept no break, so any accepted-breaks file fails;
# another 0.N line rejects the file of 0.2.
for line_version in 0.2.1-SNAPSHOT 2.1.0-SNAPSHOT 0.0.0-SNAPSHOT; do
    echo "-- development line ${line_version}, accepted-breaks-0.2.txt"
    accept_breaks accepted-breaks-0.2.txt "${BREAKS[@]}"
    status=0
    check_api -PdevelopmentVersion="${line_version}" || status=$?
    expect_failure "${status}" "${API_PATH}/accepted-breaks-0.2.txt exists, but the development line ${line_version} is neither a major N.0.0-SNAPSHOT nor a 0.N.0-SNAPSHOT"
done
echo "-- development line 0.3.0-SNAPSHOT, accepted-breaks-0.2.txt"
status=0
check_api -PdevelopmentVersion=0.3.0-SNAPSHOT || status=$?
expect_failure "${status}" "${API_PATH}/accepted-breaks-0.2.txt does not belong to the development line 0.3.0-SNAPSHOT, whose accepted breaks are in ${API_PATH}/accepted-breaks-0.3.txt"

echo
echo "Public API check verified: it accepts an unchanged API, reports a removed class and a removed member, and accepts exactly the breaks that the accepted-breaks file of a 0.N or major development line lists."
