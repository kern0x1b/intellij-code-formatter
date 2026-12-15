package io.github.kern0x1b.ideaformat.bootstrap;

import com.intellij.application.options.HtmlLanguageCodeStyleSettingsProvider;
import com.intellij.application.options.XmlLanguageCodeStyleSettingsProvider;
import com.intellij.core.CoreApplicationEnvironment;
import com.intellij.formatting.FormattingModelBuilder;
import com.intellij.formatting.service.CoreFormattingService;
import com.intellij.formatting.service.FormattingService;
import com.intellij.html.embedding.BasicHtmlRawTextElementFactory;
import com.intellij.ide.JavaLanguageCodeStyleSettingsProvider;
import com.intellij.json.JsonFileTypeConverterFactory;
import com.intellij.json.JsonLanguage;
import com.intellij.json.JsonParserDefinition;
import com.intellij.json.formatter.JsonFormattingBuilderModel;
import com.intellij.json.formatter.JsonLanguageCodeStyleSettingsProvider;
import com.intellij.json.psi.JsonElementTypeConverterFactory;
import com.intellij.json.syntax.JsonLanguageDefinition;
import com.intellij.lang.Language;
import com.intellij.lang.LanguageASTFactory;
import com.intellij.lang.LanguageFormatting;
import com.intellij.lang.ParserDefinition;
import com.intellij.lang.html.HTMLLanguage;
import com.intellij.lang.html.HTMLParserDefinition;
import com.intellij.lang.html.HtmlFormattingModelBuilder;
import com.intellij.lang.html.HtmlRawTextElementFactoryImpl;
import com.intellij.lang.java.JavaFormattingModelBuilder;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.lang.properties.PropertiesLanguage;
import com.intellij.lang.properties.formatting.PropertiesFormattingModelBuilder;
import com.intellij.lang.properties.formatting.PropertiesStripTrailingSpacesFilterFactory;
import com.intellij.lang.properties.parsing.PropertiesParserDefinition;
import com.intellij.lang.properties.psi.impl.PropertiesASTFactory;
import com.intellij.lang.xhtml.XHTMLLanguage;
import com.intellij.lang.xhtml.XHTMLParserDefinition;
import com.intellij.lang.xhtml.XhtmlFormattingModelBuilder;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.lang.xml.XMLParserDefinition;
import com.intellij.lang.xml.XmlASTFactory;
import com.intellij.lang.xml.XmlFormattingModelBuilder;
import com.intellij.lang.xml.XmlSyntaxDefinitionExtension;
import com.intellij.openapi.editor.StripTrailingSpacesFilterFactory;
import com.intellij.platform.syntax.LanguageSyntaxDefinition;
import com.intellij.platform.syntax.psi.CommonElementTypeConverterFactory;
import com.intellij.platform.syntax.psi.ElementTypeConverterFactory;
import com.intellij.platform.syntax.psi.ElementTypeConverters;
import com.intellij.platform.syntax.psi.LanguageSyntaxDefinitions;
import com.intellij.psi.codeStyle.KeepTrailingSpacesOnEmptyLinesFilterFactory;
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider;
import com.intellij.psi.impl.source.codeStyle.FormatCommentsProcessor;
import com.intellij.psi.impl.source.codeStyle.PreFormatProcessor;
import com.intellij.psi.xml.XmlElementTypeConverterExtension;
import com.intellij.yaml.syntax.YamlSyntaxDefinitionExtension;
import io.github.kern0x1b.ideaformat.core.JsonTrailingCommaProcessor;
import io.github.kern0x1b.ideaformat.core.SupportedLanguage;
import org.jetbrains.kotlin.idea.KotlinLanguage;
import org.jetbrains.kotlin.idea.formatter.KotlinFormattingModelBuilder;
import org.jetbrains.kotlin.idea.formatter.KotlinLanguageCodeStyleSettingsProvider;
import org.jetbrains.kotlin.idea.formatter.KotlinPreFormatProcessor;
import org.jetbrains.kotlin.parsing.KotlinParserDefinition;
import org.jetbrains.yaml.YAMLLanguage;
import org.jetbrains.yaml.YAMLParserDefinition;
import org.jetbrains.yaml.YamlElementTypeConverterFactory;
import org.jetbrains.yaml.YamlFileElementTypeConverterFactory;
import org.jetbrains.yaml.formatter.YAMLFormattingModelBuilder;
import org.jetbrains.yaml.formatter.YamlStripTrailingSpacesFilterFactory;
import org.jetbrains.yaml.settingsSync.YAMLLanguageCodeStyleSettingsProvider;

