// Root of the monorepo: no code of its own, only the checks that span the subprojects.
//   ./gradlew build   the CLI distribution and the .vsix, with every test
plugins {
    base
}

// The jar, the distribution and the .vsix all carry the Apache License 2.0 text and the NOTICE (Apache-2.0 asks for it).
val licenseFilesTest = tasks.register<Exec>("licenseFilesTest") {
    group = "verification"
    description = "Checks the license files inside the jar, the distribution and the .vsix"
    dependsOn(":cli:jar", ":cli:distTar", ":vscode-extension:vsix")
    commandLine("bash", "cli/test/license-files.test.sh")
    outputs.upToDateWhen { false }
}

tasks.check { dependsOn(licenseFilesTest) }
