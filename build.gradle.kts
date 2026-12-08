plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.cyclonedx)
    alias(libs.plugins.nmcp.aggregation)
}

allprojects {
    group = "io.github.frikit"
    version =
        (findProperty("releaseVersion") as String?) ?: rootProject.providers.gradleProperty("developmentVersion").get()

    configurations.configureEach {
        resolutionStrategy.failOnNonReproducibleResolution()
    }
}

apply(plugin = "com.diffplug.spotless")

configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    // Sources outside the Gradle subprojects (the standalone consumer examples) follow the same formatter and
    // license header as the modules; see `subprojects` below.
    kotlin {
        target("examples/**/src/**/*.kt")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
        licenseHeaderFile(file("LICENSE_HEADER"))
    }
    kotlinGradle {
        target("*.gradle.kts", "buildSrc/**/*.gradle.kts", "examples/**/*.gradle.kts")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
    format("markdown") {
        target("README.md", "docs/**/*.md", "examples/**/*.md")
        // Remove trailing whitespace
        trimTrailingWhitespace()
        // Ensure files end with newline
        endWithNewline()
        // Normalize line endings
        lineEndings = com.diffplug.spotless.LineEnding.UNIX
    }
}

// Modules published to Maven Central, read from `publishedModules` in gradle.properties so the build,
// scripts, and documentation checks share one list. Their POM, sources/javadoc jars, manifest,
// and signing setup live in buildSrc/src/main/kotlin/rdg-publishing-conventions.gradle.kts.
val publishedModules =
    providers
        .gradleProperty("publishedModules")
        .get()
        .split(',')
        .map(String::trim)
        .filter(String::isNotEmpty)
        .toSet()
val jarModules = publishedModules

val releaseComponentGroup = group.toString()
val releaseModuleVersions =
    publishedModules.associateWith { moduleName ->
        project(":$moduleName").version.toString()
    }
val releaseSbomDirectory = layout.buildDirectory.dir("reports/sbom")

dependencies {
    publishedModules.forEach { moduleName ->
        add("nmcpAggregation", project(":$moduleName"))
    }
}

nmcpAggregation {
    centralPortal {
        username.set(providers.environmentVariable("CENTRAL_PORTAL_USERNAME").orElse(""))
        password.set(providers.environmentVariable("CENTRAL_PORTAL_PASSWORD").orElse(""))
        // USER_MANAGED: upload appears in the Central Portal UI for manual "Publish".
        publishingType.set(providers.environmentVariable("CENTRAL_PORTAL_PUBLISHING_TYPE").orElse("USER_MANAGED"))
    }
}

tasks.named<org.cyclonedx.gradle.CyclonedxDirectTask>("cyclonedxDirectBom") {
    enabled = false
}

subprojects {
    tasks.withType<org.cyclonedx.gradle.CyclonedxDirectTask>().configureEach {
        enabled = project.name in publishedModules
        if (enabled) {
            includeConfigs.set(listOf("runtimeClasspath"))
            skipConfigs.set(listOf(".*test.*", ".*Test.*"))
            includeBuildEnvironment.set(false)
            includeMetadataResolution.set(true)
            componentGroup.set(project.group.toString())
            componentName.set("random-data-generator-${project.name}")
            componentVersion.set(project.version.toString())
            jsonOutput.set(
                rootProject.layout.buildDirectory.file("reports/sbom/random-data-generator-${project.name}.cdx.json"),
            )
            xmlOutput.set(
                rootProject.layout.buildDirectory.file("reports/sbom/random-data-generator-${project.name}.cdx.xml"),
            )
        }
    }
}

val releaseSbomTasks =
    publishedModules.map { moduleName ->
        project(":$moduleName").tasks.named("cyclonedxDirectBom")
    }

tasks.register("generateReleaseSboms") {
    group = "distribution"
    description = "Generates CycloneDX JSON/XML SBOMs for every published module."
    dependsOn(releaseSbomTasks)
}

