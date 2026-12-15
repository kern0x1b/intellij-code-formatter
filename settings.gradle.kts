plugins {
    // Downloads the JDK 25 the build asks for (cli/build.gradle.kts toolchain) when none is installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "idea-format"

include("cli", "vscode-extension", "agents")
