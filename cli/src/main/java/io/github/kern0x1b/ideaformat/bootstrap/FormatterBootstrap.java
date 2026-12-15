package io.github.kern0x1b.ideaformat.bootstrap;

import com.intellij.core.JavaCoreApplicationEnvironment;
import com.intellij.core.JavaCoreProjectEnvironment;
import com.intellij.mock.MockProject;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.impl.PsiDocumentManagerBase;
import com.intellij.util.ui.EDT;
import lombok.experimental.UtilityClass;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import static io.github.kern0x1b.ideaformat.bootstrap.BootstrapLogger.debug;

/**
 * Bootstrap class for initializing a minimal IntelliJ Platform environment for standalone formatting.
 *
 * <p>This class sets up all necessary services, extension points, and language support
 * required to use IntelliJ's code formatting engine without a full IDE installation.
 * </p>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * // Initialize once at application startup
 * FormatterBootstrap.initialize();
 *
 * // Get the project for service access
 * Project project = FormatterBootstrap.getProject();
 *
 * // Format code using StandaloneFormatter
 * String formatted = StandaloneFormatter.formatCode(code, "MyClass.java");
 *
 * }</pre>
 *
 * @see io.github.kern0x1b.ideaformat.core.StandaloneFormatter
 * @see ServicesRegistrar
 * @see LanguageExtensionsRegistrar
 */
@UtilityClass
public class FormatterBootstrap {

    private static final String COMPONENT = "Bootstrap";

    private static volatile MockProject project;

    // The thread the platform takes for its event dispatch thread, where it makes document and PSI changes. The IDE
    // declares its AWT event thread so (EDT.updateEdt); a formatter needs no AWT, so its own thread is declared.
    private static final ExecutorService EVENT_DISPATCH = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("idea-format event dispatch").daemon().factory());

    // The platform log goes to the debug output (PlatformLogger), not to stderr
    static {
        Logger.setFactory(PlatformLogger::new);
    }

    /**
     * Starts the platform for standalone formatting: a headless application and project with the extension points
     * and registry keys of the module descriptors, the services formatting needs and every supported language.
     *
     * <p>Thread-safe and idempotent.</p>
     *
     * @throws IllegalStateException if the platform cannot be started
     */
    public static synchronized void initialize() {
        if (project != null) {
            return;
        }
        debug(COMPONENT, "Starting");
        dispatch(() -> {
            EDT.updateEdt();
            return null;
        });
        // no cancellation checks: nothing can cancel a run
        System.setProperty("idea.ProcessCanceledException", "disabled");
        // no IDE configuration to read (early-access registry, disabled plugins): a directory that does not exist, as
        // the Kotlin compiler sets up the same core environment (IdeaStandaloneExecutionSetup)
        if (System.getProperty("idea.config.path") == null) {
            System.setProperty("idea.config.path", "some/non/existent/path");
        }
        try {
            var descriptors = ModuleDescriptors.read();
            descriptors.registerRegistryKeys();
            var rootDisposable = Disposer.newDisposable("StandaloneFormatter");
            // not in unit test mode: the platform's checks for tests (random recomputation of cached values among
            // them) stay off
            var environment = new JavaCoreApplicationEnvironment(rootDisposable, false);
            var application = environment.getApplication();
            // before the project: its document manager takes the commit processor when it is created
            ServicesRegistrar.registerApplicationServices(application, descriptors);
            var mockProject = new JavaCoreProjectEnvironment(rootDisposable, environment).getProject();
            descriptors.registerExtensionPoints(application.getExtensionArea(), mockProject.getExtensionArea());
            ServicesRegistrar.registerProjectServices(mockProject, descriptors);
            LanguageExtensionsRegistrar.registerAll(environment);
            // every edit commits its document when it is done; the IDE's commit in the background, as one types,
            // has nothing to do here
            ((PsiDocumentManagerBase) PsiDocumentManager.getInstance(mockProject)).disableBackgroundCommit(rootDisposable);
            project = mockProject;
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to initialize standalone formatter", e);
        }
        debug(COMPONENT, "Started");
    }

    /**
     * Runs an action on the platform's event dispatch thread and returns its result; what it throws is thrown here.
     *
     * @throws IllegalStateException if the thread is interrupted while it waits
     */
    public static <T> T onEventDispatchThread(Supplier<T> action) {
        return EDT.isCurrentThreadEdt() ? action.get() : dispatch(action);
    }

    private static <T> T dispatch(Supplier<T> action) {
        try {
            return EVENT_DISPATCH.submit(action::get).get();
        } catch (ExecutionException e) {
            switch (e.getCause()) {
                case RuntimeException failure -> throw failure;
                case Error failure -> throw failure;
                default -> throw new IllegalStateException(e.getCause());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the event dispatch thread", e);
        }
    }

    /**
     * Returns the project formatting runs in.
     *
     * @throws IllegalStateException if {@link #initialize()} has not run
     */
    public static Project getProject() {
        var current = project;
        if (current == null) {
            throw new IllegalStateException("FormatterBootstrap not initialized. Call initialize() first.");
        }
        return current;
    }
}
