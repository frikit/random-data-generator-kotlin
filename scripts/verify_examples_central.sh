#!/bin/bash
# Verify published artifacts from Maven Central without Maven-local resolution.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${RDG_VERSION:-}"
MAVEN_REPOSITORY="$(mktemp -d "${TMPDIR:-/tmp}/random-data-generator-central-m2.XXXXXX")"

cleanup() {
    rm -rf "${MAVEN_REPOSITORY}"
}
trap cleanup EXIT

if [[ -z "${VERSION}" ]]; then
    echo "RDG_VERSION must name the published version to verify (for example 2.3.0)." >&2
    exit 1
fi
if [[ "${VERSION}" == *SNAPSHOT* ]]; then
    echo "RDG_VERSION must be a published non-SNAPSHOT version, got: ${VERSION}" >&2
    exit 1
fi

"${REPO_ROOT}/scripts/require_java21.sh"

step() { echo; echo "==> $*"; }

property() {
    awk -F= -v key="$1" '$1 == key { print substr($0, index($0, "=") + 1) }' "${REPO_ROOT}/gradle.properties"
}
CORE_VERSION="${RDG_CORE_VERSION:-$(property coreVersion)}"
JAVA_VERSION="${RDG_JAVA_VERSION:-$(property javaVersion)}"
if [[ "${CORE_VERSION}" == *-dev.* || "${JAVA_VERSION}" == *-dev.* ]]; then
    echo "coreVersion ${CORE_VERSION} or javaVersion ${JAVA_VERSION} is not on Maven Central; set RDG_CORE_VERSION and" >&2
    echo "RDG_JAVA_VERSION to the releases to verify with." >&2
    exit 1
fi
MAVEN_VERSION_ARGS=(-Dmaven.repo.local="${MAVEN_REPOSITORY}" -Drdg.version="${VERSION}" -Drdg.core.version="${CORE_VERSION}" -Drdg.java.version="${JAVA_VERSION}")

step "Verify Kotlin Maven consumer from Maven Central"
(
    cd "${REPO_ROOT}/examples/kotlin-maven"
    mvn -q "${MAVEN_VERSION_ARGS[@]}" test
)

step "Verify Kotlin Maven integration consumer from Maven Central"
(
    cd "${REPO_ROOT}/examples/kotlin-maven-integrations"
    mvn -q "${MAVEN_VERSION_ARGS[@]}" test
)

step "Verify Kotlin Gradle consumer from Maven Central"
(
    cd "${REPO_ROOT}/examples/kotlin-gradle"
    ./gradlew -PrdgVersion="${VERSION}" -PrdgCoreVersion="${CORE_VERSION}" -PrdgJavaVersion="${JAVA_VERSION}" \
        -PrdgRepository=central test --no-daemon --console=plain
)

# Succeeds when ANDROID_HOME, or else ANDROID_SDK_ROOT, names a directory, which is then exported as
# ANDROID_HOME for the Android Gradle plugin. Without one, the Android consumer is skipped unless
# RDG_REQUIRE_ANDROID_SDK is true, which makes a missing SDK an error.
require_android_sdk() {
    local sdk
    for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
        if [[ -n "${sdk}" && -d "${sdk}" ]]; then
            export ANDROID_HOME="${sdk}"
            return 0
        fi
    done
    if [[ "${RDG_REQUIRE_ANDROID_SDK:-false}" == "true" ]]; then
        echo "An Android SDK is required: set ANDROID_HOME or ANDROID_SDK_ROOT to its directory."
        exit 1
    fi
    return 1
}

if require_android_sdk; then
    step "Verify Kotlin Android unit-test consumer from Maven Central (Android SDK at ${ANDROID_HOME})"
    (
        cd "${REPO_ROOT}/examples/kotlin-android"
        ./gradlew -PrdgVersion="${VERSION}" -PrdgCoreVersion="${CORE_VERSION}" -PrdgJavaVersion="${JAVA_VERSION}" \
            -PrdgRepository=central test --no-daemon --console=plain
    )
else
    step "Skip Kotlin Android unit-test consumer"
    echo "No Android SDK: set ANDROID_HOME or ANDROID_SDK_ROOT to run it."
fi

echo "Maven Central consumer verification passed for random-data-generator ${VERSION}."
