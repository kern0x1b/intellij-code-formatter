// Tests of the agent hooks (agents/hooks, agents/git) against the command built by :cli.
plugins {
    base
}

val hooksTest = tasks.register<Exec>("hooksTest") {
    group = "verification"
    description = "Runs the shell tests of the agent hooks"
    val installDist = project(":cli").tasks.named<Sync>("installDist")
    dependsOn(installDist)
    commandLine("bash", "test/hooks.test.sh", installDist.get().destinationDir.resolve("bin/idea-format"))
    val javaHome = project(":cli").extensions.getByType<JavaToolchainService>()
        .launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
        .map { it.metadata.installationPath.asFile.absolutePath }
    doFirst { environment("JAVA_HOME", javaHome.get()) }
    inputs.dir("hooks")
    inputs.dir("git")
    inputs.dir("test")
    outputs.upToDateWhen { false }
}

tasks.check { dependsOn(hooksTest) }
