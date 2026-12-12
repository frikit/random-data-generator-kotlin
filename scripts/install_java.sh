#!/usr/bin/env bash
# While javaVersion (gradle.properties) is a development version, <X.Y.Z>-dev.<first 12 characters of javaRevision>
# with X.Y.Z the next release of random-data-generator-java (for example 0.2.0-dev.<sha12>),
# installs the random-data-generator-java modules (jackson, junit, spring-boot-starter) at javaRevision to Maven local
# as javaVersion, for the two consumer examples that use them; for a java release from Maven Central it does nothing.
# No Gradle build of this repository resolves them. It builds a fresh clone of that commit: the sibling checkout
# ${RDG_JAVA_DIR:-../random-data-generator-java} when it has the commit, else GitHub. The checkout itself is never
# touched. The java repository's own build and verification metadata produce the jars.
#
# The java modules depend on the core that the java repository names, and an example cannot take two core versions,
# so the java commit must name the same coreVersion as this repository, and for a core development build the same
# coreRevision: core moves first, then java, then this repository.
#
# It records the commit and each jar's SHA-256 next to the jar, and installs again when either differs, so a jar
# installed some other way is never used.
#
# Usage: scripts/install_java.sh        (does nothing when the installed jars already match)
#        RDG_JAVA_REINSTALL=1 scripts/install_java.sh
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
property() {
  sed -n "s/^$1=//p" "$2"
}
java_version="$(property javaVersion "$repo_root/gradle.properties")"
java_revision="$(property javaRevision "$repo_root/gradle.properties")"
core_revision="$(property coreRevision "$repo_root/gradle.properties")"
core_version="$(property coreVersion "$repo_root/gradle.properties")"
modules=(jackson junit spring-boot-starter)

if [[ "$java_version" != *-dev.* ]]; then
  echo "javaVersion $java_version is a release from Maven Central; nothing to install."
  exit 0
fi
if [[ ! "$java_revision" =~ ^[0-9a-f]{40}$ ]]; then
  echo "javaRevision in gradle.properties must be a full 40-character commit SHA, not '$java_revision'." >&2
  exit 1
fi
if [[ ! "$java_version" =~ ^[0-9]+\.[0-9]+\.[0-9]+-dev\.${java_revision:0:12}$ ]]; then
  echo "javaVersion $java_version must be <X.Y.Z>-dev.${java_revision:0:12}, with X.Y.Z the next release of" >&2
  echo "random-data-generator-java, named after javaRevision." >&2
  exit 1
fi

sha256() {
  shasum -a 256 "$1" | cut -d' ' -f1
}
module_dir() {
  echo "${HOME}/.m2/repository/io/github/frikit/random-data-generator-$1/${java_version}"
}
module_jar() {
  echo "$(module_dir "$1")/random-data-generator-$1-${java_version}.jar"
}
installed() {
  local module jar marker
  for module in "${modules[@]}"; do
    jar="$(module_jar "$module")"
    marker="$(module_dir "$module")/rdg-java-revision.txt"
    [[ -f "$jar" && -f "$marker" && "$(cat "$marker")" == "$java_revision $(sha256 "$jar")" ]] || return 1
  done
}

if [[ "${RDG_JAVA_REINSTALL:-}" != 1 ]] && installed; then
  echo "random-data-generator-java $java_version from $java_revision is already in Maven local."
  exit 0
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
java_dir="${RDG_JAVA_DIR:-$repo_root/../random-data-generator-java}"
if [[ -d "$java_dir/.git" ]] && git -C "$java_dir" cat-file -e "${java_revision}^{commit}" 2>/dev/null; then
  echo "Building random-data-generator-java $java_revision from a clone of $java_dir"
  git clone --quiet --no-checkout "$java_dir" "$work/java"
else
  echo "Building random-data-generator-java $java_revision from a clone of GitHub"
  git clone --quiet --no-checkout https://github.com/frikit/random-data-generator-java.git "$work/java"
fi
# A pin names a commit on java's main, never a branch commit that a later force-push or branch deletion could lose.
if ! git -C "$work/java" merge-base --is-ancestor "$java_revision" origin/main; then
  echo "javaRevision $java_revision is not on the main branch of random-data-generator-java." >&2
  exit 1
fi
git -C "$work/java" -c advice.detachedHead=false checkout --quiet "$java_revision"

# Both the core version and, while core is a development build, the core commit must match: once core is released,
# both repositories drop coreRevision, and the version alone names the core.
java_core_version="$(property coreVersion "$work/java/gradle.properties")"
java_core_revision="$(property coreRevision "$work/java/gradle.properties")"
if [[ "$java_core_version" != "$core_version" || "$java_core_revision" != "$core_revision" ]]; then
  echo "random-data-generator-java $java_revision pins core $java_core_version ($java_core_revision), and this" >&2
  echo "repository pins $core_version ($core_revision): move both to the same core (core first, then java, then" >&2
  echo "this repository)." >&2
  exit 1
fi

publish_tasks=()
for module in "${modules[@]}"; do
  publish_tasks+=(":${module}:publishToMavenLocal")
done
(cd "$work/java" && ./scripts/install_core.sh &&
  ./gradlew --no-daemon --quiet "${publish_tasks[@]}" -PreleaseVersion="$java_version")

for module in "${modules[@]}"; do
  jar="$(module_jar "$module")"
  test -f "$jar" || {
    echo "The java repository's publishToMavenLocal left no $jar. The examples need the default Maven local" >&2
    echo "repository, ~/.m2/repository: remove a -Dmaven.repo.local option or a <localRepository> in ~/.m2/settings.xml." >&2
    exit 1
  }
  echo "$java_revision $(sha256 "$jar")" >"$(module_dir "$module")/rdg-java-revision.txt"
done
echo "Installed random-data-generator-java $java_version from $java_revision to Maven local."
