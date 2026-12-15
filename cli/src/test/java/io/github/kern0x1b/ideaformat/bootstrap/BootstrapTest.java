package io.github.kern0x1b.ideaformat.bootstrap;

import com.intellij.openapi.util.registry.Registry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

@DisplayName("Platform bootstrap")
class BootstrapTest {

    @Test
    @DisplayName("the registry keys the module descriptors declare are set, with their default values")
    void registryKeysAreSet() {
        FormatterBootstrap.initialize();

        // read by the Kotlin formatter, declared in intellij.kotlin.formatter.minimal.xml with defaultValue="false";
        // Registry.is(String) throws MissingResourceException for a key nobody declared
        assertFalse(Registry.is("kotlin.formatter.allowTrailingCommaOnCallSite"));
    }
}
