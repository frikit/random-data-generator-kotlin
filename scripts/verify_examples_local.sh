#!/bin/bash
# Publish local artifacts and run the consumer examples against them.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLEW="${REPO_ROOT}/gradlew"
property() {
    awk -F= -v key="$1" '$1 == key { print substr($0, index($0, "=") + 1) }' "${REPO_ROOT}/gradle.properties"
}
DEFAULT_VERSION="$(property developmentVersion)"
PUBLISHED_MODULES="$(property publishedModules)"
CORE_VERSION="$(property coreVersion)"
JAVA_VERSION="$(property javaVersion)"
JAVA_MINIMUM_VERSION="$(property javaMinimumVersion)"
VERSION="${RDG_VERSION:-${DEFAULT_VERSION}}"
REQUIRE_JAVA17="${RDG_REQUIRE_JAVA17:-false}"
REQUIRE_ANDROID_SDK="${RDG_REQUIRE_ANDROID_SDK:-false}"

if [[ -z "${PUBLISHED_MODULES}" || -z "${CORE_VERSION}" || -z "${JAVA_VERSION}" || -z "${JAVA_MINIMUM_VERSION}" ]]; then
    echo "gradle.properties must define publishedModules, coreVersion, javaVersion and javaMinimumVersion." >&2
    exit 1
fi
PUBLISH_TASKS=()
IFS=',' read -r -a published_modules <<< "${PUBLISHED_MODULES}"
for module in "${published_modules[@]}"; do
    PUBLISH_TASKS+=(":${module}:publishToMavenLocal")
done

step() { echo; echo "==> $*"; }

# Whether Gradle's toolchain detection, which the example builds use, finds a JDK of the given version, whose
# directory it then sets in FOUND_JDK_HOME. Without one the run fails when RDG_REQUIRE_JAVA17=true, as CI
# sets, and skips the examples on that Java otherwise.
FOUND_JDK_HOME=""
require_jdk() {
    local version="$1" toolchains
    if ! toolchains="$("${GRADLEW}" -p "${REPO_ROOT}/examples/kotlin-gradle" -q javaToolchains --no-daemon --console=plain)"; then
        echo "Listing the JDKs that Gradle detects failed."
        exit 1
    fi
    # Each detected Java is an entry that starts with " + "; the report also lists JREs, which cannot compile.
    # Prints the location of the first JDK of that version.
    FOUND_JDK_HOME="$(awk -v version="${version}" '
        function check() { if (found == "" && language == version && jdk == "true") found = home }
        /^ \+ / { check(); language = ""; jdk = ""; home = "" }
        /\| Location:/ { home = $0; sub(/^.*\| Location:[[:space:]]*/, "", home) }
        /\| Language Version:/ { language = $NF }
        /\| Is JDK:/ { jdk = $NF }
        END { check(); if (found != "") print found }' <<< "${toolchains}")"
    if [[ -n "${FOUND_JDK_HOME}" ]]; then
        return 0
    fi
    if [[ "${REQUIRE_JAVA17}" == "true" ]]; then
        echo "Gradle detects no JDK ${version} (./gradlew javaToolchains), which RDG_REQUIRE_JAVA17=true requires."
        exit 1
    fi
    return 1
}

# Succeeds when ANDROID_HOME, or else ANDROID_SDK_ROOT, names a directory, which is then exported as
# ANDROID_HOME for the Android Gradle plugin. Without one, the Android example is skipped unless
# RDG_REQUIRE_ANDROID_SDK is true, which makes a missing SDK an error.
require_android_sdk() {
    local sdk
    for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
        if [[ -n "${sdk}" && -d "${sdk}" ]]; then
            export ANDROID_HOME="${sdk}"
            return 0
        fi
    done
    if [[ "${REQUIRE_ANDROID_SDK}" == "true" ]]; then
        echo "An Android SDK is required: set ANDROID_HOME or ANDROID_SDK_ROOT to its directory."
        exit 1
    fi
    return 1
}

cd "${REPO_ROOT}"

"${REPO_ROOT}/scripts/require_java21.sh"
"${REPO_ROOT}/scripts/install_core.sh"
"${REPO_ROOT}/scripts/install_java.sh"

step "Publish random-data-generator modules ${VERSION} to Maven local"
"${GRADLEW}" \
    "${PUBLISH_TASKS[@]}" \
    -PreleaseVersion="${VERSION}" \
    --no-daemon \
    --console=plain

VERSION_ARGS=(-PrdgVersion="${VERSION}" -PrdgCoreVersion="${CORE_VERSION}" -PrdgJavaVersion="${JAVA_VERSION}")
MAVEN_VERSION_ARGS=(-Drdg.version="${VERSION}" -Drdg.core.version="${CORE_VERSION}" -Drdg.java.version="${JAVA_VERSION}")

step "Verify Kotlin + Gradle example"
(
    cd "${REPO_ROOT}/examples/kotlin-gradle"
    ./gradlew "${VERSION_ARGS[@]}" test --no-daemon --console=plain
)

step "Verify Kotlin + Maven example"
(
    cd "${REPO_ROOT}/examples/kotlin-maven"
    mvn -q "${MAVEN_VERSION_ARGS[@]}" test
)

step "Verify Kotlin + Maven integration modules example"
(
    cd "${REPO_ROOT}/examples/kotlin-maven-integrations"
    mvn -q "${MAVEN_VERSION_ARGS[@]}" test
)

# The oldest Java that the modules run on: the Android example's unit tests run on the Java that runs Gradle.
MINIMUM_JDK_HOME=""
if require_jdk "${JAVA_MINIMUM_VERSION}"; then
    MINIMUM_JDK_HOME="${FOUND_JDK_HOME}"
fi

if require_android_sdk; then
    step "Verify Kotlin + Android unit-test example (Android SDK at ${ANDROID_HOME})"
    (
        cd "${REPO_ROOT}/examples/kotlin-android"
        ./gradlew "${VERSION_ARGS[@]}" test --no-daemon --console=plain
    )
    if [[ -n "${MINIMUM_JDK_HOME}" ]]; then
        step "Verify Kotlin + Android unit-test example with Gradle on Java ${JAVA_MINIMUM_VERSION}"
        (
            cd "${REPO_ROOT}/examples/kotlin-android"
            export JAVA_HOME="${MINIMUM_JDK_HOME}"
            ./gradlew --version --no-daemon | grep -E '^(Launcher|Daemon) JVM'
            ./gradlew "${VERSION_ARGS[@]}" test --rerun-tasks --no-daemon --console=plain
        )
    else
        step "Skip Kotlin + Android unit-test example on Java ${JAVA_MINIMUM_VERSION}"
        echo "Gradle detects no JDK ${JAVA_MINIMUM_VERSION}; install one, or set RDG_REQUIRE_JAVA17=true to fail instead."
    fi
else
    step "Skip Kotlin + Android unit-test example"
    echo "No Android SDK: set ANDROID_HOME or ANDROID_SDK_ROOT to run it."
fi