tasks.register("verifyReleaseSboms") {
    group = "verification"
    description = "Generates and validates the CycloneDX SBOMs attached to a release."
    dependsOn("generateReleaseSboms")
    inputs.files(
        publishedModules.flatMap { moduleName ->
            listOf(
                layout.buildDirectory.file("reports/sbom/random-data-generator-$moduleName.cdx.json"),
                layout.buildDirectory.file("reports/sbom/random-data-generator-$moduleName.cdx.xml"),
            )
        },
    )

    doLast {
        val xmlFactory =
            javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
        val xpath =
            javax.xml.xpath.XPathFactory
                .newInstance()
                .newXPath()

        publishedModules.forEach { moduleName ->
            val expectedName = "random-data-generator-$moduleName"
            val expectedVersion = releaseModuleVersions.getValue(moduleName)
            val jsonFile = releaseSbomDirectory.get().file("$expectedName.cdx.json").asFile
            val xmlFile = releaseSbomDirectory.get().file("$expectedName.cdx.xml").asFile

            check(jsonFile.isFile && jsonFile.length() > 0) { "Missing release SBOM: $jsonFile" }
            check(xmlFile.isFile && xmlFile.length() > 0) { "Missing release SBOM: $xmlFile" }

            @Suppress("UNCHECKED_CAST")
            val json = groovy.json.JsonSlurper().parse(jsonFile) as Map<String, Any?>
            check(json["bomFormat"] == "CycloneDX") { "$jsonFile is not a CycloneDX document" }
            check(json["specVersion"] == "1.6") { "$jsonFile must use CycloneDX 1.6" }
            @Suppress("UNCHECKED_CAST")
            val jsonMetadata = json["metadata"] as Map<String, Any?>

            @Suppress("UNCHECKED_CAST")
            val jsonComponent = jsonMetadata["component"] as Map<String, Any?>
            check(jsonComponent["group"] == releaseComponentGroup) { "$jsonFile has the wrong component group" }
            check(jsonComponent["name"] == expectedName) { "$jsonFile has the wrong component name" }
            check(jsonComponent["version"] == expectedVersion) { "$jsonFile has the wrong component version" }
            val componentNames =
                (json["components"] as? List<*>)
                    .orEmpty()
                    .mapNotNull { component -> (component as? Map<*, *>)?.get("name") as? String }
            check("logback-classic" !in componentNames) { "$jsonFile contains the test-only logging backend" }

            val xml = xmlFactory.newDocumentBuilder().parse(xmlFile)
            check(xml.documentElement.localName == "bom") { "$xmlFile is not a CycloneDX document" }
            check(xml.documentElement.namespaceURI == "http://cyclonedx.org/schema/bom/1.6") {
                "$xmlFile must use CycloneDX 1.6"
            }

            fun xmlComponentValue(name: String): String =
                xpath.evaluate(
                    "/*[local-name()='bom']/*[local-name()='metadata']/*[local-name()='component']/*[local-name()='$name']/text()",
                    xml,
                )
            check(xmlComponentValue("group") == releaseComponentGroup) { "$xmlFile has the wrong component group" }
            check(xmlComponentValue("name") == expectedName) { "$xmlFile has the wrong component name" }
            check(xmlComponentValue("version") == expectedVersion) { "$xmlFile has the wrong component version" }
        }
    }
}

