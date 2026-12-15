package io.github.kern0x1b.ideaformat.core;

import com.intellij.ide.highlighter.HtmlFileType;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.ide.highlighter.XHtmlFileType;
import com.intellij.ide.highlighter.XmlFileType;
import com.intellij.json.JsonFileType;
import com.intellij.lang.properties.PropertiesFileType;
import com.intellij.openapi.fileTypes.LanguageFileType;
import org.jetbrains.kotlin.idea.KotlinFileType;
import org.jetbrains.yaml.YAMLFileType;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The languages the formatter supports: the one place that maps a file name to the IntelliJ file type that parses
 * and formats it. Everything that asks "is this file supported?" or "which file type is it?" asks here.
 */
public enum SupportedLanguage {
    JAVA(() -> JavaFileType.INSTANCE, "java"),
    KOTLIN(() -> KotlinFileType.INSTANCE, "kt", "kts"),
    XML(() -> XmlFileType.INSTANCE, "xml", "xsd", "xsl", "xslt", "wsdl", "fxml", "pom"),
    HTML(() -> HtmlFileType.INSTANCE, "html", "htm"),
    XHTML(() -> XHtmlFileType.INSTANCE, "xhtml"),
    JSON(() -> JsonFileType.INSTANCE, "json"),
    YAML(() -> YAMLFileType.YML, "yaml", "yml"),
    PROPERTIES(() -> PropertiesFileType.INSTANCE, "properties");

    // a supplier: a file type is created by its class initializer, which needs the platform to be set up
    private final Supplier<LanguageFileType> fileType;
    private final List<String> extensions;

    SupportedLanguage(Supplier<LanguageFileType> fileType, String... extensions) {
        this.fileType = fileType;
        this.extensions = List.of(extensions);
    }

    public LanguageFileType fileType() {
        return fileType.get();
    }

    public List<String> extensions() {
        return extensions;
    }

    /** The language of a file, by its extension (case-insensitive); empty for files the formatter does not support. */
    public static Optional<SupportedLanguage> of(String fileName) {
        var dot = fileName.lastIndexOf('.');
        var extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        return dot < 0 ? Optional.empty()
                : Arrays.stream(values()).filter(language -> language.extensions.contains(extension)).findFirst();
    }

    /** Whether the formatter supports the file, by its name. */
    public static boolean supports(String fileName) {
        return of(fileName).isPresent();
    }
}
