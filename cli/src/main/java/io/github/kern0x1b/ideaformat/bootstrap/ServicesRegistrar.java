package io.github.kern0x1b.ideaformat.bootstrap;

import com.intellij.codeInsight.ExternalAnnotationsManager;
import com.intellij.formatting.Formatter;
import com.intellij.formatting.FormattingProgressCallbackFactory;
import com.intellij.ide.todo.TodoConfiguration;
import com.intellij.mock.MockApplication;
import com.intellij.mock.MockProject;
import com.intellij.openapi.application.TransactionGuard;
import com.intellij.openapi.application.TransactionGuardImpl;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.pom.PomModel;
import com.intellij.pom.tree.TreeAspect;
import com.intellij.psi.codeStyle.AppCodeStyleSettingsManager;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.codeStyle.CodeStyleSchemes;
import com.intellij.psi.codeStyle.CodeStyleSettingsService;
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider;
import com.intellij.psi.codeStyle.ProjectCodeStyleSettingsManager;
import com.intellij.psi.impl.DocumentCommitProcessor;
import io.github.kern0x1b.ideaformat.services.codestyle.CodeStyleSchemesService;
import io.github.kern0x1b.ideaformat.services.codestyle.CodeStyleSettingsProvider;
import io.github.kern0x1b.ideaformat.services.editor.NoEditorFactory;
import io.github.kern0x1b.ideaformat.services.formatting.FormattingProgressCallbackService;
import io.github.kern0x1b.ideaformat.services.todo.StandaloneTodoConfiguration;
import lombok.experimental.UtilityClass;
import org.jetbrains.kotlin.cli.jvm.compiler.MockExternalAnnotationsManager;

import static io.github.kern0x1b.ideaformat.bootstrap.BootstrapLogger.debug;

/**
 * The services formatting needs on top of those the platform's core environments register for parsing and PSI: the
 * implementations the IDE declares where they work without one, and headless ones where the IDE's need its UI or its
 * settings storage. All are created on first use.
 */
@UtilityClass
class ServicesRegistrar {

    private static final String COMPONENT = "Services";

    static void registerApplicationServices(MockApplication application, ModuleDescriptors descriptors) {
        descriptors.registerDeclaredServices(application, false, Formatter.class, AppCodeStyleSettingsManager.class,
                DocumentCommitProcessor.class);
        application.registerService(CodeStyleSettingsService.class, CodeStyleSettingsProvider.class);
        // The Java comment formatter reads it to keep multi-line TODO comments indented
        application.registerService(TodoConfiguration.class, StandaloneTodoConfiguration.class);
        application.registerService(CodeStyleSchemes.class, CodeStyleSchemesService.class);
        LanguageCodeStyleSettingsProvider.mockLanguageCodeStyleSettingsProviderService(
                (type, instance) -> registerAnyService(application, type, instance));
        application.registerService(EditorFactory.class, NoEditorFactory.class);
        application.registerService(FormattingProgressCallbackFactory.class, FormattingProgressCallbackService.class);
        application.registerService(TransactionGuard.class, TransactionGuardImpl.class);
        debug(COMPONENT, "Application services registered");
    }

    static void registerProjectServices(MockProject project, ModuleDescriptors descriptors) {
        descriptors.registerDeclaredServices(project, true, CodeStyleManager.class,
                ProjectCodeStyleSettingsManager.class, PomModel.class);
        project.registerService(TreeAspect.class);
        // Java reads type annotations through it (a multi-catch type, for one); the Kotlin compiler's, as it runs the
        // same core environment, has none to add
        project.registerService(ExternalAnnotationsManager.class, MockExternalAnnotationsManager.class);
        debug(COMPONENT, "Project services registered");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void registerAnyService(MockApplication application, Class<?> type, Object instance) {
        application.registerService((Class) type, instance);
    }
}
