# Dependency reproducibility

The build pins direct dependency versions and rejects non-reproducible selectors. Gradle wrapper distributions are
checksum-verified and GitHub Actions are SHA-pinned. `gradle/verification-metadata.xml` holds reviewed SHA-256
checksums for every resolved external artifact, random-data-generator-core included. The one exception is allowed
only while the build uses a development build of core, which is built locally from a pinned commit; see
[development builds of core](#development-builds-of-core).

## Repository policy

Dependencies come from Maven Central, random-data-generator-core included. Only while `coreVersion` in
`gradle.properties` is a development version (it contains `-dev.`) does `settings.gradle.kts` take `io.github.frikit:random-data-generator-core`, and only that module,
from Maven local (`exclusiveContent`). `RepositoriesMode.FAIL_ON_PROJECT_REPOS` stops a project or plugin from adding
another repository. Plugins come from the Gradle Plugin Portal and Maven Central, and `buildSrc` declares Maven
Central explicitly.

Every configuration calls Gradle's `failOnNonReproducibleResolution()`, so dynamic selectors such as `1.+`, version
ranges and changing modules fail. A core development version is a fixed version named after its commit, not a
snapshot.

The Kotlin Gradle plugin and the published standard library move apart: `kotlin` in `gradle/libs.versions.toml` is
the compiler, while each module's `coreLibrariesVersion` fixes the `kotlin-stdlib` version that its POM names, and
the DSL's `kotlin-reflect` version. A compiler update changes no published dependency; a change of `coreLibrariesVersion`, or of the
Kotlin language and API version, changes what users need and is the owner's decision
([VERSIONING.md](../../VERSIONING.md)). The Kotest module exposes `kotest-property` through its `api` configuration, so a Kotest update reaches users and
gets a changelog entry.

The standalone builds under `examples/` resolve from Maven local and then Maven Central: they are consumer
simulations of the modules published to Maven local, with no verification metadata.

## Moving the pinned core

`coreVersion` names the random-data-generator-core release that the modules build against. The build takes it from
Maven Central like any other dependency, and `scripts/install_core.sh` does nothing. The examples that use the java
modules need the same core as those modules, so core moves first, then random-data-generator-java, then this
repository. To move core to another release, in one pull request:

1. Set `coreVersion` to the release; from 1.0.0, a release of the major line that [VERSIONING.md](../../VERSIONING.md)
   names.
2. Set the same core version as the default of `rdgCoreVersion` in `examples/kotlin-gradle/build.gradle.kts` and
   `examples/kotlin-android/build.gradle.kts`, and of `rdg.core.version` in `examples/kotlin-maven/pom.xml` and
   `examples/kotlin-maven-integrations/pom.xml`; `verify_documentation_facts.sh` checks all four.
3. Move `javaVersion` to the random-data-generator-java release built on that core, as
   [the next section](#moving-the-pinned-java-modules) describes.
4. Record the checksums of the new core jar, POM and module file, and of any dependency it adds or updates, as
   [below](#updating-verification-metadata) describes, and confirm the core jar with
   `gh attestation verify --repo frikit/random-data-generator-core <jar>`.
5. Run the full gate and `./scripts/verify_examples_local.sh`, and read each failure as
   [testing](testing.md#tests-and-the-pinned-core) describes.
6. Add a `CHANGELOG.md` entry when users can notice the new core.

### Development builds of core

A change that needs core behaviour that no release has yet can build against a merged commit of core until that
release is out. `coreRevision` in `gradle.properties` is then the full SHA of a commit on core's `main`, and
`coreVersion` is `<X.Y.Z>-dev.` followed by its first 12 characters, where `X.Y.Z` is the next release of core: core's
development line without `-SNAPSHOT`, for example `0.2.0-dev.<sha12>`. `scripts/install_core.sh` builds that commit with
core's own build and verification metadata, from the sibling checkout `../random-data-generator-core` (or
`RDG_CORE_DIR`) when it has the commit and from GitHub otherwise, and installs it to Maven local with a marker that
holds the commit and the jar's SHA-256. `settings.gradle.kts` refuses any other core jar. Such a jar has no fixed
checksum, so the verification metadata needs one `<trust>` entry, in `<trusted-artifacts>`, that matches every
`random-data-generator-core` development version; its dependencies are verified as usual.

To pin one, in one pull request:

1. Land the core change on core's `main` on GitHub first, and the matching java pin on java's `main`. With a sibling
   checkout the scripts check the sibling's own `main`, but CI clones GitHub, so an unpushed commit passes locally
   and fails in CI.
2. Set `coreRevision` and `coreVersion` together; the gate, the script and the build refuse a pair that does not
   match.
3. Set the same core version as the example defaults above, and move the java modules to a development build that
   pins the same core, as the next section describes.
4. Add the trust entry, run `./scripts/install_core.sh`, and record the checksums of any runtime dependency that the
   new core adds or updates, as below.
5. Run the full gate and `./scripts/verify_examples_local.sh`, and add a `CHANGELOG.md` entry when users can notice
   the new core.

A release of this repository needs a core release: `scripts/verify_release_facts.sh` fails while `coreVersion` is a
development version or the verification metadata trusts core builds. Step 2 of the
[release runbook](../release-runbook.md) moves `coreVersion` back to a release, removes the trust entry and
`coreRevision`, and records the checksums of the released core.

## Moving the pinned java modules

`javaVersion` names the random-data-generator-java release whose `jackson`, `junit` and `spring-boot-starter`
modules the examples `examples/kotlin-maven-integrations` and `examples/kotlin-android` use, from Maven Central. No
Gradle build of this repository resolves them, so they have no trust entry and no checksums here, and
`scripts/install_java.sh` does nothing. To move it, set `javaVersion` to the java release built on the core that
`coreVersion` names, set the same version as the default of `rdgJavaVersion` in
`examples/kotlin-android/build.gradle.kts` and of `rdg.java.version` in `examples/kotlin-maven-integrations/pom.xml`,
and run `./scripts/verify_examples_local.sh`.

Until a java release has a change that the examples need, they can use a development build of java instead.
`javaRevision` is then the full SHA of a commit on the `main` of random-data-generator-java, and `javaVersion` is
`<X.Y.Z>-dev.` followed by its first 12 characters, where `X.Y.Z` is the next release of random-data-generator-java
(for example `0.2.0-dev.<sha12>`); set both together, and the example defaults as above.
`scripts/install_java.sh`, which `scripts/verify_examples_local.sh` runs, clones that commit from the sibling checkout
`../random-data-generator-java` (or `RDG_JAVA_DIR`) or from GitHub, refuses it when it builds on another core than
this repository (another `coreVersion`, or for a core development build another `coreRevision`), builds its three
modules with java's own build, and installs them to Maven local with a marker that holds the commit and each jar's
SHA-256. It installs again when a marker does not match, or with `RDG_JAVA_REINSTALL=1`. A release of this
repository needs a java release: `scripts/verify_release_facts.sh` fails while `javaVersion` is a development
version.

## Updating verification metadata

When a reviewed dependency update adds artifacts, regenerate the SHA-256 metadata:

```bash
JAVA_HOME=<JDK 21+> ./scripts/update_verification_metadata.sh
```

The script installs a core development build if `coreVersion` names one, then runs each task graph that CI, the release workflow and the gate use with
`--write-verification-metadata sha256`, because Gradle records only what an invocation resolves:

| Invocation | Graph |
| --- | --- |
| `spotlessCheck build` | compilation, all tests, coverage, and the Kotlin ABI dump of the public API check |
| `verifyReleaseSboms` | CycloneDX, in its own invocation as in CI |
| `nmcpZipAggregation` | publications for Maven Central and Maven local |

On an unchanged dependency set the script is a no-op. It fails if an existing artifact gains a second checksum
(`<also-trust>`) or a new trust exception appears: different bytes need investigation, not acceptance. Review the XML
diff and require all of the following before committing it:

1. Every component is explained by the current build and the intended update.
2. Every new artifact has a SHA-256 checksum, and there is no trusted-artifact exception other than the core entry
   that a development build of core needs.
3. Direct dependency and plugin versions match their official release pages or Maven Central metadata.
4. `./scripts/pre_commit_check.sh` passes in strict mode.

Gradle keeps entries that are no longer used. To prune them, move the file out of the repository and run the script
under a JDK 21 and a JDK 25, each with an empty `GRADLE_USER_HOME`. It bootstraps a new file, which has the core trust
entry only while `coreVersion` names a development build; confirm with `git diff` that it only removes components.

### Dependabot updates

Dependabot cannot run the script, so its Gradle pull requests fail verification whenever they add artifacts. Minor
and patch updates of the main build arrive as one grouped pull request each week; major updates arrive separately.
For each one:

1. Run `./scripts/fix_dependabot_pr.sh <pull-request-number>` (it needs `gh` and `jq`) with `GRADLE_USER_HOME` set to
   a new, empty directory, because a warm cache can skip parent POMs that CI then rejects. It checks the branch out
   into a temporary worktree, runs `update_verification_metadata.sh` under every JDK in `RDG_METADATA_JDKS` (a JDK 21
   and a JDK 25 directory, colon-separated: CI's cold Java 25 job resolves entries that a Java 21 run can miss),
   commits the metadata, and prints the added components. The worktree has no sibling core checkout, so a core
   development build comes from Maven local or GitHub unless `RDG_CORE_DIR` names one.
2. Review the diff with the checklist above. Check a new Gradle wrapper against the checksums Gradle publishes, and a
   new GitHub Action commit against its release tag.
3. Run `./scripts/pre_commit_check.sh` in the kept worktree, and add a `CHANGELOG.md` entry when the updated library
   reaches users through a published module's POM.
4. Push with the command the script prints, or pass `--push`. Dependabot stops rebasing a branch that carries manual
   commits; comment `@dependabot rebase` if the base moves.

Several Dependabot pull requests can land together: merge their branches into one new branch from `main`, run the
script there under a JDK 21 and a JDK 25 with an empty `GRADLE_USER_HOME` each, follow steps 2 and 3, and merge with
a merge commit, so each Dependabot pull request closes as merged. The examples get separate pull requests, Gradle for
`examples/kotlin-gradle` and `examples/kotlin-android` and Maven for `examples/kotlin-maven` and
`examples/kotlin-maven-integrations`, which ignore `io.github.frikit` modules and need no metadata. Core and the java
modules move by hand, as [moving the pinned core](#moving-the-pinned-core) describes.

Checksums give integrity once this baseline is reviewed; they do not prove publisher identity.

## Dependency locking

Dependency locking is not enabled: direct versions are exact and non-reproducible selectors fail, but the resolved
transitive graph has no committed lock state. Re-evaluate locking if the same source selects different transitive
versions or a dependency needs a version range.
