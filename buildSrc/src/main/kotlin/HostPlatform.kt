/**
 * The platform the build runs on. A native executable is built for this platform only: GraalVM does not
 * cross-compile.
 */
object HostPlatform {
    /** The native executable's file name: `native-image` adds `.exe` on Windows. */
    val executableName = if (System.getProperty("os.name").startsWith("Windows")) "idea-format.exe" else "idea-format"
}