// Public API compatibility (VERSIONING.md, docs/release-runbook.md): every published jar keeps the
// public API of the apiBaselineVersion release. Additions pass; a removal or an incompatible change
// fails `checkApiCompatibility`, which `check` runs. The Kotlin Gradle plugin dumps the ABI of the current code,
// leaving out `internal` declarations that are public in bytecode, and every declaration of the baseline dump
// committed as <module>/api/<module>-<apiBaselineVersion>.api must still be there with compatible modifiers. The
// dump leaves out reified inline functions (rdg<T>(), rdgList, rdgGenerator, RdgBuilder.ruleForType,
// rdgReplayObjectArb): tests and the examples protect them.
// During a major line, or a 0.N line before 1.0.0, each check subtracts the breaks that the line's
// <module>/api/accepted-breaks-N.0.txt or accepted-breaks-0.N.txt accepts (see acceptedBreaksVerdict below).
// Before the first release apiBaselineVersion is empty: there is no released API to protect, so
// checkApiCompatibility only says so, and the first release sets it (docs/release-runbook.md).
val apiBaselineVersion = providers.gradleProperty("apiBaselineVersion").getOrElse("")
val kotlinApiModules = setOf("kotest-extensions", "kotlin-dsl")
val apiBaselineModules = if (apiBaselineVersion.isEmpty()) emptySet() else kotlinApiModules
check(kotlinApiModules == jarModules) {
    "The API compatibility check must cover exactly the published jar modules: $jarModules"
}
val apiCompatibilityAdvice =
    "To fix it, keep each $apiBaselineVersion declaration as it was: retire one by deprecating it and naming its " +
        "replacement (only a major release, or before 1.0.0 a 0.N minor release, removes it), and give a method " +
        "added to an interface or abstract class an implementation (docs/release-runbook.md, Public API " +
        "compatibility)."

// Accepted breaks (docs/release-runbook.md, Accepted breaks): while the development line is a major
// N.0.0-SNAPSHOT, <module>/api/accepted-breaks-N.0.txt lists the intended breaks of that major release, and
// before 1.0.0, while it is a 0.N.0-SNAPSHOT, <module>/api/accepted-breaks-0.N.txt lists those of that minor
// release (N >= 1 in both). Each file names one break per line exactly as the check reports it; blank lines
// and lines that start with '#' are ignored. The check subtracts the listed breaks and fails on an unlisted
// one, on a listed one that no longer occurs, and on any accepted-breaks file while the line is neither, so a
// patch release, and from 1.0.0 a minor release, breaks nothing. The line is developmentVersion, not the
// build version: a release build of that release (-PreleaseVersion=N.0.0 or 0.N.0) still checks its accepted
// breaks against the last release.
val developmentVersion = providers.gradleProperty("developmentVersion").get()

// The line whose release may break the baseline's API, as "N.0" or "0.N", or null for any other line.
val acceptedBreaksLine =
    Regex("""(?:([1-9]\d*)\.0|0\.([1-9]\d*))\.0-SNAPSHOT""").matchEntire(developmentVersion)?.let { match ->
        val (major, minor) = match.destructured
        if (major.isNotEmpty()) "$major.0" else "0.$minor"
    }
val acceptedBreaksFileName = acceptedBreaksLine?.let { line -> "accepted-breaks-$line.txt" }

fun acceptedBreaksDirectory(moduleName: String): File =
    project(":$moduleName")
        .layout.projectDirectory
        .dir("api")
        .asFile

fun acceptedBreaksFiles(moduleName: String): List<File> =
    acceptedBreaksDirectory(moduleName)
        .listFiles { file -> file.isFile && file.name.startsWith("accepted-breaks-") && file.name.endsWith(".txt") }
        .orEmpty()
        .sortedBy(File::getName)

// The entries of an accepted-breaks file: its trimmed lines that are neither blank nor comments.
fun acceptedBreaksEntries(file: File): List<String> =
    file
        .readLines()
        .map(String::trim)
        .filter { line -> line.isNotEmpty() && !line.startsWith("#") }

