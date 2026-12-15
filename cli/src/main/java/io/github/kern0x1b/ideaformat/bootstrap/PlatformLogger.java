package io.github.kern0x1b.ideaformat.bootstrap;

import com.intellij.openapi.diagnostic.Logger;
import org.apache.log4j.Level;

/**
 * The platform's log, shown only with {@code -Dformatter.debug=true}: its warnings and errors go to
 * {@link BootstrapLogger#debug}, its debug and info lines nowhere.
 *
 * <p>The standalone platform reports one error the IDE does not have, which does not change the formatted text: after
 * a bulk edit the document manager asks for a commit in the background, which only the IDE runs (the edit commits its
 * document itself). Printed by default, it would bury the formatter's own messages.</p>
 */
final class PlatformLogger extends Logger {

    private static final String COMPONENT = "Platform";

    private final String category;

    PlatformLogger(String category) {
        this.category = category;
    }

    @Override
    public boolean isDebugEnabled() {
        return false;
    }

    @Override
    public void debug(String message) {
    }

    @Override
    public void debug(Throwable t) {
    }

    @Override
    public void debug(String message, Throwable t) {
    }

    @Override
    public void info(String message) {
    }

    @Override
    public void info(String message, Throwable t) {
    }

    @Override
    public void warn(String message, Throwable t) {
        BootstrapLogger.debug(COMPONENT, "WARN " + category + ": " + message + (t == null ? "" : " (" + t + ")"));
    }

    @Override
    public void error(String message, Throwable t, String... details) {
        BootstrapLogger.debug(COMPONENT, "ERROR " + category + ": " + message + (t == null ? "" : " (" + t + ")"));
    }

    @Override
    public void setLevel(Level level) {
    }
}
