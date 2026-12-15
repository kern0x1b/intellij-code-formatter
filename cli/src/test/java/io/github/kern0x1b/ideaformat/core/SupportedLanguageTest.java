package io.github.kern0x1b.ideaformat.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Supported languages")
class SupportedLanguageTest {

    @Test
    @DisplayName("a file's language comes from its extension, in any case; other files have none")
    void languageByExtension() {
        assertEquals(Optional.of(SupportedLanguage.JAVA), SupportedLanguage.of("A.java"));
        assertEquals(Optional.of(SupportedLanguage.HTML), SupportedLanguage.of("INDEX.HTM"));
        assertEquals(Optional.of(SupportedLanguage.KOTLIN), SupportedLanguage.of("build.gradle.kts"));
        assertEquals(Optional.empty(), SupportedLanguage.of("Person.groovy"));
        assertEquals(Optional.empty(), SupportedLanguage.of("Makefile"));
        assertEquals(Optional.empty(), SupportedLanguage.of("dir.java/README"));
    }

    @Test
    @DisplayName("every language has a sample in profile, so the slim jar carries the classes that format it")
    void everyLanguageIsProfiled() throws IOException {
        try (var samples = Files.list(Path.of("profile"))) {
            var profiled = samples.map(path -> SupportedLanguage.of(path.getFileName().toString()))
                    .flatMap(Optional::stream).distinct().toList();
            for (var language : SupportedLanguage.values()) {
                assertTrue(profiled.contains(language), language + " has no sample in profile");
            }
        }
    }
}
