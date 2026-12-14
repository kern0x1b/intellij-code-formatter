package io.github.kern0x1b.ideaformat.cli;

import io.github.kern0x1b.ideaformat.bootstrap.LanguageExtensionsRegistrar;
import io.github.kern0x1b.ideaformat.cli.HookPayload.EditedFile;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

/**
 * The PostToolUse hook of Claude Code and Codex ({@code idea-format hook}): formats the lines the agent just changed.
 *
 * <p>Silent by contract: nothing is written to stdout or stderr and the exit code is always 0, because a hook that
 * prints is shown to the model and costs tokens. Every problem is one line in the hook log instead.</p>
 */
public final class HookCommand {

    private HookCommand() {
    }

    /** The hook log: {@code ${XDG_STATE_HOME:-$HOME/.local/state}/idea-format/hook.log}. */
    public static Path defaultLogFile() {
        var stateHome = nonEmptyEnvironment("XDG_STATE_HOME");
        var home = nonEmptyEnvironment("HOME");
        var base = stateHome != null
                ? Path.of(stateHome)
                : Path.of(home != null ? home : System.getProperty("user.home"), ".local", "state");
        return base.resolve("idea-format").resolve("hook.log");
    }

    /**
     * Reads the hook JSON from stdin and formats the edited lines.
     *
     * @param stdin   the hook JSON
     * @param logFile where the problems are logged
     * @return always 0
     */
    public static int run(BufferedReader stdin, Path logFile) {
        String json;
        try {
            json = stdin.lines().collect(Collectors.joining("\n"));
        } catch (UncheckedIOException e) {
            log(logFile, "cannot read hook JSON from stdin: " + e.getCause());
            return 0;
        }
        return run(json, logFile);
    }