// Compares the breaks a check found with the module's accepted-breaks file. Returns the failure text,
// if any, and the number of breaks that the file accepts.
fun acceptedBreaksVerdict(
    moduleName: String,
    found: List<String>,
): Pair<String?, Int> {
    fun plural(
        count: Int,
        noun: String,
    ) = "$count $noun${if (count == 1) "" else "s"}"

    // Entries are compared trimmed, so the indented lines of a failure can be pasted as they are.
    val breaks = found.map(String::trim).distinct()
    val sections = mutableListOf<String>()
    val files = acceptedBreaksFiles(moduleName)
    val expected = acceptedBreaksFileName?.let { name -> acceptedBreaksDirectory(moduleName).resolve(name) }
    files.filter { file -> file != expected }.forEach { file ->
        sections +=
            if (expected == null) {
                "${file.relativeTo(rootDir)} exists, but the development line $developmentVersion is neither a " +
                    "major N.0.0-SNAPSHOT nor a 0.N.0-SNAPSHOT: only a major release, or before 1.0.0 a 0.N " +
                    "minor release, may break the $apiBaselineVersion public API. " +
                    "Delete the file (docs/release-runbook.md, Accepted breaks)."
            } else {
                "${file.relativeTo(rootDir)} does not belong to the development line $developmentVersion, whose " +
                    "accepted breaks are in ${expected.relativeTo(rootDir)}. Delete it."
            }
    }
    val listed = mutableListOf<String>()
    val duplicates = mutableListOf<String>()
    expected?.takeIf(File::isFile)?.let(::acceptedBreaksEntries)?.forEach { line ->
        if (line in listed) {
            if (line !in duplicates) duplicates += line
        } else {
            listed += line
        }
    }
    val path = expected?.relativeTo(rootDir)?.path
    if (duplicates.isNotEmpty()) {
        sections +=
            buildString {
                appendLine("$path lists ${plural(duplicates.size, "break")} more than once; keep one line each:")
                duplicates.forEach { line -> appendLine("  $line") }
            }.trimEnd()
    }
    val unlisted = breaks.filterNot(listed::contains)
    if (unlisted.isNotEmpty()) {
        sections +=
            buildString {
                appendLine(
                    "random-data-generator-$moduleName breaks the $apiBaselineVersion public API " +
                        "(${plural(unlisted.size, "incompatible change")}" +
                        "${if (path == null) "" else " not listed in $path"}):",
                )
                unlisted.forEach { line -> appendLine("  $line") }
                append(apiCompatibilityAdvice)
                if (path != null) {
                    append(
                        "\nIf the $acceptedBreaksLine.0 plan names this break, add each line above to $path, under a " +
                            "comment that gives the reason (docs/release-runbook.md, Accepted breaks).",
                    )
                }
            }
    }
    val stale = listed.filterNot(breaks::contains)
    if (stale.isNotEmpty()) {
        sections +=
            buildString {
                appendLine(
                    "$path lists ${plural(
                        stale.size,
                        "break",
                    )} that random-data-generator-$moduleName no longer makes; " +
                        "delete each line below, with its comment:",
                )
                stale.forEach { line -> appendLine("  $line") }
            }.trimEnd()
    }
    return sections.takeIf { it.isNotEmpty() }?.joinToString("\n") to breaks.count(listed::contains)
}

// The result line of a check that passes: "(N additions)", or with accepted breaks
// "(N additions; M accepted breaks in <file>)".
fun apiCompatibleLine(
    moduleName: String,
    additions: Int,
    accepted: Int,
): String =
    "random-data-generator-$moduleName: compatible with the $apiBaselineVersion public API " +
        "($additions addition${if (additions == 1) "" else "s"}" +
        (
            if (accepted == 0) {
                ""
            } else {
                "; $accepted accepted break${if (accepted == 1) "" else "s"} in " +
                    acceptedBreaksDirectory(moduleName).resolve(acceptedBreaksFileName!!).relativeTo(rootDir)
            }
        ) + ")."

fun apiTaskSuffix(moduleName: String): String =
    moduleName
        .split('-')
        .joinToString("") { part -> part.replaceFirstChar(Char::uppercaseChar) }

// A class of a Kotlin ABI dump (the binary-compatibility-validator format): header and member lines.
data class KotlinAbiClass(
    val header: String,
    val members: List<String>,
)