import static io.github.kern0x1b.ideaformat.bootstrap.BootstrapLogger.debug;

/**
 * Registers what the platform needs to parse and format the {@link SupportedLanguage}s, through the API of the core
 * environment: their file types, parser definitions, AST factories, formatting model builders, code style providers,
 * pre-format processors and the filters that keep significant trailing spaces when a document is stripped. Each is the
 * extension the language's plugin descriptor registers in the IDE.
 *
 * <p>All of them at once, before the first code style settings exist: settings created earlier would lack the
 * language's own settings, and the platform caches the list of code style providers on first use.</p>
 */
final class LanguageExtensionsRegistrar {

    private static final String COMPONENT = "Languages";

    private final CoreApplicationEnvironment environment;

    private LanguageExtensionsRegistrar(CoreApplicationEnvironment environment) {
        this.environment = environment;
    }

    static void registerAll(CoreApplicationEnvironment environment) {
        var registrar = new LanguageExtensionsRegistrar(environment);
        environment.addExtension(FormattingService.EP_NAME, new CoreFormattingService());
        // an empty line keeps its indent when the code style says so
        environment.addExtension(StripTrailingSpacesFilterFactory.EXTENSION_POINT,
                new KeepTrailingSpacesOnEmptyLinesFilterFactory());
        // in the order of the enum: XML before the HTML built on it
        for (var language : SupportedLanguage.values()) {
            for (var extension : language.extensions()) {
                environment.registerFileType(language.fileType(), extension);
            }
            try {
                registrar.register(language);
            } catch (RuntimeException e) {
                throw new IllegalStateException("Failed to register " + language, e);
            }
            debug(COMPONENT, "Registered " + language);
        }
    }

