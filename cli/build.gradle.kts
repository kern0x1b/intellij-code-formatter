// The formatter: standalone IntelliJ platform modules (no IDE distribution) behind a command line.
//   ./gradlew :cli:installDist   build/install/idea-format/{bin,lib}: the command, ready to run
//   ./gradlew :cli:distTar       build/distributions/idea-format-<version>.tar.gz: the same as an archive
plugins {
    java
    application
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven(url = "https://cache-redirector.jetbrains.com/intellij-repository/releases")
    maven(url = "https://cache-redirector.jetbrains.com/intellij-dependencies")
}

dependencies {
    implementation(libs.bundles.intellij)
    implementation(libs.gson)

    compileOnly(libs.lombok)
    annotationProcessor(libs.lombok)
    testCompileOnly(libs.lombok)
    testAnnotationProcessor(libs.lombok)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

// What the IDE runs beside the editor and a formatter never starts: its remote file systems (IJent, for WSL and Docker)
// and its built-in HTTP server (Netty). Neither loads a class in a formatting run; a native image would start both at
// build time, from the providers and the build configuration their jars declare.
configurations.configureEach {
    exclude(group = "com.jetbrains.intellij.platform", module = "ijent-community-impl")
    exclude(group = "io.netty")
}

// The JetBrains POMs declare every module dependency with runtime scope, so compile against the runtime closure.
sourceSets.main { compileClasspath += configurations.runtimeClasspath.get() }
sourceSets.test { compileClasspath += configurations.runtimeClasspath.get() }

val mainClassName = "io.github.kern0x1b.ideaformat.IdeaFormat"

// The platform reaches into these JDK packages. The jar manifest opens them for `java -jar` (the VS Code extension);
// the start scripts, the tests and the profile run start the class from a classpath and pass them as flags.
val openedPackages = listOf(
    "java.base/java.lang", "java.base/java.lang.reflect", "java.base/java.io", "java.base/java.util",
    "java.base/java.util.concurrent",
)
val openedPackageFlags = openedPackages.flatMap { listOf("--add-opens", "$it=ALL-UNNAMED") }

application {
    applicationName = "idea-format"
    mainClass.set(mainClassName)
    applicationDefaultJvmArgs = openedPackageFlags
}

tasks.withType<JavaExec>().configureEach { jvmArgs(openedPackageFlags) }

// The module descriptors the formatter reads, by name (ModuleDescriptors)
val moduleDescriptorIndex = tasks.register<ModuleDescriptorIndex>("moduleDescriptorIndex") {
    runtimeClasspath.from(configurations.runtimeClasspath)
    outputDirectory.set(layout.buildDirectory.dir("generated/module-descriptor-index"))
}
sourceSets.main { resources.srcDir(moduleDescriptorIndex) }

// --version prints them
tasks.processResources {
    val build = mapOf("version" to project.version.toString(), "intellijBuild" to libs.versions.intellij.get())
    inputs.properties(build)
    filesMatching("**/build.properties") { expand(build) }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs(openedPackageFlags)
}

// Slim jar: only the platform classes a formatting run loads instead of the 165 MB classpath.
// Bumping the IntelliJ version re-runs the profile, so the platform version stays a one-line change.
val profileClasses = tasks.register<ProfileClasses>("profileClasses") {
    group = "build"
    description = "Records which platform classes formatting loads (input of the slim jar)"
    runtimeClasspath.from(sourceSets.main.map { it.runtimeClasspath })
    mainClass.set(mainClassName)
    profileInputs.set(layout.projectDirectory.dir("profile"))
    referenceInputs.set(layout.projectDirectory.dir("src/test/resources/reference"))
    jvmArgs.set(openedPackageFlags)
    launcher.set(javaToolchains.launcherFor(java.toolchain))
    logDirectory.set(layout.buildDirectory.dir("profile"))
}

val licenseFiles = rootProject.layout.projectDirectory.files("LICENSE", "LICENSE-APACHE-2.0", "NOTICE")

tasks.jar {
    archiveFileName.set("idea-format.jar")
    // the directories of the classes left out would stay behind, empty
    includeEmptyDirs = false
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true
    inputs.files(profileClasses)
    manifest {
        attributes(
            "Main-Class" to mainClassName,
            "Add-Opens" to openedPackages.joinToString(" "),
            "Multi-Release" to "true",
            "Implementation-Title" to "idea-format",
            "Implementation-Version" to project.version,
        )
    }
    // This project's MIT license, the Apache License 2.0 of the bundled platform classes, and the NOTICE.
    into("META-INF") { from(licenseFiles) }
    val runtimeJars = configurations.runtimeClasspath.map { classpath -> classpath.filter { it.name.endsWith(".jar") } }
    val logDirectory = profileClasses.flatMap { it.logDirectory }
    from(runtimeJars.map { jars -> jars.map { zipTree(it) } }) {
        val slimJar = SlimJar(logDirectory)
        exclude { !slimJar.keeps(it) }
        filesMatching("META-INF/services/*") { filter { line -> slimJar.serviceLine(line) } }
    }
}

// The whole test suite once more, against the shipped slim jar instead of the platform jars: a class or resource
// the profile missed fails here, not on a user's file.
val slimJarTest = tasks.register<Test>("slimJarTest") {
    group = "verification"
    description = "Runs the tests against the slim jar"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(tasks.jar, sourceSets.test.map { it.output }) +
            (configurations.testRuntimeClasspath.get() - configurations.runtimeClasspath.get())
    useJUnitPlatform()
    jvmArgs(openedPackageFlags)
}
tasks.check { dependsOn(slimJarTest) }

// The distribution ships the command, the slim jar and the license files; the platform jars are inside the slim jar.
tasks.startScripts {
    classpath = files(tasks.jar)
}
distributions.main {
    contents {
        exclude { it.name.endsWith(".jar") && it.name != "idea-format.jar" }
        from(licenseFiles)
    }
}
tasks.distTar {
    compression = Compression.GZIP
    archiveExtension.set("tar.gz")
}

// The command from the distribution: --version, and a file of every language with less common syntax, so a class
// the profile missed fails here with NoClassDefFoundError, not on a user's file.
val distributionTest = tasks.register<Exec>("distributionTest") {
    group = "verification"
    description = "Runs the installed command over smoke files of every supported language"
    dependsOn(tasks.installDist)
    commandLine("bash", "test/distribution.test.sh", tasks.installDist.get().destinationDir.resolve("bin/idea-format"))
    val javaHome = javaToolchains.launcherFor(java.toolchain).map { it.metadata.installationPath.asFile.absolutePath }
    doFirst { environment("JAVA_HOME", javaHome.get()) }
    inputs.file("test/distribution.test.sh")
    outputs.upToDateWhen { false }
}
tasks.check { dependsOn(distributionTest) }

// Native executable (GraalVM): ./gradlew :cli:nativeImage builds build/native/idea-format, :cli:nativeImageTest runs
// it as distributionTest runs the command. Not part of the build: it takes a GraalVM 25, which the toolchain resolver
// downloads when none is installed, and some minutes.
val graalVm = Action<JavaToolchainSpec> {
    languageVersion.set(JavaLanguageVersion.of(25))
    // GraalVM itself: Mandrel, which the resolver would take otherwise, names its vendor Eclipse Adoptium, and Gradle
    // then takes the Temurin installed for the build for it
    vendor.set(JvmVendorSpec.GRAAL_VM)
    nativeImageCapable.set(true)
}

// What the image must be told of beyond what tracing records (PlatformFeature), compiled against the GraalVM API
val nativeImageFeatures = sourceSets.create("nativeImage") {
    compileClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
}
tasks.named<JavaCompile>(nativeImageFeatures.compileJavaTaskName) {
    javaCompiler.set(javaToolchains.compilerFor(graalVm))
}

// The reflection and resources the formatter uses, as GraalVM's tracing agent records them over the whole test suite
val nativeImageMetadata = layout.buildDirectory.dir("native/metadata")
val nativeImageTrace = tasks.register<Test>("nativeImageTrace") {
    group = "build"
    description = "Runs the tests on GraalVM with its tracing agent (input of the native image)"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor(graalVm))
    useJUnitPlatform()
    jvmArgs(openedPackageFlags)
    outputs.dir(nativeImageMetadata)
    val metadata = nativeImageMetadata.get().asFile
    jvmArgs("-agentlib:native-image-agent=config-output-dir=$metadata")
    doLast { NativeImageMetadata.openReflectedClasses(metadata) }
}