fun kotlinAbiClasses(dump: File): Map<String, KotlinAbiClass> {
    val classes = linkedMapOf<String, KotlinAbiClass>()
    var header: String? = null
    val members = mutableListOf<String>()
    dump.readLines().forEach { line ->
        when {
            line.isBlank() -> {
                Unit
            }

            line == "}" -> {
                val classHeader = checkNotNull(header) { "Unbalanced '}' in $dump" }
                classes[classHeader.substringBefore(" : ").substringAfterLast(' ')] =
                    KotlinAbiClass(classHeader, members.toList())
                header = null
                members.clear()
            }

            line.startsWith("\t") -> {
                members += line.trim()
            }

            line.endsWith(" {") -> {
                header = line.removeSuffix(" {")
            }

            else -> {
                throw GradleException("Unexpected line in $dump: $line")
            }
        }
    }
    check(header == null) { "Unterminated class in $dump" }
    return classes
}

// Modifier changes a dependant compiled against the old declaration survives: wider visibility, a
// removed `final` or `abstract`. A changed `static`, a narrower visibility, or an added `final`,
// `abstract` or `synthetic` (hidden from source) breaks it; for classes every other token, such as
// `interface` or `annotation`, must stay too.
fun kotlinAbiModifiersCompatible(
    old: Set<String>,
    new: Set<String>,
    isClass: Boolean,
): Boolean {
    fun visibility(modifiers: Set<String>): Int =
        when {
            "public" in modifiers -> 2
            "protected" in modifiers -> 1
            else -> 0
        }
    val relaxable = setOf("public", "protected", "final", "abstract")
    return visibility(new) >= visibility(old) &&
        ("final" !in new || "final" in old) &&
        ("abstract" !in new || "abstract" in old) &&
        ("static" in new) == ("static" in old) &&
        ("synthetic" !in new || "synthetic" in old) &&
        (!isClass || new - relaxable == old - relaxable)
}

// Splits `public final fun name (desc)ret` or `public static final field NAME Ltype;` into its
// modifiers and its signature (`fun name (desc)ret`, `field NAME Ltype;`).
fun kotlinAbiMember(line: String): Pair<Set<String>, String> {
    val start =
        listOf(" fun ", " field ")
            .map { keyword -> line.indexOf(keyword) }
            .filter { index -> index >= 0 }
            .minOrNull() ?: throw GradleException("Unexpected member in Kotlin ABI dump: $line")
    return line.substring(0, start).split(' ').toSet() to line.substring(start + 1)
}

