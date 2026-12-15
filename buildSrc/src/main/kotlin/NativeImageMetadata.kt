import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File

/**
 * The reflection metadata the tracing agent records ([NativeImage.metadata]), opened up to whole classes.
 *
 * The agent records which classes the platform takes apart by reflection, but of their members only those a test
 * reached. Which members the platform reaches depends on the data: a code style file sets its options through their
 * setters, with whatever options it names. So every class the platform reflects on gets all its constructors and public
 * methods, as on a JVM; its fields are already open to it (PlatformFeature). The JDK's classes stay as recorded: the
 * platform does not read them as data, and the test runner's own reflection reaches them too.
 */
object NativeImageMetadata {
    private const val FILE = "reachability-metadata.json"
    private val JDK_PACKAGES = listOf("java.", "javax.", "jdk.", "sun.", "com.sun.")

    fun openReflectedClasses(directory: File) {
        val file = directory.resolve(FILE)

        @Suppress("UNCHECKED_CAST")
        val metadata = JsonSlurper().parse(file) as MutableMap<String, Any?>

        @Suppress("UNCHECKED_CAST")
        val reflection = metadata["reflection"] as? List<MutableMap<String, Any?>> ?: return
        for (entry in reflection) {
            val type = entry["type"]
            if (type is String && JDK_PACKAGES.none(type::startsWith)) {
                entry["allDeclaredConstructors"] = true
                entry["allPublicMethods"] = true
            }
        }
        file.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(metadata)))
    }
}
