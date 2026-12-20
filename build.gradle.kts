// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    repositories {
        google()
    }
    dependencies {
        /*
         * Overrides the D8/R8 that AGP 8.10.1 bundles (8.10.9). Gradle's conflict
         * resolution picks the higher version, so this is the whole mechanism.
         *
         * 8.10.x miscompiles `NowPlayingScreen`, which is large enough — 36
         * parameters, ~5,500 dex instructions, registers past v287 — to hit a
         * register-allocation bug in debug-mode dexing. Resolving phis at one of
         * the join points emits `const/16 v29, #int 48` over the register already
         * holding the `MeshPalette` from `rememberArtworkColors`, and the
         * `MeshGradientBackground` call downstream then reads it back as a
         * reference:
         *
         *   [0x116d] copy-reference v16<-v29 type=PositiveByteConstant
         *
         * ART's verifier rejects the whole class for that, so the dev build died
         * with a VerifyError the moment the player composed. The JVM bytecode
         * kotlinc produces is valid — the fault is entirely in the dex lowering,
         * and it is fixed as of 8.11.32. 8.13.x is the newest 8.x line, and also
         * the first to read Kotlin 2.3 @Metadata: 8.10.9 caps out at 2.2.0 and
         * warns "malformed kotlin.Metadata" on every class this project compiles.
         *
         * Only debug dexing is affected — release-mode allocation keeps the
         * palette in place, which is why prod builds were fine and only dev
         * crashed. Removable once AGP itself bundles something past 8.11.32.
         */
        classpath("com.android.tools:r8:8.13.23")
    }
}
/*
 * The version of the phone app and of the watch app that ships inside it, in
 * one place. The watch has to move with the phone: it is installed and updated
 * from the phone's own APK (see app/build.gradle.kts), and Android refuses an
 * update whose versionCode is lower than the one installed.
 *
 * No "v" in the name — the in-app updater reads it as a number; the "v" is the
 * release tag's alone.
 */
/*
 * In CI the code is 1000 + the workflow run number, matching the
 * "wavr-build: <code>" marker the release job writes into the release
 * notes — the in-app updater (tools/wavr_ui53.py) offers an update only
 * when that marker beats the running build's VERSION_CODE, so the two
 * must be the same number for the build that produced the release, or
 * the app offers the version it is already running. This used to be a
 * workflow sed anchored on the literal 43; once this line moved past 43
 * the sed silently stopped matching, shipped builds kept the small
 * hand-bumped code, and every release looked newer than itself.
 * Deriving it here cannot drift. Local builds keep the hand-bumped code.
 */
extra["bitchordVersionCode"] =
    System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.plus(1000) ?: 70
extra["bitchordVersionName"] = "1.11.56"

/*
 * Bump this by hand before cutting each sideloaded test build ("beta2",
 * "beta3", ...) and blank it out before cutting the real release. Marks the
 * versionName above as a pre-release: AppUpdateChecker.isNewer() treats any
 * "-suffix" as older than a clean release of the same number, so testers
 * still get the update prompt once the matching tag is actually published.
 *
 * Applied to release builds as well as debug ones, and that is the whole
 * point of it. A sideloaded beta is a *release* build — signed with the real
 * key, installed over the real package — so leaving the marker off it is
 * exactly the case that strands a tester: their build calls itself 1.6.1,
 * the published 1.6.1 then matches it, isNewer() says no, and no prompt ever
 * comes. Blanking this line is the one step that turns a beta into a release,
 * so it is the one place to get right.
 *
 * The watch app carries the same marker. It needs no prompt logic of its own:
 * the phone compares the watch's installed APK with the one it carries, so a
 * beta watch app shows "Update available" as soon as the phone has the release.
 */
extra["bitchordBetaSuffix"] = ""

plugins {
    id("com.android.application") version "8.10.1" apply false
    id("com.android.library") version "8.10.1" apply false
    /*
     * 2.4.10, not 2.3.20. The dependency graph already runs on it: innertubex
     * v0.7.0 ships Kotlin 2.4.0 metadata and pulls kotlin-stdlib 2.4.10, and
     * ktor 3.5.2, kotlinx-serialization 1.11.0 and kotlinx-io 0.9.1 all ship
     * 2.3.0. A 2.3.20 compiler reads none of the 2.4.0 artifacts, so :app and
     * :tv could not compile against the very jars the shared module is built
     * from. Moving the whole toolchain - plugin, compose compiler plugin and
     * serialization plugin together - to the version the graph already
     * resolves means one Kotlin everywhere and no metadata gap left to skip.
     */
    id("org.jetbrains.kotlin.android") version "2.4.10" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.4.10" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.10" apply false
    id("org.jetbrains.compose") version "1.10.3" apply false
}

/*
 * Dependency Kotlin metadata (ktor/serialization/innertubex and the
 * kotlin-stdlib 2.4.21 they pull in) is newer than the 2.3.20 compiler
 * above accepts. :app/:tv/:shared/:sharedUi each skip the metadata
 * version check in their own kotlin blocks, but :wearos did not, and
 * run #189 failed compiling against that newer metadata. Apply the
 * skip to every module's Kotlin compile tasks from here so no module
 * can drift out again; the runtime stdlib is the newer one.
 */
subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        compilerOptions.freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

/*
 * The toolchain above is 2.4.10 and the graph resolves kotlin-stdlib 2.4.10
 * (innertubex asks for it). Pin the stdlib to that same version so nothing in
 * the graph can drag it either way, and so the compiler and the stdlib it
 * checks metadata against are always the same release.
 */
allprojects {
    configurations.all {
        resolutionStrategy {
            force("org.jetbrains.kotlin:kotlin-stdlib:2.4.10")
        }
    }
}

/*
 * Temporary: the Android modules report a 2.1.0 metadata ceiling that nothing in
 * this repo asks for, so print what the compile tasks actually carry. Run with
 * `./gradlew wavrKotlinInfo`; it does nothing during a normal build.
 */
subprojects {
    tasks.register("wavrKotlinInfo") {
        doLast {
            val kt = tasks.withType(org.jetbrains.kotlin.gradle.tasks.KotlinCompile::class.java)
            println("wavr-diag: ${project.path} kotlinCompileTasks=${kt.size}")
            kt.forEach { k ->
                println("wavr-diag: ${k.path} class=${k.javaClass.name}")
                println("wavr-diag: ${k.path} languageVersion=${k.compilerOptions.languageVersion.orNull} apiVersion=${k.compilerOptions.apiVersion.orNull}")
                println("wavr-diag: ${k.path} freeArgs=${k.compilerOptions.freeCompilerArgs.get()}")
            }
            println("wavr-diag: ${project.path} kotlinExt=${extensions.findByName("kotlin")?.javaClass?.name}")
            val jars = plugins.mapNotNull { it.javaClass.protectionDomain?.codeSource?.location?.toString() }
                .filter { it.contains("kotlin") }.distinct()
            println("wavr-diag: ${project.path} kotlinJars=$jars")
        }
    }
}