// Declarations of the baseline dump that the current dump removes or changes incompatibly. A member
// may move to a supertype in the current dump; a class may gain supertypes, never lose one. A type
// that code outside the module can implement, extend, or apply (any type that is not final) must not
// gain an abstract member: existing implementations would lack it, and so would existing usages of an
// annotation unless the new element has a default value, which the dump does not show.
fun kotlinAbiBreaks(
    baseline: Map<String, KotlinAbiClass>,
    current: Map<String, KotlinAbiClass>,
): List<String> {
    fun displayName(internalName: String) = internalName.replace('/', '.')

    fun headerModifiers(header: String) =
        header
            .substringBefore(" : ")
            .split(' ')
            .dropLast(1)
            .toSet()

    fun supertypes(header: String): Set<String> =
        header
            .substringAfter(" : ", missingDelimiterValue = "")
            .split(", ")
            .filter(String::isNotEmpty)
            .toSet()

    fun findMember(
        className: String,
        signature: String,
        visited: MutableSet<String> = mutableSetOf(),
    ): Set<String>? {
        val type = current[className] ?: return null
        if (!visited.add(className)) return null
        type.members
            .map(::kotlinAbiMember)
            .firstOrNull { (_, candidate) -> candidate == signature }
            ?.let { (modifiers, _) -> return modifiers }
        if (signature.startsWith("fun <init> ")) return null
        return supertypes(type.header).firstNotNullOfOrNull { supertype -> findMember(supertype, signature, visited) }
    }

    return baseline.flatMap { (className, oldClass) ->
        val newClass =
            current[className] ?: return@flatMap listOf("${displayName(className)}: removed `${oldClass.header}`")
        val headerBreaks =
            if (
                kotlinAbiModifiersCompatible(
                    headerModifiers(oldClass.header),
                    headerModifiers(newClass.header),
                    true,
                ) &&
                supertypes(newClass.header).containsAll(supertypes(oldClass.header))
            ) {
                emptyList()
            } else {
                listOf("${displayName(className)}: `${oldClass.header}` is now `${newClass.header}`")
            }
        val oldSignatures = oldClass.members.map { line -> kotlinAbiMember(line).second }.toSet()
        val newHeaderModifiers = headerModifiers(newClass.header)
        val consequence =
            if ("annotation" in newHeaderModifiers) {
                "which existing usages lack unless it has a default value"
            } else {
                "which existing implementations lack"
            }
        val newAbstractMembers =
            if ("final" in newHeaderModifiers) {
                emptyList()
            } else {
                newClass.members
                    .filter { line ->
                        val (modifiers, signature) = kotlinAbiMember(line)
                        "abstract" in modifiers && signature !in oldSignatures
                    }.map { line -> "${displayName(className)}: added `$line`, $consequence" }
            }
        headerBreaks + newAbstractMembers +
            oldClass.members.mapNotNull { line ->
                val (oldModifiers, signature) = kotlinAbiMember(line)
                val newModifiers = findMember(className, signature)
                when {
                    newModifiers == null -> {
                        "${displayName(className)}: removed `$line`"
                    }

                    !kotlinAbiModifiersCompatible(oldModifiers, newModifiers, false) -> {
                        "${displayName(className)}: `$line` is now `${newModifiers.joinToString(" ")} $signature`"
                    }

                    else -> {
                        null
                    }
                }
            }
    }
}

subprojects {
    if (name in kotlinApiModules) {
        pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
                @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
                abiValidation {
                    // updateKotlinAbi writes the dump of the current code here, never over the committed
                    // baseline under api/.
                    referenceDumpDir.set(layout.buildDirectory.dir("api-compatibility/current"))
                    // checkKotlinAbi requires the dump to equal its reference, which would reject additions;
                    // the root checkApiCompatibility applies the VERSIONING.md rule to the baseline instead.
                    checkTaskProvider.configure { enabled = false }
                }
            }
        }
    }
}

fun kotlinCurrentAbiDump(moduleName: String): File =
    project(":$moduleName")
        .layout.buildDirectory
        .file("api-compatibility/current/$moduleName.api")
        .get()
        .asFile

fun kotlinBaselineAbiDump(moduleName: String): File =
    project(":$moduleName")
        .layout.projectDirectory
        .file("api/$moduleName-$apiBaselineVersion.api")
        .asFile

val kotlinApiCompatibilityTasks =
    apiBaselineModules.map { moduleName ->
        val currentDump = kotlinCurrentAbiDump(moduleName)
        val baselineDump = kotlinBaselineAbiDump(moduleName)

        tasks.register("check${apiTaskSuffix(moduleName)}ApiCompatibility") {
            group = "verification"
            description =
                "Checks that random-data-generator-$moduleName keeps the public API of $apiBaselineVersion (Kotlin ABI dump)."
            dependsOn(":$moduleName:updateKotlinAbi")
            inputs.files(baselineDump, currentDump, acceptedBreaksFiles(moduleName))
            // No declared outputs: the check always runs, so every run prints its result line.

            doLast {
                if (!baselineDump.isFile) {
                    throw GradleException(
                        "No $apiBaselineVersion API baseline for random-data-generator-$moduleName at " +
                            "${baselineDump.relativeTo(rootDir)}: run ./gradlew updateKotlinApiBaseline on the " +
                            "$apiBaselineVersion release commit (docs/release-runbook.md).",
                    )
                }
                val baseline = kotlinAbiClasses(baselineDump)
                val current = kotlinAbiClasses(currentDump)
                val problems = kotlinAbiBreaks(baseline, current).distinct()
                val (failure, accepted) = acceptedBreaksVerdict(moduleName, problems)
                if (failure != null) {
                    throw GradleException(
                        "$failure\nBaseline: ${baselineDump.relativeTo(rootDir)}; current: $currentDump",
                    )
                }
                val additions =
                    current.entries.sumOf { (className, type) ->
                        val old = baseline[className] ?: return@sumOf 1
                        val oldSignatures = old.members.map { line -> kotlinAbiMember(line).second }.toSet()
                        type.members.count { line -> kotlinAbiMember(line).second !in oldSignatures }
                    }
                logger.lifecycle(apiCompatibleLine(moduleName, additions, accepted))
            }
        }
    }

