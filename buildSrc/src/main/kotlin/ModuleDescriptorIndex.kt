import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.util.zip.ZipFile

/**
 * Lists the IntelliJ module descriptors of the platform jars in a resource, [PATH], as `META-INF/services` lists
 * providers: the formatter reads each by name from its class loader, so it needs no jar to scan, whether it runs from
 * the platform jars, the slim jar or a native image.
 */
@CacheableTask
abstract class ModuleDescriptorIndex : DefaultTask() {
    @get:Classpath
    abstract val runtimeClasspath: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun index() {
        val names = runtimeClasspath.filter { it.name.endsWith(".jar") }.flatMap { jar ->
            ZipFile(jar).use { zip ->
                zip.entries().asSequence().map { it.name }.filter(SlimJar::isModuleDescriptor).toList()
            }
        }.toSortedSet()
        val index = outputDirectory.get().file(PATH).asFile
        index.parentFile.mkdirs()
        index.writeText(names.joinToString("\n", postfix = "\n"))
    }

    companion object {
        const val PATH = "META-INF/idea-format/module-descriptors"
    }
}
