import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/**
 * Records which platform classes a formatting run loads (`-Xlog:class+load`): the formatter runs over the samples in
 * [profileInputs] and the reference fixtures in [referenceInputs]. [SlimJar.loadedClasses] reads the logs.
 */
abstract class ProfileClasses @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:Classpath
    abstract val runtimeClasspath: ConfigurableFileCollection

    @get:Input
    abstract val mainClass: Property<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val profileInputs: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val referenceInputs: DirectoryProperty

    @get:Input
    abstract val jvmArgs: ListProperty<String>

    @get:Nested
    abstract val launcher: Property<JavaLauncher>

    @get:OutputDirectory
    abstract val logDirectory: DirectoryProperty

    @TaskAction
    fun profile() {
        val logs = logDirectory.get().asFile
        logs.deleteRecursively()
        logs.mkdirs()
        val profile = profileInputs.get().asFile
        val samples = profile.listFiles { f -> f.isFile && !f.name.startsWith(".") && f.extension != "md" }!!
            .sorted().map { it.path }
        val corpus = profile.resolve("corpus").listFiles { f -> f.extension == "java" }!!.sorted().map { it.path }
        val references = referenceInputs.get().asFile.walkTopDown().filter { it.name == "before.java" }
            .sorted().map { it.path }.toList()
        val yamlSample = samples.first { it.endsWith("sample.yaml") }
        // Whole files, line ranges with a diff on stdin, a code style XML, the help text and the hook's JSON each take
        // their own code paths. The hook names a file that does not exist, so it reads its JSON and writes nothing.
        val diff = "--- a/x\n+++ b/$yamlSample\n@@ -1,1 +1,3 @@\n"
        val hookEvent = """{"cwd":"${profile.path}","tool_input":{"file_path":"absent.java"}}"""
        val runs = listOf(
            listOf("--check", "--default-style") + samples + references + corpus to "",
            listOf("--check", "--default-style", "--diff", "${profile.path}/Sample.java:12-40,60-70") to diff,
            listOf(
                "--check", "--style", "${profile.path}/style/code-style.xml",
                "${profile.path}/Sample.java:5-9,20-25", "${profile.path}/sample.kt:5-12,26-29",
            ) to "",
            listOf("--help") to "",
            listOf("hook") to hookEvent,
        )
        runs.forEachIndexed { index, (runArgs, stdin) ->
            val differences = ByteArrayOutputStream()
            val result = execOperations.javaexec {
                executable = launcher.get().executablePath.asFile.path
                standardOutput = differences
                classpath = runtimeClasspath
                mainClass.set(this@ProfileClasses.mainClass)
                workingDir = profile
                jvmArgs(this@ProfileClasses.jvmArgs.get())
                jvmArgs("-Xshare:off", "-Xlog:class+load:file=${File(logs, "class-load-$index.log").path}")
                args(runArgs)
                standardInput = stdin.byteInputStream()
                environment("XDG_STATE_HOME", logs.path)
                isIgnoreExitValue = true
            }
            // 0: nothing differs; 1: --check found differences and listed them; anything else is a failure
            check(result.exitValue == 0 || (result.exitValue == 1 && differences.size() > 0)) {
                "Profile run $index failed with exit code ${result.exitValue}"
            }
        }
    }
}