tasks.register("checkApiCompatibility") {
    group = "verification"
    if (apiBaselineVersion.isEmpty()) {
        description = "Reports that no release exists yet whose public API could be checked."
        doLast {
            logger.lifecycle("No released public API to check yet: the first release sets apiBaselineVersion.")
        }
    } else {
        description = "Checks that every published jar keeps the public API of $apiBaselineVersion."
        dependsOn(kotlinApiCompatibilityTasks)
    }
}

tasks.named("check") {
    dependsOn("checkApiCompatibility")
}

tasks.register("updateKotlinApiBaseline") {
    group = "verification"
    description =
        "Records the current Kotlin ABI as the $apiBaselineVersion baseline: on the release commit after a release, " +
        "or for a compatible change the check rejects (docs/release-runbook.md)."
    kotlinApiModules.forEach { moduleName -> dependsOn(":$moduleName:updateKotlinAbi") }
    val dumps =
        kotlinApiModules.map { moduleName ->
            kotlinCurrentAbiDump(moduleName) to
                kotlinBaselineAbiDump(moduleName)
        }
    val kotlinAcceptedBreaksFiles = kotlinApiModules.flatMap(::acceptedBreaksFiles)

    doLast {
        if (apiBaselineVersion.isEmpty()) {
            throw GradleException(
                "updateKotlinApiBaseline needs apiBaselineVersion: set it to the release whose API the line keeps " +
                    "(docs/release-runbook.md).",
            )
        }
        // The current dump lacks each accepted break, so recording it would drop the released declarations
        // from the baseline and leave the accepted entries stale.
        val listing = kotlinAcceptedBreaksFiles.filter { file -> acceptedBreaksEntries(file).isNotEmpty() }
        if (listing.isNotEmpty()) {
            throw GradleException(
                "updateKotlinApiBaseline would record the accepted breaks in " +
                    listing.joinToString(", ") { file -> file.relativeTo(rootDir).path } +
                    " as the $apiBaselineVersion baseline. During a major or 0.N line, edit only the lines of a " +
                    "compatible change into the baseline dump by hand; at that release's close-out, delete the " +
                    "accepted-breaks files first (docs/release-runbook.md, Accepted breaks).",
            )
        }
        dumps.forEach { (currentDump, baselineDump) ->
            baselineDump.parentFile.mkdirs()
            baselineDump.parentFile
                .listFiles { file -> file.name.endsWith(".api") }
                .orEmpty()
                .forEach { previous -> previous.delete() }
            currentDump.copyTo(baselineDump)
            logger.lifecycle("Recorded ${baselineDump.relativeTo(rootDir)}")
        }
    }
}

