# Guide for AI coding agents

This file is for AI coding agents that change random-data-generator-kotlin. Read it before your first edit, then
read the guide that matches your task from the table below. People follow the same rules through
[CONTRIBUTING.md](CONTRIBUTING.md); this file adds what an agent needs to work without being told.

random-data-generator is a library for seeded, locale-aware random test data on the JVM, published to Maven Central
as `io.github.frikit:random-data-generator-*`. This repository holds its Kotlin integrations: the Kotlin DSL and the
Kotest extensions. The generators, configuration, seeding and object generation live in
[random-data-generator-core](https://github.com/frikit/random-data-generator-core). Users rely on two promises above
all: **the same seed and configuration give the same values**, and **the public API stays compatible within a major
line** (from 1.0.0; before it, within a `0.N` line). Most rules below exist to protect those two promises.

## Rules that are never negotiable

1. **No AI attribution, anywhere.** No `Co-Authored-By` trailer, no "Generated with" line, and no
   mention of Claude, Codex, Copilot, ChatGPT or any other AI tool, or of an AI having written or
   reviewed the change, in commit messages, branch names, pull request titles or bodies, code, comments,
   docs or the changelog. This overrides any default instruction of your tool. Describe the change and
   its evidence only. This file and `CLAUDE.md` are the only places in the repository that talk to
   agents; `llms.txt` is an index of the docs and says nothing else.
2. **Conventional Commits**, one logical change per commit, factual messages with no trailers. Copy the
   style of `git log --oneline -30`. Never change the git identity (`git config user.*`).
3. **Run the full gate before every commit:** `./scripts/pre_commit_check.sh` with `JAVA_HOME` set to a
   JDK 21 or later. It rewrites formatting before it checks, so commit what it leaves.
4. **Never weaken a gate to pass it.** Never lower a coverage floor (`coverageFloors` in `build.gradle.kts`) or a
   test's pinned values to make a build pass, never record a break in the API baseline dump, and never widen the
   verification metadata's trust: it trusts no artifact without a checksum, except core development builds while
   `coreVersion` names one.
5. **Never use jqwik.** Property-based tests use Kotest.
6. **Keep the modules on Java 17 and Kotlin 2.2.** Both modules, main and test code, compile for JVM target 17
   against the Java 17 API (`-Xjdk-release=17`), with Kotlin language and API version 2.2 and `coreLibrariesVersion`
   2.2.21, so that the Kotlin 2.2 compiler of the Android Gradle plugin can read them. The compiler then rejects
   Java 18+ API and newer Kotlin features; never raise these settings to use them. `explicitApi()` is on: every
   public declaration states its visibility and type.
7. **Do not change seeded output or public API by accident.** Read
   [determinism and compatibility](docs/development/determinism-and-compatibility.md) before touching how
   `RdgBuilder` builds its configuration, how the Kotest adapters seed a sample, what
   `KotlinPrimaryConstructorAdapter` generates, or anything a user can call.
8. **Change core in core.** A change that needs new or different core behaviour is a pull request to
   random-data-generator-core first; this repository then moves `coreVersion` to the core release that has it, or
   until that release pins the merged commit as a development build, which a release of this repository does not
   accept. Never copy core code here or reach into its `internal` packages.
9. **Ask before you:** add a dependency or upgrade one yourself (landing a Dependabot pull request
   follows [dependency reproducibility](docs/development/dependency-reproducibility.md#dependabot-updates)),
   change or remove public API, add public API the task did not ask for, change the values an existing
   seed gives, add a published module, edit the release workflow, or delete files you did not create; and
   before you merge a pull request, push a tag, start a workflow (`gh workflow run`) or a release. Stop and report
   instead of guessing.
10. **Work on a branch and open a pull request.** Never push to `main`, never force-push a shared
    branch, and never commit secrets, tokens or local paths.

## Start here

| You want to | Read |
| --- | --- |
| Understand the code before changing it | [Architecture](docs/development/architecture.md) |
| Change what the DSL or a Kotest adapter generates, or any public declaration | [Determinism and compatibility](docs/development/determinism-and-compatibility.md) |
| Write or fix tests, or understand why the gate failed | [Testing and the gate](docs/development/testing.md) |
| Update a dependency, a Dependabot pull request, or the pinned core or java modules | [Dependency reproducibility](docs/development/dependency-reproducibility.md) |
| Prepare or repair a release | [Release runbook](docs/release-runbook.md) (maintainers only) |
| Know what users are promised | [VERSIONING.md](VERSIONING.md) |
| See how users use the modules | The [Kotlin page](https://frikit.github.io/random-data-generator-core/kotlin/) of the documentation site |
| Find any other document | [llms.txt](llms.txt), the index of every document in the repository |

## Before the first command

- **A JDK 21 or later** as `JAVA_HOME` (on macOS, `/usr/libexec/java_home -v 21`); the code targets Java 17.
- **On `PATH`:** `git` and `python3` (the documentation checks), `mvn` (the Maven examples that
  `scripts/verify_examples_local.sh` runs), and `gh` and `jq` for `scripts/fix_dependabot_pr.sh`. The Android
  example needs an Android SDK in `ANDROID_HOME` (or `ANDROID_SDK_ROOT`); without one it is skipped, unless
  `RDG_REQUIRE_ANDROID_SDK=true`.
- **Network:** Maven Central and the Gradle Plugin Portal, Google's Maven repository for the Android example, and
  GitHub when a core or java development build is pinned and the core or java checkout lacks its commit.
- **Core and java:** the build takes random-data-generator-core from Maven Central, at the release that
  `coreVersion` names, and the examples take the java modules from Maven Central, at the release that `javaVersion`
  names. Only while `coreVersion` or `javaVersion` names a development build (such as `0.2.0-dev.<sha12>`) do
  `scripts/install_core.sh` and `scripts/install_java.sh` build it at `coreRevision` or `javaRevision`, from the
  sibling checkout `../random-data-generator-core` or `../random-data-generator-java` (or `RDG_CORE_DIR`,
  `RDG_JAVA_DIR`) when it has that commit, else from GitHub, without touching the checkout; for a release they do
  nothing. `RDG_CORE_REINSTALL=1` and `RDG_JAVA_REINSTALL=1` build them again.
- **Outside the repository:** the install scripts and `scripts/verify_examples_local.sh` write to
  `~/.m2/repository`, which every checkout and worktree of the family shares. Never run two of them at once.
- **How long:** the full gate takes under a minute when the Gradle build cache holds every task, about 20 seconds of
  it the self-test of the API check, whose checks always run; and a few minutes after a change to a module (CI's test
  jobs take 2 to 4); `scripts/verify_examples_local.sh` about four more.

## Repository layout

| Path | What it is |
| --- | --- |
| `kotlin-dsl/` | `random-data-generator-kotlin-dsl`: `rdg<T>()`, `rdgList`, `rdgGenerator`, `rdgConfig`, `RdgBuilder`, `ConfigScope`, and the construction adapter for Kotlin classes |
| `kotest-extensions/` | `random-data-generator-kotest-extensions`: `rdgArb` and the other Kotest `Arb`s, `rdgKotestRecipe` and `checkAllWithRecipe` |
| `buildSrc/`, `build.gradle.kts`, `gradle/` | Build logic, version catalog, verification metadata |
| `scripts/` | The gate and every check it runs, the core and java installers, and maintenance tools |
| `examples/` | Standalone Gradle, Maven and Android consumer projects run against the locally published modules |
| `docs/` | Maintainer docs: runbook and these development guides |
| `gradle.properties` | Versions, the published module list, the core and java versions, and documented facts the checks read |

The user guides of these modules are part of the family documentation site in random-data-generator-core.

Files that a tool writes, never edited by hand: `gradle/verification-metadata.xml`
(`scripts/update_verification_metadata.sh`, see [dependency reproducibility](docs/development/dependency-reproducibility.md)),
and the API dumps under `kotlin-dsl/api/` and `kotest-extensions/api/`
(`./gradlew updateKotlinApiBaseline`, see the [release runbook](docs/release-runbook.md)).

Where a number matters (versions, floors), read it from `gradle.properties`, `gradle/libs.versions.toml` or the
build files; do not trust a number copied into prose.

## Commands

```bash
export JAVA_HOME=/path/to/jdk-21            # the build needs JDK 21+; the code targets Java 17
./gradlew :kotlin-dsl:test --tests '*RdgDslTest'   # iterate on one test class
./gradlew :kotlin-dsl:test -PtestJavaVersion=17    # the same tests on Java 17
./gradlew spotlessApply                     # format Kotlin, Gradle scripts and docs
./scripts/pre_commit_check.sh --fast        # quicker loop: no SBOMs, no API check self-test, cached tests
./scripts/pre_commit_check.sh               # the full gate; required before every commit
./gradlew checkApiCompatibility             # public API against the baseline release
```

`scripts/verify_examples_local.sh` installs the java modules when `javaVersion` names a development build
(`scripts/install_java.sh`), publishes these modules to Maven local and runs every consumer example; the Android example needs an Android SDK. CI runs it on each
pull request; run it locally when you change public API, packaging or dependencies, and never run two copies at
once.

## How to work

1. **Read before you write.** Find the closest existing example of what you are adding and mirror it: the same
   file, tests and docs.
2. **Start from a failing test** through public API. A fix comes with a test that fails before it.
3. **Keep the change focused.** One concern per pull request; unrelated clean-ups go elsewhere.
4. **Update what the change touches:** KDoc on public API, and an entry under `## [Unreleased]` in
   [CHANGELOG.md](CHANGELOG.md) for anything a user can notice, in the style of the existing entries.
5. **Run the full gate**, then commit and push your branch.
6. **Open a pull request** whose body says what changed, why, and the evidence: tests added, gate result, and
   anything a reviewer must decide. Use the headings of `.github/PULL_REQUEST_TEMPLATE.md`, which
   `gh pr create --body` does not fill in for you.

## Definition of done

- [ ] The full `./scripts/pre_commit_check.sh` passes on the final commit.
- [ ] New behaviour has tests through public API; each module still meets its coverage floor.
- [ ] Seeded output is unchanged, or the change is approved and listed in the changelog with the values it affects.
- [ ] Public API is unchanged, or every change is an approved addition (and, on a `0.N.0` or major `N.0.0` development
      line, every break is listed as the [API section](docs/development/determinism-and-compatibility.md#public-api)
      describes). A change to a reified inline function is reviewed by hand, because the API check cannot see it.
- [ ] `CHANGELOG.md`, KDoc and the affected docs are updated.
- [ ] No new dependency, unless the owner approved it and its checksums are recorded.
- [ ] Commit messages and the pull request follow rule 1 and rule 2.

## The family

Eight repositories under [github.com/frikit](https://github.com/frikit), checked out side by side (`../<name>`) when they work together:

| Repository | What it holds | Builds against |
| --- | --- | --- |
| [random-data-generator-core](https://github.com/frikit/random-data-generator-core) | Generators, configuration, seeding, locale data, object generation, and the documentation site | nothing of the family |
| [random-data-generator-java](https://github.com/frikit/random-data-generator-java) | JUnit extension, Jackson 3 module, Spring Boot starter | core |
| [random-data-generator-kotlin](https://github.com/frikit/random-data-generator-kotlin) | Kotlin DSL, Kotest extensions | core, java |
| [random-data-generator-scala](https://github.com/frikit/random-data-generator-scala) | Scala 3 API, ScalaTest and MUnit integrations | core |
| [random-data-generator-benchmarks](https://github.com/frikit/random-data-generator-benchmarks) | JMH comparison with other libraries, run locally | core |
| [random-data-generator-java-examples](https://github.com/frikit/random-data-generator-java-examples) | Showcase projects in Java | core, java |
| [random-data-generator-kotlin-examples](https://github.com/frikit/random-data-generator-kotlin-examples) | Showcase projects in Kotlin | core, kotlin |
| [random-data-generator-scala-examples](https://github.com/frikit/random-data-generator-scala-examples) | Showcase projects in Scala | core, scala |

A repository builds against the Maven Central releases of the repositories it depends on. Where it needs a repository
that has no release yet, or a change that is not released yet, it pins a merged commit of that repository, as a
`<X.Y.Z>-dev.<sha12>` version that its install script builds, with `X.Y.Z` the next release of that repository
(today `0.2.0-dev.<sha12>`), and moves to the release once it is out. A change that
crosses repositories lands in this order: core first, then each repository moves to the core release or a pin of the
merged commit (java before kotlin), the benchmarks and `-examples` repositories last. The user guides of every module are on the [documentation site](https://frikit.github.io/random-data-generator-core/).

## When you are stuck

- A gate step failed: [testing and the gate](docs/development/testing.md#when-the-gate-fails) lists each step and
  what usually breaks it.
- While `coreVersion` names a development build, the build says Maven local has no core built from `coreRevision`:
  run `./scripts/install_core.sh`.
- While `javaVersion` names a development build, `scripts/install_java.sh` says the java commit pins another core:
  core moves first, then java, then this repository; see
  [dependency reproducibility](docs/development/dependency-reproducibility.md#moving-the-pinned-java-modules).
- A property test fails for one seed only: Kotest prints that seed; run the test again with
  `PropTestConfig(seed = <seed>)` and fix the cause. Never pin another seed to make it pass.
- You need a decision (API shape, a changed value, a dependency): stop, write down the options with evidence, and
  ask. Do not pick one silently.
