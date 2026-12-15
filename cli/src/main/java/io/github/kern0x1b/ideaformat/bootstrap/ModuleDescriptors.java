package io.github.kern0x1b.ideaformat.bootstrap;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.mock.MockComponentManager;
import com.intellij.openapi.extensions.DefaultPluginDescriptor;
import com.intellij.openapi.extensions.impl.ExtensionsAreaImpl;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.util.registry.Registry;
import com.intellij.openapi.util.registry.RegistryKeyDescriptor;
import org.jdom.Element;
import org.jdom.JDOMException;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.kern0x1b.ideaformat.bootstrap.BootstrapLogger.debug;

/**
 * The declarations of the IntelliJ module descriptors ({@code intellij.*.xml} and {@code META-INF/*.xml} in the
 * platform jars): their extension points and registry keys. Reading them, instead of keeping a list of names here,
 * makes a platform upgrade bring its own declarations, including the implementations of the services it declares.
 *
 * <p>Only declarations are read, from the descriptors that the build lists in {@value #INDEX}: the platform's own
 * plugin loader resolves every include of every module, which costs most of a second at each start. The extensions
 * themselves are registered by {@link LanguageExtensionsRegistrar} and {@link ServicesRegistrar}.</p>
 */
final class ModuleDescriptors {

    private static final String COMPONENT = "Descriptors";
    // the names of the descriptors, one a line, as META-INF/services lists providers
    static final String INDEX = "META-INF/idea-format/module-descriptors";
    private static final String PROJECT_AREA = "IDEA_PROJECT";
    // the descriptors declare their extension points in the namespace of the platform's core plugin
    private static final DefaultPluginDescriptor PLATFORM = new DefaultPluginDescriptor(PluginManagerCore.CORE_ID);

    private final List<Element> applicationExtensionPoints = new ArrayList<>();
    private final List<Element> projectExtensionPoints = new ArrayList<>();
    private final Map<String, RegistryKeyDescriptor> registryKeys = new HashMap<>();
    // service interface -> the implementation the IDE uses, for the application and for a project
    private final Map<String, String> applicationServices = new HashMap<>();
    private final Map<String, String> projectServices = new HashMap<>();

