# Testing and the gate

How these modules are tested, what `scripts/pre_commit_check.sh` runs, and what to do when a step fails. The rules
are in [CONTRIBUTING.md](../../CONTRIBUTING.md#code-quality-gates); the build files are the source of truth for their
values.

## Test sets

| Where | Framework | Runs | Purpose |
| --- | --- | --- | --- |
| `kotlin-dsl/src/test/kotlin` | Kotest `DescribeSpec`, and JUnit Jupiter for a few classes | `:kotlin-dsl:test` | The builders, rules and exclusions, `ConfigScope`, and the construction of data classes, value classes, sealed types and objects. |
| `kotest-extensions/src/test/kotlin` | Kotest `DescribeSpec` and Kotest property tests | `:kotest-extensions:test` | The `Arb`s, their edge cases and shrinking, replay from a Kotest seed and from the recipe, and the failure recipe. |
| `examples/` | each project's own | `scripts/verify_examples_local.sh` | Standalone Gradle, Maven and Android consumer builds against the modules published to Maven local. |

Both test tasks run the Kotest and the JUnit Jupiter engines. Kotest specs assert with `kotest-assertions-core`;
JUnit Jupiter classes, such as `KotlinConstructorContractTest`, with Jupiter's own `Assertions`. Property tests use
Kotest's `checkAll` with a pinned `PropTestConfig` seed, as `RegexGeneratorPropertyTest` does. **jqwik is
forbidden.** Test classes end in `Test`, and a class whose tests state a contract says so in its KDoc.

## Which Java the tests run on

The modules run on Java 17 or later, and their tests run on the JDK 21 toolchain unless `-PtestJavaVersion=<version>`
names another Java, which Gradle must find as a toolchain. Each test task logs the Java it runs on. CI runs the tests
on Java 17, 21 and 25 this way. With `-PtestJavaVersion`, a failing test prints its expected and actual values in
full, so a failure on one Java only shows in the log.

## Coverage

- Each published module has a JaCoCo line and branch floor (`coverageFloors` in the root `build.gradle.kts`, carried
  over from kRandom 4.1.0). Raise a floor when you add tests; never lower one without a changelog entry. Reach a
  floor with tests through behaviour, not by excluding code.
- `jacocoTestCoverageVerification` fails when a module's tests left no execution data, so a floor cannot pass by
  running nothing.
- There is no 100% gate and no mutation testing here; both belong to core.

## Tests and the pinned core

Every test runs against the core release that `coreVersion` (`gradle.properties`) names, from Maven Central. While
`coreVersion` names a development build, it is core at `coreRevision`, which `scripts/install_core.sh` installs to
Maven local; the gate and CI run the script first. After you move core, as
[moving the pinned core](dependency-reproducibility.md#moving-the-pinned-core) describes, run the full gate and read
each failure against core's changelog:

- A test that compares the DSL with core, such as `RdgDslTest`, should still pass, since both sides move together.
  When it fails, the DSL's configuration and core's no longer agree; find out which side changed.
- A test that asserts a core message, such as the failures in `KotlinValueClassTest` and `KotlinSealedTypeTest`,
  fails when core rewords it. Follow core's text when core changed it on purpose.
- A test that no longer compiles points at a core API change, which core's changelog names. A `ConfigScope`
  function for a setting that core removed goes too, with a changelog entry.

## Test patterns to reuse

| Pattern | Example | Use it when |
| --- | --- | --- |
| Pinned literal values | `SeededValuesPinTest`, `SeededSamplesPinTest` | You touch how a seed, a sample seed or a construction is decided: the values a seed gives must stay as they are. |
| Equivalence with core | `RdgDslTest` | You touch `RdgBuilder` or `ConfigScope`: the DSL must give what core gives for the same configuration. |
| Clock and base configuration | `ClockAndBaseConfigTest` | You touch `ConfigScope.clock`, `RdgBuilder.config(base)` or `rdgConfig(base)`: a seed and a fixed clock give the same values in any time zone. |
| One rule, other values unchanged | `IndependentStreamsDslTest` | You touch how rules or exclusions reach core. |
| Root types | `RootTypeTest` | You touch the reified entry points or what a generic root, or one that is not a class with properties, does. |
| Construction contract | `KotlinConstructorContractTest`, `KotlinImmutableObjectGenerationTest`, `DataClassExclusionTest` | You touch which parameters the adapter generates, keeps at their default or leaves `null`. |
| Value classes and sealed types | `KotlinValueClassTest`, `KotlinSealedTypeTest` | You touch boxing, type arguments, or the choice of a subclass. |
| Annotations through the adapter | `KotlinCoreAnnotationTest` | You touch where the adapter reads a parameter's annotations. |
| Nullness of core's API from Kotlin | `NullableCompositionKotlinTest` | You rely on a core API that passes `null` through; the class compiles only while core's JSpecify annotations allow it. |
| Rule targets | `DslRuleScopeTest` | You touch how a rule or exclusion name is resolved. |
| Rule values | `RuleTypingTest`, `RuleRandomSourceTest` | You touch a rule's signature, the check of its value, or `RuleScope`. |
| Java types from Kotlin types | `KotlinJavaTypesTest` | You touch `KotlinJavaTypes`. |
| Generation report | `KotlinGenerationReportTest` | You touch what the report sees from the DSL. |
| Replay | `RdgArbReplayTest`, `ClockSnapshotArbTest` | You touch how a sample is seeded, the recipe, or `checkAllWithRecipe`. |
| Property context and failures of `checkAllWithRecipe` | `CheckAllWithRecipeTest` | You touch its signature, what it rethrows, or what it reports without a recipe. |
| Configurations the `Arb`s sample | `SampleConfigurationTest` | You touch which configurations `rdgArb` and `rdgReplayObjectArb` accept, or when they reject one. |
| Ranges, edge cases and shrinking | `RdgShrinkingArbTest` | You touch `rdgIntArb`, `rdgLongArb`, `rdgDoubleArb` or `rdgPickArb`. |
| Property test of a core contract | `RegexGeneratorPropertyTest` | You check a generator's contract over many seeds with Kotest. |

## The gate

`./scripts/pre_commit_check.sh` needs `JAVA_HOME` set to a JDK 21 or later. In order, it:

1. checks the JDK (`scripts/require_java21.sh`);
2. installs core at `coreRevision` (`scripts/install_core.sh`) while `coreVersion` names a development build; the
   script does nothing for a release, or when Maven local already holds the build;
3. **rewrites** formatting with `spotlessApply` and `spotlessMarkdownApply`, then checks both;
4. checks Markdown links (`verify_markdown_links.sh`), documentation facts (`verify_documentation_facts.sh`) and
   pinned build inputs (`verify_build_input_pins.sh`);
5. compiles main and test code, then checks module boundaries (`verify_module_boundaries.sh`);
6. runs the public API check (`checkApiCompatibility`) against the committed baseline dumps, or skips it while
   `apiBaselineVersion` is empty, and then checks the check itself against a baseline dump it records for the run
   (`verify_api_compatibility_check.sh`);
7. generates and validates the release SBOMs (`verifyReleaseSboms`);
8. runs every test, forced to rerun;
9. verifies the coverage floors, prints the coverage table, and only then fails if a module is under its floor.

`--fast` skips the SBOMs and the self-test of the API check, and reuses up-to-date test results. It still installs a
core development build if `coreVersion` names one, and rewrites formatting. Use it while iterating; run the full gate
before every commit. The gate builds no API documentation, and it does not run the examples or install a java
development build; `scripts/verify_examples_local.sh` does both.

CI (`.github/workflows/continuous-integration-workflow.yml`) runs the same checks split into jobs: the build with the
tests and coverage on Java 17, 21 and 25 (the Java 25 job starts without a Gradle cache), the API check with
its self-test, and the consumer examples. Each job runs `scripts/install_core.sh`, which builds a core development
build from a clone of GitHub when `coreVersion` names one. The examples job sets
`RDG_REQUIRE_ANDROID_SDK` and `RDG_REQUIRE_JAVA17`, so the Android example runs, also with Gradle on Java 17, instead
of being skipped.

## When the gate fails

| Step | Usual cause | Fix |
| --- | --- | --- |
| JDK check | `JAVA_HOME` is not JDK 21+ | Point `JAVA_HOME` at a JDK 21 or later. |
| Core install (development build only) | `coreVersion` is not `<X.Y.Z>-dev.` (for example `0.2.0-dev.`) plus the first 12 characters of `coreRevision`, the commit is not on core's `main`, or core's own build failed | Fix the two properties together; push the core commit to core's `main` first. |
| Gradle stops: Maven local has no core built from `coreRevision` (development build only) | The core jar is missing or was installed some other way | Run `./scripts/install_core.sh`; `RDG_CORE_REINSTALL=1` rebuilds it. |
| Formatting | Unformatted code or docs | The gate already rewrote it; review and commit the result. |
| Markdown links | A relative link to a file that does not exist | Fix the path. Anchors are not checked, so check them by eye. |
| Documentation facts | A fact in `gradle.properties` (versions, modules, the core and java versions) no longer matches the docs or the examples' defaults, or a development guide names a path or test class that does not exist | Update the fact and every file the script names together. Read the script's message; it names the file. |
| Build input pins | A plugin or action without a pinned version or checksum | Pin it; see [dependency reproducibility](dependency-reproducibility.md). |
| Dependency verification | A new artifact has no checksum in `gradle/verification-metadata.xml` | Run `scripts/update_verification_metadata.sh` and review the diff. |
| Compilation | Java 18+ API, a Kotlin feature or standard library API newer than 2.2, a public declaration without an explicit visibility or type, or a core API that changed with the new core | Use Java 17 API and Kotlin 2.2; state the visibility and type; follow core's changelog. |
| Module boundaries | A package in two published jars, or in a jar and core | Keep each package in one module. |
| API check | A removed or changed public declaration | Restore it, or follow [removing or changing API](determinism-and-compatibility.md#removing-or-changing-api). |
| Self-test of the API check | A change to the check in `build.gradle.kts` that alters what it prints or accepts | Read the `FAIL:` line and the Gradle output below it; keep the script's expected messages and the check in step, as the [release runbook](../release-runbook.md#public-api-compatibility) describes. |
| Tests | A behaviour change, or a value that moved | A moved value is a finding: see [determinism](determinism-and-compatibility.md). |
| Coverage | A module under its line or branch floor | Test the new code through behaviour; remove code that no input can reach. |
| Examples: java install (development build only) | `javaVersion` does not match `javaRevision`, the commit is not on java's `main`, or it pins another core than this repository | Move core first, then java, then this repository. |
| Examples: Android | No Android SDK, or no JDK 17 that Gradle detects, while `RDG_REQUIRE_ANDROID_SDK` or `RDG_REQUIRE_JAVA17` is `true` | Set `ANDROID_HOME` to an SDK with platform 36, and install a JDK 17. |
