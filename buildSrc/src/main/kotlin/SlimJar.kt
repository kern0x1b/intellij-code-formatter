import org.gradle.api.file.Directory
import org.gradle.api.file.FileTreeElement
import org.gradle.api.provider.Provider
import java.io.File

/**
 * Which entries of the platform jars the slim jar keeps: the classes a profile run loaded ([ProfileClasses]), whole
 * packages of language support, service registrations, and the runtime configuration and message bundles.
 *
 * The profile logs are read on the first [keeps] call, when the jar task runs: the configuration cache stores this
 * object before [ProfileClasses] has written them.
 */
class SlimJar(private val logDirectory: Provider<Directory>) {

    private var profile: Profile? = null

    private class Profile(val loaded: Set<String>) {
        // Language support (PSI, parsers, formatter blocks) is packed by whole package once one of its classes was
        // loaded: which classes a file needs depends on its syntax, and a profile cannot cover every construct.
        val completePackages: Set<String> = loaded.map(::packageOf)
            .filter { pkg -> COMPLETE_PACKAGE_PREFIXES.any { "$pkg/".startsWith(it) } }
            .toSet()
    }

    fun keeps(element: FileTreeElement): Boolean {
        if (element.isDirectory) return true
        val path = element.relativePath.pathString
        return when {
            path.endsWith(".class") -> keepsClass(path.removeSuffix(".class"))
            path.startsWith("META-INF/services/") -> true
            RESOURCE_DIRECTORIES.matches(path) -> true
            '/' !in path -> path.endsWith(".properties") || path.endsWith(".xml")
            isModuleDescriptor(path) -> true
            else -> false
        }
    }

    /**
     * A line of a `META-INF/services` file as the slim jar keeps it: a provider whose class was left out is dropped,
     * or the service loader would fail on it for every provider of that service.
     */
    fun serviceLine(line: String): String {
        val provider = line.substringBefore('#').trim()
        return if (provider.isEmpty() || keepsClass(provider.replace('.', '/'))) line else ""
    }

    private fun keepsClass(name: String): Boolean {
        val profile = profile ?: Profile(loadedClasses(logDirectory.get().asFile)).also { profile = it }
        return name in profile.loaded || name.substringBefore('$') in profile.loaded ||
                packageOf(name) in profile.completePackages
    }

    companion object {
        private val COMPLETE_PACKAGE_PREFIXES = listOf(
            "com/intellij/psi/",
            "com/intellij/lang/",
            "com/intellij/formatting/",
            "com/intellij/platform/syntax/",
            "com/intellij/java/",
            "com/intellij/json/",
            "org/jetbrains/yaml/",
            "com/intellij/yaml/",
            "com/intellij/html/",
            "com/intellij/xml/syntax/",
            "org/jetbrains/kotlin/parsing/",
            "org/jetbrains/kotlin/psi/",
            "org/jetbrains/kotlin/lexer/",
            "org/jetbrains/kotlin/idea/",
            "org/jetbrains/kotlin/kdoc/",
            // runtime libraries: which of their classes run depends on the thread and on the error path taken
            "kotlin/",
            "kotlinx/coroutines/",
            "com/fasterxml/aalto/",
            "com/google/gson/",
        )

        /** Message bundles and runtime configuration; IDE actions, settings sync, images and schemas are not needed. */
        private val RESOURCE_DIRECTORIES = Regex("(messages|misc|kotlin)/.*")

        /** Module and plugin descriptors, which declare the extension points. */
        private val MODULE_DESCRIPTOR = Regex("(intellij\\.[^/]+|META-INF/[^/]+)\\.xml")

        /**
         * A module descriptor the formatter reads ([ModuleDescriptorIndex]). The plugins' root descriptors are not:
         * every plugin jar has one under the same name, `META-INF/plugin.xml`, so the slim jar could keep only one.
         */
        fun isModuleDescriptor(path: String) = MODULE_DESCRIPTOR.matches(path) && path != "META-INF/plugin.xml"

        private val CLASS_LOAD = Regex("""\[class,load] (\S+) source: (?:jar:)?file:.*\.jar""")

        private fun packageOf(classPath: String) = classPath.substringBeforeLast('/', "")

        private fun loadedClasses(logDirectory: File): Set<String> =
            logDirectory.listFiles { f -> f.name.endsWith(".log") }.orEmpty()
                .flatMap { log -> log.readLines().mapNotNull { CLASS_LOAD.find(it)?.groupValues?.get(1) } }
                .map { it.replace('.', '/') }
                .toSet()
    }
}