    /**
     * Formats the edited lines named by a hook JSON text.
     *
     * @param json    the hook JSON
     * @param logFile where the problems are logged
     * @return always 0
     */
    public static int run(String json, Path logFile) {
        var originalOut = System.out;
        var originalErr = System.err;
        var silent = new PrintStream(OutputStream.nullOutputStream(), false, StandardCharsets.UTF_8);
        System.setOut(silent);
        System.setErr(silent);
        try {
            formatEdits(json, logFile);
        } catch (Throwable e) {
            log(logFile, "unexpected failure: " + e);
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return 0;
    }

    private static void formatEdits(String json, Path logFile) {
        HookPayload payload;
        try {
            payload = HookPayload.parse(json);
        } catch (IllegalArgumentException e) {
            log(logFile, "cannot parse hook JSON from stdin: " + e.getMessage());
            return;
        }
        for (var edited : payload.files()) {
            if (LanguageExtensionsRegistrar.getLanguageGroupForFile(edited.path()) == null) {
                continue;
            }
            var file = payload.cwd().resolve(edited.path()).toAbsolutePath().normalize();
            if (!Files.isRegularFile(file)) {
                // a patch that deleted or moved the file away has nothing left to format
                if (!payload.fromPatch()) {
                    log(logFile, file + ": edited file not found");
                }
                continue;
            }
            try {
                formatChangedLines(file, edited, payload.cwd());
            } catch (FormatterFailure e) {
                log(logFile, e.getMessage());
            } catch (IOException | InterruptedException | RuntimeException e) {
                log(logFile, file + ": " + e.getMessage());
            }
        }
    }

    /** Formats the lines of one file that differ from HEAD, or the whole file when git does not know it. */
    private static void formatChangedLines(Path file, EditedFile edited, Path cwd)
            throws IOException, InterruptedException {
        var directory = file.getParent();
        var name = file.getFileName().toString();
        if (edited.movedFrom() != null && formatMovedFile(file, edited.movedFrom(), cwd)) {
            return;
        }
        // a repository without a commit has no HEAD to compare with: its files are all new
        var hasHead = git(directory, "rev-parse", "--verify", "--quiet", "HEAD").exitCode() == 0;
        if (hasHead && git(directory, "ls-files", "--error-unmatch", "--", name).exitCode() == 0) {
            var diff = git(directory, "diff", "--no-color", "--no-ext-diff", "--no-renames", "--src-prefix=a/",
                    "--dst-prefix=b/", "--relative", "-U0", "HEAD", "--", name);
            if (diff.exitCode() != 0) {
                throw new IOException("git diff failed (exit " + diff.exitCode() + ")");
            }
            if (!diff.text().isEmpty()) {
                formatDiff(file, diff.text());
            }
        } else {
            formatWholeFile(file);
        }
    }

    /**
     * A file a Codex patch moved: compares it with the committed content of the old path.
     *
     * @return false when the old path has no committed content (the moved file is then formatted completely)
     */
    private static boolean formatMovedFile(Path moved, String previousPath, Path cwd)
            throws IOException, InterruptedException {
        var previous = previousPath;
        var workingDirectoryPrefix = cwd.toAbsolutePath().normalize() + "/";
        if (previous.startsWith(workingDirectoryPrefix)) {
            previous = previous.substring(workingDirectoryPrefix.length());
        }
        var committed = git(cwd.toAbsolutePath().normalize(), "show", "HEAD:./" + previous);
        if (committed.exitCode() != 0) {
            return false;
        }
        var committedFile = Files.createTempFile("idea-format-old", "");
        try {
            Files.write(committedFile, committed.output());
            // exit status 1 means "the files differ"; a larger one is a real failure
            var diff = git(moved.getParent(), "diff", "--no-index", "--no-color", "--no-ext-diff", "--src-prefix=a/",
                    "--dst-prefix=b/", "-U0", "--", committedFile.toString(), moved.getFileName().toString());
            if (diff.exitCode() > 1) {
                throw new IOException("git diff failed for the moved file (exit " + diff.exitCode() + ")");
            }
            if (!diff.text().isEmpty()) {
                formatDiff(moved, diff.text());
            }
        } finally {
            Files.deleteIfExists(committedFile);
        }
        return true;
    }

    /**
     * Formats the changed lines described by a unified diff. The diff names the file relative to its directory, but
     * the formatter reads files from the working directory, so the name in the diff is replaced by the absolute path.
     */
    private static void formatDiff(Path file, String diff) throws IOException {
        var absoluteHeader = Matcher.quoteReplacement("+++ b/" + file);
        var absoluteDiff = diff.replaceFirst("(?m)^\\+\\+\\+ .*$", absoluteHeader);
        runFormatter(new String[]{"--diff"}, new StringReader(absoluteDiff));
    }

    private static void formatWholeFile(Path file) throws IOException {
        runFormatter(new String[]{file.toString()}, new StringReader(""));
    }

    /**
     * Runs the formatter of this JVM. Its error output is the reason; it names the file itself.
     *
     * @throws FormatterFailure when the formatter does not finish with exit code 0
     */
    private static void runFormatter(String[] arguments, Reader stdin) throws IOException {
        var errors = new ByteArrayOutputStream();
        var err = new PrintStream(errors, true, StandardCharsets.UTF_8);
        var status = new FormatterCli(new PrintStream(OutputStream.nullOutputStream(), false, StandardCharsets.UTF_8), err)
                .run(arguments, new BufferedReader(stdin));
        if (status != FormatterCli.EXIT_OK) {
            var reason = errors.toString(StandardCharsets.UTF_8).strip();
            throw new FormatterFailure(reason.isEmpty() ? "formatter exit " + status : reason);
        }
    }

    private record GitOutput(int exitCode, byte[] output) {
        String text() {
            return new String(output, StandardCharsets.UTF_8);
        }
    }

    private static GitOutput git(Path directory, String... arguments) throws IOException, InterruptedException {
        var command = new ArrayList<String>();
        command.add("git");
        command.addAll(List.of(arguments));
        var process = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        process.getOutputStream().close();
        var output = process.getInputStream().readAllBytes();
        return new GitOutput(process.waitFor(), output);
    }

    /** Formatter failure whose message already names the file. */
    private static final class FormatterFailure extends IOException {
        FormatterFailure(String message) {
            super(message);
        }
    }

    private static String nonEmptyEnvironment(String name) {
        var value = System.getenv(name);
        return value == null || value.isEmpty() ? null : value;
    }

    /** Appends one line to the hook log; a log that cannot be written is not reported, the hook stays silent. */
    static void log(Path logFile, String message) {
        try {
            Files.createDirectories(logFile.toAbsolutePath().getParent());
            Files.writeString(logFile,
                    Instant.now() + " " + message.replace('\r', ' ').replace('\n', ' ') + "\n",
                    StandardCharsets.UTF_8, CREATE, APPEND);
        } catch (IOException | RuntimeException e) {
            // nothing else may be written: the hook output is seen by the model
        }
    }
}