    /**
     * Reads the descriptors the index lists, every copy the class loader has of each.
     *
     * @throws UncheckedIOException  if a descriptor cannot be read
     * @throws IllegalStateException if the index is missing or a descriptor is malformed
     */
    static ModuleDescriptors read() {
        var descriptors = new ModuleDescriptors();
        var loader = ModuleDescriptors.class.getClassLoader();
        try {
            for (var name : index(loader)) {
                for (var copies = loader.getResources(name); copies.hasMoreElements(); ) {
                    try (var stream = copies.nextElement().openStream()) {
                        descriptors.readDescriptor(stream, name);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the module descriptors", e);
        }
        debug(COMPONENT, descriptors.applicationExtensionPoints.size() + descriptors.projectExtensionPoints.size()
                + " extension points, " + descriptors.registryKeys.size() + " registry keys");
        return descriptors;
    }

    /**
     * The names of the descriptors the index lists.
     *
     * @throws IllegalStateException if the index is missing
     */
    static List<String> index(ClassLoader loader) throws IOException {
        try (var stream = loader.getResourceAsStream(INDEX)) {
            if (stream == null) {
                throw new IllegalStateException("The module descriptor index " + INDEX + " is missing");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank())
                    .toList();
        }
    }

    /** Registers the extension points that the core environments have not registered already. */
    void registerExtensionPoints(ExtensionsAreaImpl applicationArea, ExtensionsAreaImpl projectArea) {
        register(applicationArea, applicationExtensionPoints);
        register(projectArea, projectExtensionPoints);
    }

    /** Gives the registry the declared keys with their defaults, as the IDE does when it loads its plugins. */
    void registerRegistryKeys() {
        Registry.Companion.setContributedKeys(registryKeys);
        Registry.Companion.markAsLoaded();
    }

    /**
     * Registers the implementation the descriptors declare for each service, as the IDE registers it: created on
     * first use, with the application or the project passed to its constructor.
     *
     * @throws IllegalStateException if a service is not declared or its implementation is missing
     */
    void registerDeclaredServices(MockComponentManager container, boolean projectLevel, Class<?>... serviceInterfaces) {
        var declared = projectLevel ? projectServices : applicationServices;
        for (var serviceInterface : serviceInterfaces) {
            var implementation = declared.get(serviceInterface.getName());
            if (implementation == null) {
                throw new IllegalStateException("No module descriptor declares " + serviceInterface.getName());
            }
            registerService(container, serviceInterface, implementation);
        }
    }

    private static <T> void registerService(MockComponentManager container, Class<T> serviceInterface,
                                            String implementation) {
        try {
            container.registerService(serviceInterface,
                    Class.forName(implementation, false, serviceInterface.getClassLoader()).asSubclass(serviceInterface));
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("The declared implementation of " + serviceInterface.getName()
                    + " is missing: " + implementation, e);
        }
    }

    // a module and the module that includes its descriptor both declare its extension points: each is taken once
    private static void register(ExtensionsAreaImpl area, List<Element> extensionPoints) {
        var byName = new LinkedHashMap<String, Element>();
        for (var extensionPoint : extensionPoints) {
            var name = qualifiedName(extensionPoint);
            if (!area.hasExtensionPoint(name)) {
                byName.putIfAbsent(name, extensionPoint);
            }
        }
        area.registerExtensionPoints(PLATFORM, List.copyOf(byName.values()));
    }

    private static String qualifiedName(Element extensionPoint) {
        var qualifiedName = extensionPoint.getAttributeValue("qualifiedName");
        return qualifiedName != null ? qualifiedName
                : PLATFORM.getPluginId().getIdString() + "." + extensionPoint.getAttributeValue("name");
    }

    private void readDescriptor(InputStream stream, String descriptorName) throws IOException {
        Element root;
        try {
            root = JDOMUtil.load(stream);
        } catch (JDOMException e) {
            throw new IllegalStateException("Malformed module descriptor " + descriptorName, e);
        }
        for (var group : root.getChildren("extensionPoints")) {
            for (var extensionPoint : group.getChildren("extensionPoint")) {
                var projectLevel = PROJECT_AREA.equals(extensionPoint.getAttributeValue("area"));
                (projectLevel ? projectExtensionPoints : applicationExtensionPoints).add(extensionPoint);
            }
        }
        for (var extensions : root.getChildren("extensions")) {
            readServices(extensions.getChildren("applicationService"), applicationServices);
            readServices(extensions.getChildren("projectService"), projectServices);
            for (var registryKey : extensions.getChildren("registryKey")) {
                var key = registryKey.getAttributeValue("key");
                registryKeys.put(key, new RegistryKeyDescriptor(key,
                        registryKey.getAttributeValue("defaultValue", ""),
                        registryKey.getAttributeValue("description", ""),
                        Boolean.parseBoolean(registryKey.getAttributeValue("restartRequired")),
                        Boolean.parseBoolean(registryKey.getAttributeValue("overrides")),
                        null, descriptorName));
            }
        }
    }

    /**
     * The services as the IDE resolves them: the headless implementation where there is one, a declaration that
     * overrides replacing the one before, and none of those for a remote client of a split IDE.
     */
    private static void readServices(List<Element> declarations, Map<String, String> services) {
        for (var service : declarations) {
            if ("remote".equals(service.getAttributeValue("client"))) {
                continue;
            }
            var implementation = service.getAttributeValue("headlessImplementation",
                    service.getAttributeValue("serviceImplementation"));
            var serviceInterface = service.getAttributeValue("serviceInterface", implementation);
            if (implementation == null) {
                continue;
            }
            if (Boolean.parseBoolean(service.getAttributeValue("overrides"))) {
                services.put(serviceInterface, implementation);
            } else {
                services.putIfAbsent(serviceInterface, implementation);
            }
        }
    }
}
