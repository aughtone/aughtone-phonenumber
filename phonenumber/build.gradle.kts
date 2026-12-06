import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework
import org.jetbrains.kotlin.gradle.tasks.KotlinCompileCommon
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.multiplatformLibrary)
    alias(libs.plugins.vanniktech.mavenPublish)
}

// xcrun is macOS-only. Probing it on a Linux/Windows host breaks configuration:
// providers.exec is a configuration-cache value source whose failure is reported
// by the cache machinery, outside the reach of the try/catch below. Only probe on
// a macOS host; elsewhere there is no watchOS simulator, so the answer is false.
val isMacOsHost = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
val hasWatchosSimulator = if (!isMacOsHost) {
    false
} else try {
    val output = providers.exec {
        commandLine("xcrun", "simctl", "list", "runtimes", "watchos", "--json")
    }.standardOutput.asText.get()
    output.contains("\"isAvailable\" : true")
} catch (e: Exception) {
    false
}

// Ships this library's agent skill in every sources jar, where a consumer's tooling reads it. The skill is
// written at src/commonMain/skills/<name>/, a directory beside the source that no sources jar picks up by
// itself, and lands at commonMain/skills/<name>/ in each: the root and every per-target jar.
tasks.withType<Zip>()
    .matching { it.name == "sourcesJar" || it.name.endsWith("SourcesJar") }
    .configureEach {
        from("src/commonMain/skills") {
            include("*/SKILL.md", "*/references/**", "*/assets/**")
            into("commonMain/skills")
        }
    }

group = libs.versions.group.get()
version = libs.versions.versionName.get()

//noinspection WrongGradleMethod
kotlin {
    jvmToolchain(17)

    jvm()

    android {
        namespace = libs.versions.namespace.get()
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
    }

    // See: https://kotlinlang.org/docs/js-project-setup.html
    js {
        browser {
            generateTypeScriptDefinitions()
            webpackTask {
                output.libraryTarget = "commonjs2"
            }
        }
        nodejs() // headless test runner (no browser needed for CI/`*NodeTest`)
        useEsModules() // Enables ES2015 modules
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
        }
        nodejs() // headless test runner; proves wasmJs runtime output is byte-identical
    }

    val xcf = XCFramework("AOPhoneNumberKit")
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
        macosArm64(),
        watchosArm64(),
        watchosSimulatorArm64()
    ).forEach { target ->
        target.binaries.framework {
            baseName = "AOPhoneNumberKit"
            isStatic = true
            binaryOption(
                "bundleId",
                libs.versions.namespace.get()
            )
            binaryOption(
                "bundleShortVersionString",
                libs.versions.versionName.get()
            )
            xcf.add(this)
        }
    }

    linuxX64()
    linuxArm64()
    mingwX64()

    sourceSets {
        val wasmJsMain by getting {
            dependencies {
            }
        }
        val commonMain by getting {
            dependencies {
                implementation(kotlin("stdlib"))
            }
        }
        val commonTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
        // JVM-only: the reference implementation, for ground-truth correctness
        // checks (compare our E.164 output against libphonenumber Java).
        val jvmTest by getting {
            dependencies {
                implementation(libs.libphonenumber.java)
            }
        }
    }

    tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
        if (name.contains("watchosSimulator", ignoreCase = true) && !hasWatchosSimulator) {
            enabled = false
        }
    }

    metadata {
        compilations.all {
            val compilationName = rootProject.name
            compileTaskProvider.configure {
                if (this is KotlinCompileCommon) {
                    moduleName = "${project.group}:${project.name}_$compilationName"
                }
            }
        }
    }
}

// Automatically sync Package.swift version and checksum when Gradle is synced or built
tasks.register("syncPackageSwift") {
    group = "publishing"
    description = "Syncs version and checksum in Package.swift"
    
    val versionValue = libs.versions.versionName.get()
    val packageFile = rootProject.file("Package.swift")
    val zipFile = project.layout.buildDirectory.file("XCFrameworks/release/AOPhoneNumberKit.xcframework.zip")
    
    doLast {
        if (!packageFile.exists()) return@doLast
        
        var content = packageFile.readText()
        
        // 1. Update Version
        content = content.replace(
            Regex("download/v[^/]*/"),
            "download/v${versionValue}/"
        )
        
        // 2. Update Checksum (if zip exists)
        val file = zipFile.get().asFile
        if (file.exists()) {
            val bytes = file.readBytes()
            val checksum = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { byte: Byte -> "%02x".format(byte) }
            
            content = content.replace(
                Regex("checksum: \".*\""),
                "checksum: \"$checksum\""
            )
            println("Updated Package.swift checksum to $checksum")
        } else {
            println("Zip not found at ${file.path}. Run 'assembleAOPhoneNumberKitXCFramework' first to update checksum.")
        }
        
        packageFile.writeText(content)
        println("Updated Package.swift version to $versionValue")
    }
}

// Hook into Gradle Sync and build process
afterEvaluate {
    // Sync version on every Gradle import
    tasks.named("prepareKotlinIdeaImport").configure {
        dependsOn("syncPackageSwift")
    }
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)

    val hasInMemoryKey = project.hasProperty("signingInMemoryKey") ||
            project.hasProperty("signingInMemoryKeyId") ||
            project.hasProperty("signing.gnupg.keyName")

    if (hasInMemoryKey && !project.hasProperty("skip-signing")) {
        signAllPublications()
    }

    coordinates(group.toString(), "phonenumber", version.toString())

    pom {
        name = "Phone Number"
        description = "Aught One's Kotlin Multiplatform port of Google's libphonenumber"
        inceptionYear = "2026"
        url = "https://github.com/aughtone/aughtone-phonenumber"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0"
                distribution = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }
        developers {
            developer {
                id = "bpappin"
                name = "bpappin"
                url = "https://github.com/bpappin"
            }
        }
        scm {
            url = "https://github.com/aughtone/aughtone-phonenumber"
            connection = "https://github.com/aughtone/aughtone-phonenumber.git"
            developerConnection = "git@github.com:aughtone/aughtone-phonenumber.git"
        }
    }
}
