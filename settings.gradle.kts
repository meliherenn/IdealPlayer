pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    name = "verifiedNativeArtifacts"
                    url = uri("third_party/maven")
                }
            }
            filter { includeModule("org.videolan.android", "libvlc-all") }
        }
        google()
        mavenCentral()
    }
}

// Keep local and CI builds on the native bytes exercised by the compatibility matrix.
// A missing or modified vendored artifact must not fall back to an upstream version.
// gradle/native-artifacts.sha256 is the single source of truth shared with
// scripts/fetch_native_artifacts.sh, which downloads missing artifacts.
providers.fileContents(layout.settingsDirectory.file("gradle/native-artifacts.sha256"))
    .asText.get()
    .lineSequence()
    .map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .forEach { line ->
        val (expected, path) = line.split(Regex("\\s+"), limit = 2)
        val bytes = providers.fileContents(layout.settingsDirectory.file(path)).asBytes.orNull
            ?: error(
                "Missing vendored native artifact: $path\n" +
                    "Run `bash scripts/fetch_native_artifacts.sh` to download and verify it."
            )
        val actual = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        check(actual == expected) {
            "Native artifact checksum mismatch: $path\n" +
                "Delete it and run `bash scripts/fetch_native_artifacts.sh` again."
        }
    }

rootProject.name = "IdealPlayer"
include(":app")
include(":benchmark")
