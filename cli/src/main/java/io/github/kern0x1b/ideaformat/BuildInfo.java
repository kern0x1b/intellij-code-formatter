package io.github.kern0x1b.ideaformat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * The version of the formatter and the build of the IntelliJ platform it runs, as the build wrote them into
 * {@code build.properties}.
 */
public record BuildInfo(String version, String intellijBuild) {

    public static BuildInfo read() {
        try (var stream = BuildInfo.class.getResourceAsStream("build.properties")) {
            if (stream == null) {
                throw new IllegalStateException("build.properties is missing from the class path");
            }
            var properties = new Properties();
            properties.load(stream);
            return new BuildInfo(properties.getProperty("version"), properties.getProperty("intellij.build"));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read build.properties", e);
        }
    }
}