// The modules run on javaMinimumVersion (gradle.properties) or later: their build files compile them for Java 17
// (jvmTarget, -Xjdk-release and the Java release). Their tests run on the JDK 21 toolchain, unless
// -PtestJavaVersion=<version> names another Java, as CI's test jobs do.
val testJavaVersion = providers.gradleProperty("testJavaVersion")
subprojects {
    if (name in kotlinApiModules) {
        pluginManager.withPlugin("java") {
            val toolchains = the<JavaToolchainService>()
            tasks.withType<Test>().configureEach {
                if (testJavaVersion.isPresent) {
                    javaLauncher.set(
                        toolchains.launcherFor {
                            languageVersion.set(JavaLanguageVersion.of(testJavaVersion.get()))
                        },
                    )
                    // A test that fails only on that Java shows its expected and actual values in the log.
                    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                }
                doFirst {
                    val runtime = javaLauncher.get().metadata
                    logger.lifecycle("$path runs on Java ${runtime.javaRuntimeVersion} at ${runtime.installationPath}")
                }
            }
        }
    }
}

// Every published module generates JaCoCo reports (build/reports/jacoco/test) and enforces the line and
// branch floors below so coverage cannot regress silently.
val jacocoToolVersion = libs.versions.jacoco.get()

// Floors carried over from kRandom 4.1.0 (78606e33): covered ratios measured on 2026-10-12 (line to branch), and
// the kotlin-dsl floors raised on 2026-11-05, after the sealed-type and value-class tests. Raise a floor when tests
// are added; never lower one without a changelog entry explaining why.
val coverageFloors =
    mapOf(
        "kotest-extensions" to ("0.90" to "0.78"),
        "kotlin-dsl" to ("0.90" to "0.90"),
    )
check(coverageFloors.keys == jarModules) {
    "coverageFloors must list exactly the published jar modules: $jarModules"
}

subprojects {
    if (name in coverageFloors) {
        apply(plugin = "jacoco")
        configure<JacocoPluginExtension> {
            toolVersion = jacocoToolVersion
        }
        tasks.withType<JacocoReport>().configureEach {
            reports {
                csv.required = true
                xml.required = true
                html.required = true
            }
        }
        tasks.withType<Test>().configureEach {
            finalizedBy("jacocoTestReport")
        }
        val (lineFloor, branchFloor) = coverageFloors.getValue(name)
        // The module applies its JVM plugin after this block runs, so wire the tasks lazily.
        pluginManager.withPlugin("java-base") {
            // JaCoCo skips verification silently when no execution data exists; fail loudly instead.
            val executionData = layout.buildDirectory.file("jacoco/test.exec")
            val requireExecutionData =
                tasks.register("requireJacocoExecutionData") {
                    description = "Fails when the test task left no JaCoCo execution data to verify."
                    dependsOn("test")
                    doLast {
                        check(executionData.get().asFile.isFile) {
                            "No JaCoCo execution data at ${executionData.get().asFile}; the coverage floor cannot be verified"
                        }
                    }
                }
            tasks.withType<JacocoCoverageVerification>().configureEach {
                dependsOn(requireExecutionData)
                violationRules {
                    rule {
                        limit {
                            counter = "LINE"
                            value = "COVEREDRATIO"
                            minimum = lineFloor.toBigDecimal()
                        }
                        limit {
                            counter = "BRANCH"
                            value = "COVEREDRATIO"
                            minimum = branchFloor.toBigDecimal()
                        }
                    }
                }
            }
            tasks.named("check") {
                dependsOn("jacocoTestCoverageVerification")
            }
        }
    }
}

subprojects {
    apply(plugin = "com.diffplug.spotless")
    if (name in publishedModules) {
        apply(plugin = "rdg-publishing-conventions")
    }

    afterEvaluate {
        // ktlint for Kotlin sources and Gradle scripts; `.editorconfig` holds the shared indentation and
        // line-length settings. Formatting runs before the license header step so the header is applied to the
        // final layout.
        configure<com.diffplug.gradle.spotless.SpotlessExtension> {
            if (plugins.hasPlugin("org.jetbrains.kotlin.jvm")) {
                kotlin {
                    ktlint(libs.versions.ktlint.get())
                    licenseHeaderFile(rootProject.file("LICENSE_HEADER"))
                }
            }
            kotlinGradle {
                ktlint(libs.versions.ktlint.get())
            }
        }
    }
}
