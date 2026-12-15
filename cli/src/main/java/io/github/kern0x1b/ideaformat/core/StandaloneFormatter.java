package io.github.kern0x1b.ideaformat.core;

import com.intellij.application.options.CodeStyle;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.impl.DocumentImpl;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiManager;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.impl.PsiDocumentManagerBase;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.util.LocalTimeCounter;
import io.github.kern0x1b.ideaformat.bootstrap.BootstrapLogger;
import io.github.kern0x1b.ideaformat.bootstrap.FormatterBootstrap;
import io.github.kern0x1b.ideaformat.config.CodeStyleLoader;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static com.intellij.openapi.application.ApplicationManager.getApplication;
import static io.github.kern0x1b.ideaformat.bootstrap.FormatterBootstrap.getProject;
import static io.github.kern0x1b.ideaformat.bootstrap.FormatterBootstrap.initialize;

/**
 * Formats source code with IntelliJ IDEA's formatting engine in a minimal headless platform: the
 * {@link CodeStyleManager} of the IDE, the pre-format processors of each language, and the code style in force.
 * The supported files are those of {@link SupportedLanguage}.
 *
 * <pre>{@code
 * String formatted = StandaloneFormatter.formatCode("public class Test{void method(){}}", "Test.java");
 * String range = StandaloneFormatter.formatCodeRange(code, "Test.java", 1, 5); // 1-based lines
 * }</pre>
 *
 * @see CodeStyleLoader
 * @see FormattingException
 */
@UtilityClass
public class StandaloneFormatter {

    private static final String COMPONENT = "Formatter";

    /** A 1-based, inclusive range of lines. */
    public record LineRange(int start, int end) {
        public LineRange {
            if (start < 1 || end < start) {
                throw new IllegalArgumentException("Invalid line range " + start + "-" + end);
            }
        }
    }

    /**
     * Formats the given source code with the code style currently loaded into the project.
     *
     * @param code     the source code to format
     * @param fileName the filename used to detect file type (e.g., "MyClass.java")
     * @return the formatted source code
     * @throws FormattingException if formatting fails due to parsing errors or unsupported file type
     */
    public static String formatCode(@NotNull String code, @NotNull String fileName) throws FormattingException {
        return formatText(code, fileName, List.of(), null);
    }

    /**
     * Formats a line range with the code style currently loaded into the project; everything outside the
     * range is left untouched.
     *
     * @param startLine the starting line number (1-based, inclusive)
     * @param endLine   the ending line number (1-based, inclusive)
     * @throws FormattingException if formatting fails due to parsing errors or invalid line range
     */
    public static String formatCodeRange(@NotNull String code,
                                         @NotNull String fileName,
                                         int startLine,
                                         int endLine) throws FormattingException {
        return formatText(code, fileName, List.of(new LineRange(startLine, endLine)), null);
    }

    /**
     * Formats the code with explicitly given settings, e.g. the project style overlaid with {@code .editorconfig}.
     *
     * @param ranges line ranges to format; empty formats the whole file
     * @throws FormattingException if formatting fails
     */
    public static String format(@NotNull String code,
                                @NotNull String fileName,
                                @NotNull List<LineRange> ranges,
                                @NotNull CodeStyleSettings settings) throws FormattingException {
        return formatText(code, fileName, ranges, settings);
    }

    private static String formatText(String code, String fileName, List<LineRange> ranges,
                                     CodeStyleSettings settings) throws FormattingException {
        initialize();

        BootstrapLogger.debug(COMPONENT, "Formatting: " + fileName + " " + ranges);

        try {
            var originalSeparator = LineText.separatorOf(code);
            var text = LineText.withLineFeeds(code);

            text = reformat(text, fileName, ranges, settings);
            if (!ranges.isEmpty() && LineText.hasMixedEndings(code)) {
                // lines outside the formatted ranges keep their own separators
                return LineText.restoreMixedEndings(code, text);
            }
            return LineText.withSeparator(text, originalSeparator);
        } catch (RuntimeException e) {
            // the platform reports what it cannot parse or format with unchecked exceptions
            BootstrapLogger.warn(COMPONENT, "Formatting failed for " + fileName, e);
            throw new FormattingException("Formatting failed: " + e, e);
        }
    }

    /**
     * Formats the whole text (no ranges) or its line ranges, as the IDE's Reformat Code does: the formatter of the
     * language with its pre- and post-format processors, on a file with a document, which the platform keeps in sync
     * with the tree.
     */
    private static String reformat(String text, String fileName, List<LineRange> ranges, CodeStyleSettings settings)
            throws FormattingException {
        var project = getProject();
        var fileType = SupportedLanguage.of(fileName)
                .orElseThrow(() -> new FormattingException("Unsupported file type: " + fileName))
                .fileType();
        // a file as the IDE opens one: its document and its tree are those the platform finds for it. The text is
        // already decoded (from UTF-8), so its charset is given, not looked for in the content
        var file = new LightVirtualFile(fileName, fileType, text, StandardCharsets.UTF_8, LocalTimeCounter.currentTime());
        var psiFile = Objects.requireNonNull(PsiManager.getInstance(project).findFile(file), fileName);
        var document = (DocumentImpl) FileDocumentManager.getInstance().getDocument(file);
        var documents = (PsiDocumentManagerBase) PsiDocumentManager.getInstance(project);
        // The IDE's document manager hears every document through the editor event multicaster, as does its collector
        // of the changes a commit replays: a formatting model that edits the document (properties, YAML, a range)
        // then has its tree updated on commit
        document.addDocumentListener(documents);
        document.addDocumentListener(documents.new PriorityEventCollector());
        var textRanges = ranges.isEmpty() ? List.of(psiFile.getTextRange()) : ranges.stream()
                .map(range -> new TextRange(LineText.lineStart(text, range.start()), LineText.lineEnd(text, range.end())))
                .toList();
        return edit(project, settings, "Reformat Code", () -> {
            CodeStyleManager.getInstance(project).reformatText(psiFile, textRanges);
            documents.doPostponedOperationsAndUnblockDocument(document);
            documents.commitDocument(document);
            // The IDE strips the trailing spaces of the changed lines when it saves a document (its default "Changed"
            // mode), keeping those the language's filters mark as significant; a standalone run never saves.
            document.stripTrailingSpaces(project, true, null);
            documents.commitDocument(document);
            return document.getText();
        });
    }

    /**
     * Runs an edit as the IDE runs one: on the event dispatch thread, where the platform makes its document and PSI
     * changes, in a command and a write action, with the settings in force (they are thread-local, so they are set
     * around the edit).
     */
    private static <T> T edit(Project project, CodeStyleSettings settings, String name, Supplier<T> action) {
        var effective = settings != null ? settings : CodeStyleLoader.currentSettings();
        return FormatterBootstrap.onEventDispatchThread(() -> {
            var result = new AtomicReference<T>();
            CodeStyle.runWithLocalSettings(project, effective, () -> CommandProcessor.getInstance().executeCommand(project,
                    () -> getApplication().runWriteAction(() -> result.set(action.get())), name, null));
            return result.get();
        });
    }
}
