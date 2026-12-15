// VS Code extension: compiles the TypeScript, bundles the formatter jar built by :cli and packs the .vsix.
//   ./gradlew :vscode-extension:build    -> vscode-extension/idea-format-<version>.vsix
plugins {
    base
    `jvm-toolchains`
}

val extensionDir = layout.projectDirectory

val npmInstall = tasks.register<Exec>("npmInstall") {
    group = "vscode"
    description = "Installs the npm dependencies exactly as pinned in package-lock.json"
    workingDir = extensionDir.asFile
    commandLine("npm", "ci")
    inputs.file(extensionDir.file("package-lock.json"))
    outputs.dir(extensionDir.dir("node_modules"))
}

val compile = tasks.register<Exec>("compile") {
    group = "vscode"
    description = "Compiles the TypeScript"
    dependsOn(npmInstall)
    workingDir = extensionDir.asFile
    commandLine("npm", "run", "compile")
    val outDir = extensionDir.dir("out").asFile
    doFirst { outDir.deleteRecursively() } // tsc never removes the output of a deleted source file
    inputs.dir(extensionDir.dir("src"))
    inputs.file(extensionDir.file("tsconfig.json"))
    outputs.dir(extensionDir.dir("out"))
}

val lint = tasks.register<Exec>("lint") {
    group = "verification"
    description = "Checks the TypeScript with ESLint"
    dependsOn(npmInstall)
    workingDir = extensionDir.asFile
    commandLine("npm", "run", "lint")
    inputs.dir(extensionDir.dir("src"))
    inputs.file(extensionDir.file("eslint.config.mjs"))
    outputs.upToDateWhen { false }
}

val unitTest = tasks.register<Exec>("unitTest") {
    group = "verification"
    description = "Runs the unit tests of the extension (compiles first)"
    dependsOn(compile)
    workingDir = extensionDir.asFile
    commandLine("npm", "test")
    outputs.upToDateWhen { false }
}

val bundleFormatter = tasks.register<Copy>("bundleFormatter") {
    group = "vscode"
    description = "Copies the formatter jar built by :cli into the extension"
    dependsOn(":cli:jar")
    from(project(":cli").layout.buildDirectory.file("libs/idea-format.jar"))
    into(extensionDir.dir("formatter"))
}

// Starts a real VS Code (downloaded once into vscode-extension/.vscode-test, or VSCODE_TEST_CACHE) and runs
// src/integration inside it. On Linux without a display run the build under `xvfb-run -a`.
// IDEA_FORMAT_TEST_OLD_JAVA, when set in the environment, enables the "Java older than 25" test.
val integrationTest = tasks.register<Exec>("integrationTest") {
    group = "verification"
    description = "Runs the extension in a real VS Code against the bundled formatter"
    dependsOn(compile, bundleFormatter)
    workingDir = extensionDir.asFile
    commandLine("npm", "run", "integration")
    val java25 = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
    doFirst { environment("IDEA_FORMAT_TEST_JAVA", java25.get().executablePath.asFile.absolutePath) }
    inputs.dir(extensionDir.dir("src"))
    inputs.dir(extensionDir.dir("test-fixtures"))
    inputs.dir(extensionDir.dir("formatter"))
    outputs.upToDateWhen { false }
}

// vsce wants the licence next to package.json; the single copies live in the repository root. The .vsix also
// carries the Apache License 2.0 text and the NOTICE for the IntelliJ platform classes inside the bundled jar.
val licenseFiles = listOf("LICENSE", "LICENSE-APACHE-2.0", "NOTICE")
val bundleLicense = tasks.register("bundleLicense") {
    group = "vscode"
    description = "Copies LICENSE, LICENSE-APACHE-2.0 and NOTICE into the extension"
    val sources = licenseFiles.map { rootProject.layout.projectDirectory.file(it) }
    val targets = licenseFiles.map { extensionDir.file(it) }
    inputs.files(sources)
    outputs.files(targets)
    doLast {
        sources.zip(targets).forEach { (source, target) -> source.asFile.copyTo(target.asFile, overwrite = true) }
    }
}

val vsix = tasks.register<Exec>("vsix") {
    group = "vscode"
    description = "Packs the extension as .vsix"
    dependsOn(compile, bundleFormatter, bundleLicense)
    // vsce runs vscode:prepublish, which compiles into out/ again: not while the tests run from out/
    mustRunAfter(unitTest, integrationTest)
    workingDir = extensionDir.asFile
    commandLine("npm", "run", "package", "--", "--out", "idea-format-${project.version}.vsix")
    inputs.dir(extensionDir.dir("out"))
    inputs.dir(extensionDir.dir("formatter"))
    inputs.files(licenseFiles.map { extensionDir.file(it) })
    inputs.files(extensionDir.file("package.json"), extensionDir.file("README.md"), extensionDir.file("CHANGELOG.md"))
    outputs.file(extensionDir.file("idea-format-${project.version}.vsix"))
}

tasks.named("assemble") { dependsOn(vsix) }

tasks.named<Delete>("clean") {
    delete("node_modules", "out", "formatter", *licenseFiles.toTypedArray())
    delete(fileTree(extensionDir) { include("*.vsix") })
}

tasks.check { dependsOn(lint, unitTest, integrationTest) }