    private void register(SupportedLanguage language) {
        switch (language) {
            case JAVA -> {
                // the Java core environment registers the parser and the Java element type converter
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, new JavaLanguageCodeStyleSettingsProvider());
                environment.addExplicitExtension(LanguageFormatting.INSTANCE, JavaLanguage.INSTANCE, new JavaFormattingModelBuilder());
                environment.addExtension(PreFormatProcessor.EP_NAME, new FormatCommentsProcessor());
                registerSyntax(JavaLanguage.INSTANCE, null);
            }
            case KOTLIN -> {
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, new KotlinLanguageCodeStyleSettingsProvider());
                registerParsing(KotlinLanguage.INSTANCE, new KotlinParserDefinition(), new KotlinFormattingModelBuilder());
                // in the order of intellij.kotlin.formatter.minimal.xml
                environment.addExtension(PreFormatProcessor.EP_NAME, new KotlinPreFormatProcessor());
                environment.addExtension(PreFormatProcessor.EP_NAME, new org.jetbrains.kotlin.idea.formatter.FormatCommentsProcessor());
            }
            case XML -> {
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, new XmlLanguageCodeStyleSettingsProvider());
                registerParsing(XMLLanguage.INSTANCE, new XMLParserDefinition(), new XmlFormattingModelBuilder());
                environment.addExplicitExtension(LanguageASTFactory.INSTANCE, XMLLanguage.INSTANCE, new XmlASTFactory());
                registerSyntax(XMLLanguage.INSTANCE, new XmlSyntaxDefinitionExtension(), new XmlElementTypeConverterExtension());
            }
            case HTML -> {
                // <script> and <style> bodies are raw text elements (intellij.xml.psi.impl.xml)
                environment.registerApplicationService(BasicHtmlRawTextElementFactory.class, new HtmlRawTextElementFactoryImpl());
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, new HtmlLanguageCodeStyleSettingsProvider());
                registerParsing(HTMLLanguage.INSTANCE, new HTMLParserDefinition(), new HtmlFormattingModelBuilder());
            }
            case XHTML ->
                    registerParsing(XHTMLLanguage.INSTANCE, new XHTMLParserDefinition(), new XhtmlFormattingModelBuilder());
            case JSON -> {
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, new JsonLanguageCodeStyleSettingsProvider());
                registerParsing(JsonLanguage.INSTANCE, new JsonParserDefinition(), new JsonFormattingBuilderModel());
                environment.addExtension(PreFormatProcessor.EP_NAME, new JsonTrailingCommaProcessor());
                registerSyntax(JsonLanguage.INSTANCE, new JsonLanguageDefinition(),
                        new JsonElementTypeConverterFactory(), new JsonFileTypeConverterFactory());
            }
            case YAML -> {
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, new YAMLLanguageCodeStyleSettingsProvider());
                registerParsing(YAMLLanguage.INSTANCE, new YAMLParserDefinition(), new YAMLFormattingModelBuilder());
                environment.addExtension(StripTrailingSpacesFilterFactory.EXTENSION_POINT, new YamlStripTrailingSpacesFilterFactory());
                registerSyntax(YAMLLanguage.INSTANCE, new YamlSyntaxDefinitionExtension(),
                        new YamlElementTypeConverterFactory(), new YamlFileElementTypeConverterFactory());
            }
            case PROPERTIES -> {
                environment.addExtension(LanguageCodeStyleSettingsProvider.EP_NAME, newNonPublicProvider(
                        "com.intellij.lang.properties.codeStyle.PropertiesLanguageCodeStyleSettingsProvider"));
                registerParsing(PropertiesLanguage.INSTANCE, new PropertiesParserDefinition(), new PropertiesFormattingModelBuilder());
                // Creates the key and value nodes the properties formatting model looks for; without it only the
                // separators are formatted and line breaks between properties are lost
                environment.addExplicitExtension(LanguageASTFactory.INSTANCE, PropertiesLanguage.INSTANCE, new PropertiesASTFactory());
                // the trailing spaces of a value are part of it
                environment.addExtension(StripTrailingSpacesFilterFactory.EXTENSION_POINT, new PropertiesStripTrailingSpacesFilterFactory());
            }
        }
    }

    private void registerParsing(Language language, ParserDefinition parser, FormattingModelBuilder formatter) {
        environment.registerParserDefinition(language, parser);
        environment.addExplicitExtension(LanguageFormatting.INSTANCE, language, formatter);
    }

    /**
     * The syntax-library parser of a language and the converters from its syntax element types to PSI types. The IDE
     * adds the converter of the element types every language shares (white space, comments) through a descriptor
     * registered for {@code any} language, which explicit extensions do not see: it is added here with the language's
     * own, and {@link ElementTypeConverters} composes them.
     */
    private void registerSyntax(Language language, LanguageSyntaxDefinition definition,
                                ElementTypeConverterFactory... converters) {
        if (definition != null) {
            environment.addExplicitExtension(LanguageSyntaxDefinitions.getINSTANCE(), language, definition);
        }
        for (var converter : converters) {
            environment.addExplicitExtension(ElementTypeConverters.getInstance(), language, converter);
        }
        environment.addExplicitExtension(ElementTypeConverters.getInstance(), language, new CommonElementTypeConverterFactory());
    }

    /** A provider whose class the plugin keeps package-private: created as the IDE creates it from the descriptor. */
    private static LanguageCodeStyleSettingsProvider newNonPublicProvider(String className) {
        try {
            var constructor = Class.forName(className).getDeclaredConstructor();
            constructor.setAccessible(true);
            return (LanguageCodeStyleSettingsProvider) constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create code style provider " + className, e);
        }
    }
}
