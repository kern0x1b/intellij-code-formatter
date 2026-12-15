package io.github.kern0x1b.ideaformat.bootstrap;

import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeReflection;
import org.graalvm.nativeimage.hosted.RuntimeResourceAccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;

/**
 * What the platform does on a JVM that a native image must be told of when it is built; the tracing agent records the
 * rest (nativeImageTrace in the build).
 *
 * <ul>
 *     <li>A field of a platform class can be looked up by name: the platform makes its atomic fields with
 *     {@code VarHandle}s and reads code style settings field by field, neither of which the agent records. Every class
 *     the image holds keeps its fields.</li>
 *     <li>The module descriptors the index lists are in the image, every copy of each: {@link ModuleDescriptors} reads
 *     them.</li>
 * </ul>
 */
public final class PlatformFeature implements Feature {

    @Override
    public void beforeAnalysis(BeforeAnalysisAccess access) {
        access.registerSubtypeReachabilityHandler((analysis, type) -> registerFields(type), Object.class);
        var module = ModuleDescriptors.class.getModule();
        RuntimeResourceAccess.addResource(module, ModuleDescriptors.INDEX);
        try {
            for (var descriptor : ModuleDescriptors.index(PlatformFeature.class.getClassLoader())) {
                RuntimeResourceAccess.addResource(module, descriptor);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the module descriptor index", e);
        }
    }

    // the classes of the class path, not the JDK's
    private static void registerFields(Class<?> type) {
        if (type.getModule().isNamed()) {
            return;
        }
        Field[] fields;
        try {
            fields = type.getDeclaredFields();
        } catch (LinkageError e) {
            // a field type that is not on the class path: the class cannot be used either
            return;
        }
        RuntimeReflection.register(fields);
        // looking a field up resolves the types of all of them: an array type is in the image only where one is made
        for (var field : fields) {
            if (field.getType().isArray()) {
                RuntimeReflection.register(field.getType());
            }
        }
    }
}
