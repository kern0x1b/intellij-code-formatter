import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import javax.inject.Inject

/**
 * Builds a native executable with GraalVM's `native-image`: the classes of [runtimeClasspath], the reflection and
 * resources recorded in [metadata] and the [features] that register what tracing cannot see.
 */
@CacheableTask
abstract class NativeImage @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:Classpath
    abstract val runtimeClasspath: ConfigurableFileCollection

    @get:Input
    abstract val mainClass: Property<String>

    @get:Input
    abstract val features: ListProperty<String>

    /** Further `native-image` options. */
    @get:Input
    abstract val options: ListProperty<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val metadata: DirectoryProperty

    /** A GraalVM: its `native-image` builds the executable. */
    @get:Nested
    abstract val launcher: Property<JavaLauncher>

    @get:OutputFile
    abstract val executable: RegularFileProperty

    @TaskAction
    fun build() {
        val output = executable.get().asFile
        // the tool itself: bin/native-image only links to it, and a GraalVM the toolchain resolver installs has the link
        // as an empty file
        val nativeImage = launcher.get().metadata.installationPath.file("lib/svm/bin/native-image").asFile
        execOperations.exec {
            commandLine(
                nativeImage, "--no-fallback",
                "--class-path", runtimeClasspath.asPath,
                "--features=${features.get().joinToString(",")}",
                "-H:ConfigurationFileDirectories=${metadata.get().asFile}",
                *options.get().toTypedArray(),
                "-o", output.resolveSibling(output.nameWithoutExtension).path,
                mainClass.get(),
            )
            workingDir(temporaryDir)
        }
    }
}
