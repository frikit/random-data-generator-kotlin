# Dependency reproducibility

The build pins direct dependency versions and rejects non-reproducible selectors. Gradle wrapper distributions are
checksum-verified and GitHub Actions are SHA-pinned. `gradle/verification-metadata.xml` holds reviewed SHA-256
checksums for every resolved external artifact, with one exception: the development builds of
random-data-generator-core, which are built locally from a pinned commit.

## Repository policy

Dependencies come from Maven Central. While `coreVersion` in `gradle.properties` is a development version (it
contains `-dev.`), `settings.gradle.kts` takes `io.github.frikit:random-data-generator-core`, and only that module,
from Maven local (`exclusiveContent`). `RepositoriesMode.FAIL_ON_PROJECT_REPOS` stops a project or plugin from adding
another repository. Plugins come from the Gradle Plugin Portal and Maven Central, and `buildSrc` declares Maven
Central explicitly.

Every configuration calls Gradle's `failOnNonReproducibleResolution()`, so dynamic selectors such as `1.+`, version
ranges and changing modules fail. The core development version is a fixed version named after its commit, not a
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

`coreRevision` is the full SHA of a commit on core's `main`, and `coreVersion` is `0.1.0-dev.` followed by its
first 12 characters. `scripts/install_core.sh` builds that commit with core's own build and verification metadata,
from the sibling checkout `../random-data-generator-core` (or `RDG_CORE_DIR`) when it has the commit and from GitHub
otherwise, and installs it to Maven local with a marker that holds the commit and the jar's SHA-256.
`settings.gradle.kts` refuses any other core jar. The one trust entry in the verification metadata matches every
such development version, so the core jar needs no checksum; its dependencies are verified as usual.

The examples that use the java modules need the same core as those modules, so the pins move in order: core first,
then random-data-generator-java, then this repository. To move the core pin, in one pull request:

1. Land the core change on core's `main` on GitHub first, and the matching java pin on java's `main`, as below. With
   a sibling checkout the scripts check the sibling's own `main`, but CI clones GitHub, so an unpushed commit passes
   locally and fails in CI.
2. Set `coreRevision` and `coreVersion` together; the gate, the script and the build refuse a pair that does not
   match.
3. Set the same core version as the default of `rdgCoreVersion` in `examples/kotlin-gradle/build.gradle.kts` and
   `examples/kotlin-android/build.gradle.kts`, and of `rdg.core.version` in `examples/kotlin-maven/pom.xml` and
   `examples/kotlin-maven-integrations/pom.xml`; `verify_documentation_facts.sh` checks all four.
4. Move the java pin to a java commit that pins the same core, as the next section describes.
5. Run `./scripts/install_core.sh`. If the new core adds or updates a runtime dependency, record its checksums as
   below.
6. Run the full gate and `./scripts/verify_examples_local.sh`, and read each failure as
   [testing](testing.md#tests-and-the-pinned-core) describes.
7. Add a `CHANGELOG.md` entry when users can notice the new core.

When core is on Maven Central, `coreVersion` becomes that release: the build takes core from Maven Central, and
`install_core.sh` does nothing. The trust entry then goes and the core jar gets checksums; the
[release runbook](../release-runbook.md) makes this a step of the first release.

## Moving the pinned java modules

`javaRevision` is the full SHA of a commit on the `main` of random-data-generator-java, and `javaVersion` is
`0.1.0-dev.` followed by its first 12 characters. Only `examples/kotlin-maven-integrations` and
`examples/kotlin-android` use the java modules; no Gradle build of this repository resolves them, so they have no
trust entry and no checksums here. `scripts/install_java.sh`, which `scripts/verify_examples_local.sh` runs, clones
that commit from the sibling checkout `../random-data-generator-java` (or `RDG_JAVA_DIR`) or from GitHub, refuses it
when it pins another `coreRevision` than this repository, builds its `jackson`, `junit` and `spring-boot-starter`
modules with java's own build, and installs them to Maven local with a marker that holds the commit and each jar's
SHA-256. It installs again when a marker does not match, or with `RDG_JAVA_REINSTALL=1`.

To move the pin, set `javaRevision` and `javaVersion` together, set the same version as the default of
`rdgJavaVersion` in `examples/kotlin-android/build.gradle.kts` and of `rdg.java.version` in
`examples/kotlin-maven-integrations/pom.xml`, and run `./scripts/verify_examples_local.sh`. When the java modules are
on Maven Central, `javaVersion` becomes that release and `install_java.sh` does nothing.

## Updating verification metadata

When a reviewed dependency update adds artifacts, regenerate the SHA-256 metadata:

```bash
JAVA_HOME=<JDK 21+> ./scripts/update_verification_metadata.sh
```

The script installs the pinned core, then runs each task graph that CI, the release workflow and the gate use with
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
2. Every new artifact has a SHA-256 checksum, and the core entry is still the only trusted-artifact exception.
3. Direct dependency and plugin versions match their official release pages or Maven Central metadata.
4. `./scripts/pre_commit_check.sh` passes in strict mode.

Gradle keeps entries that are no longer used. To prune them, move the file out of the repository and run the script,
which bootstraps a new file with the core trust entry; confirm with `git diff` that it only removes components.

### Dependabot updates

Dependabot cannot run the script, so its Gradle pull requests fail verification whenever they add artifacts. Minor
and patch updates of the main build arrive as one grouped pull request each week; major updates arrive separately.
For each one:

1. Run `./scripts/fix_dependabot_pr.sh <pull-request-number>` (it needs `gh` and `jq`) with `GRADLE_USER_HOME` set to
   a new, empty directory, because a warm cache can skip parent POMs that CI then rejects. It checks the branch out
   into a temporary worktree, runs `update_verification_metadata.sh` under every JDK in `RDG_METADATA_JDKS` (a JDK 21
   and a JDK 25 directory, colon-separated: CI's cold Java 25 job resolves entries that a Java 21 run can miss),
   commits the metadata, and prints the added components. The worktree has no sibling core checkout, so core comes
   from Maven local or GitHub unless `RDG_CORE_DIR` names one.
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
modules move by hand, as above.

Checksums give integrity once this baseline is reviewed; they do not prove publisher identity.

## Dependency locking

Dependency locking is not enabled: direct versions are exact and non-reproducible selectors fail, but the resolved
transitive graph has no committed lock state. Re-evaluate locking if the same source selects different transitive
versions or a dependency needs a version range.