val nativeImage = tasks.register<NativeImage>("nativeImage") {
    group = "build"
    description = "Builds the formatter as a native executable (GraalVM)"
    dependsOn(nativeImageTrace)
    runtimeClasspath.from(sourceSets.main.map { it.runtimeClasspath }, nativeImageFeatures.output)
    mainClass.set(mainClassName)
    features.add("io.github.kern0x1b.ideaformat.bootstrap.PlatformFeature")
    options.addAll(
        // the platform's charset detection names UTF-32 among others when it starts (CharsetToolkit)
        "-H:+AddAllCharsets",
        // optimized for size: a third smaller, and a run is as fast
        "-Os",
    )
    metadata.set(nativeImageMetadata)
    launcher.set(javaToolchains.launcherFor(graalVm))
    executable.set(layout.buildDirectory.file("native/${HostPlatform.executableName}"))
}

tasks.register<Exec>("nativeImageTest") {
    group = "verification"
    description = "Runs the native executable over smoke files of every supported language"
    val executable = nativeImage.flatMap { it.executable }
    inputs.file(executable)
    inputs.file("test/distribution.test.sh")
    commandLine("bash", "test/distribution.test.sh")
    argumentProviders.add { listOf(executable.get().asFile.path) }
    outputs.upToDateWhen { false }
}

// Reproducible archives: the same sources give a byte-identical jar and distribution.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
