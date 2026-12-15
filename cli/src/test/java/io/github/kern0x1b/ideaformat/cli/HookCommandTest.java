package io.github.kern0x1b.ideaformat.cli;

import io.github.kern0x1b.ideaformat.config.CodeStyleLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The PostToolUse hook: payloads of Claude Code and Codex, changed lines against untracked files, and the silence
 * contract (no output, exit code 0, one log line per problem).
 */
@DisplayName("Hook")
class HookCommandTest {

    private static final String EDITORCONFIG = "root = true\n\n[*]\nindent_style = space\nindent_size = 4\n";

    @TempDir
    Path workDir;

    private Path log;
    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    @BeforeEach
    void forgetPreviouslyLoadedStyle() {
        CodeStyleLoader.reset();
        log = workDir.resolve("state").resolve("hook.log");
    }

    /** Runs the hook with the test's own stdout and stderr, which must stay empty. */
    private int runHook(String json) {
        var originalOut = System.out;
        var originalErr = System.err;
        System.setOut(new PrintStream(stdout, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(stderr, true, StandardCharsets.UTF_8));
        try {
            var status = HookCommand.run(json, log);
            assertEquals("", stdout.toString(StandardCharsets.UTF_8), "stdout of the hook");
            assertEquals("", stderr.toString(StandardCharsets.UTF_8), "stderr of the hook");
            return status;
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
    }

    private String logText() throws IOException {
        return Files.exists(log) ? Files.readString(log, StandardCharsets.UTF_8) : "";
    }

    private static String claudeEdit(Path cwd, Path file) {
        return "{\"session_id\":\"s\",\"cwd\":\"" + cwd + "\",\"tool_name\":\"Edit\","
                + "\"tool_input\":{\"file_path\":\"" + file + "\",\"old_string\":\"x\",\"new_string\":\"y\"}}";
    }

    private static String codexPatch(Path cwd, String patch) {
        return "{\"cwd\":\"" + cwd + "\",\"tool_name\":\"apply_patch\",\"tool_input\":{\"command\":\""
                + patch.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"}}";
    }

    private Path repository(String name) throws IOException, InterruptedException {
        var repo = Files.createDirectories(workDir.resolve(name));
        Files.writeString(repo.resolve(".editorconfig"), EDITORCONFIG, StandardCharsets.UTF_8);
        git(repo, "init", "-q");
        return repo;
    }

    private void commitAll(Path repo) throws IOException, InterruptedException {
        git(repo, "add", "-A");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "-c", "commit.gpgsign=false",
                "commit", "-qm", "init");
    }

    private static void git(Path repo, String... arguments) throws IOException, InterruptedException {
        var command = new ArrayList<String>(List.of("git", "-C", repo.toString()));
        command.addAll(List.of(arguments));
        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        var output = process.getInputStream().readAllBytes();
        assertEquals(0, process.waitFor(), "git " + String.join(" ", arguments) + ": " + new String(output, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Claude Code payload: the edited file and the working directory")
    void parsesClaudeCodePayload() {
        var payload = HookPayload.parse(claudeEdit(Path.of("/work"), Path.of("/work/src/A.java")));

        assertEquals(Path.of("/work"), payload.cwd());
        assertFalse(payload.fromPatch());
        assertEquals(List.of(new HookPayload.EditedFile("/work/src/A.java", null)), payload.files());
    }

    @Test
    @DisplayName("Codex apply_patch payload: added, updated, moved and deleted files")
    void parsesCodexPatch() {
        var patch = "*** Begin Patch\n*** Add File: New.java\n+class New {}\n*** Update File: Old.java\n@@\n-a\n+b\n"
                + "*** Move to: Moved.java\n*** Delete File: Gone.java\n*** End Patch";
        var payload = HookPayload.parse(codexPatch(Path.of("/work"), patch));

        assertTrue(payload.fromPatch());
        assertEquals(List.of(
                new HookPayload.EditedFile("New.java", null),
                new HookPayload.EditedFile("Moved.java", "Old.java")), payload.files());
    }

    @Test
    @DisplayName("an empty hook JSON has no files and is not an error")
    void emptyPayloadHasNoFiles() {
        assertTrue(HookPayload.parse("").files().isEmpty());
        assertTrue(HookPayload.parse("{}").files().isEmpty());
        assertEquals(0, runHook(""));
    }

    @Test
    @DisplayName("only the lines changed against HEAD are formatted; the untouched line stays")
    void formatsOnlyChangedLines() throws Exception {
        var repo = repository("tracked");
        Files.writeString(repo.resolve("A.java"), "class A {\n    int  a ;\n    int  c ;\n}\n", StandardCharsets.UTF_8);
        commitAll(repo);
        Files.writeString(repo.resolve("A.java"), "class A {\n    int  a ;\n    int  b ;\n}\n", StandardCharsets.UTF_8);

        assertEquals(0, runHook(claudeEdit(repo, repo.resolve("A.java"))));

        assertEquals("class A {\n    int  a ;\n    int b;\n}\n", Files.readString(repo.resolve("A.java")));
        assertEquals("", logText());
    }

    @Test
    @DisplayName("a new untracked file is formatted completely")
    void formatsUntrackedFileCompletely() throws Exception {
        var repo = repository("untracked");
        Files.writeString(repo.resolve("N.java"), "class N{int  a ;}\n", StandardCharsets.UTF_8);

        assertEquals(0, runHook(claudeEdit(repo, repo.resolve("N.java"))));

        assertEquals("class N {\n    int a;\n}\n", Files.readString(repo.resolve("N.java")));
        assertEquals("", logText());
    }

    @Test
    @DisplayName("a file type the formatter does not know is skipped without a log line")
    void skipsUnsupportedType() throws Exception {
        var repo = repository("text");
        Files.writeString(repo.resolve("notes.txt"), "a  =  1\n", StandardCharsets.UTF_8);

        assertEquals(0, runHook(claudeEdit(repo, repo.resolve("notes.txt"))));

        assertEquals("a  =  1\n", Files.readString(repo.resolve("notes.txt")));
        assertEquals("", logText());
    }

    @Test
    @DisplayName("a file without a matching .editorconfig section is skipped and logged, never formatted with defaults")
    void missingStyleIsLogged() throws Exception {
        var repo = Files.createDirectories(workDir.resolve("no-style"));
        Files.writeString(repo.resolve("N.java"), "class N{int  a ;}\n", StandardCharsets.UTF_8);

        assertEquals(0, runHook(claudeEdit(repo, repo.resolve("N.java"))));

        assertEquals("class N{int  a ;}\n", Files.readString(repo.resolve("N.java")));
        assertTrue(logText().contains("no code style"), logText());
    }

    @Test
    @DisplayName("an edited file that does not exist is logged, exit code 0")
    void missingEditedFileIsLogged() throws Exception {
        var repo = repository("missing");

        assertEquals(0, runHook(claudeEdit(repo, repo.resolve("Missing.java"))));

        assertTrue(logText().contains("edited file not found"), logText());
    }

    @Test
    @DisplayName("garbage on stdin is logged, exit code 0")
    void unparsableJsonIsLogged() throws Exception {
        assertEquals(0, runHook("not json"));

        assertTrue(logText().contains("cannot parse hook JSON"), logText());
    }

    @Test
    @DisplayName("a Codex patch that deletes a file has nothing to format and logs nothing")
    void deletedFileInPatchIsSkipped() throws Exception {
        var repo = repository("deleted");
        var patch = "*** Begin Patch\n*** Delete File: Gone.java\n*** End Patch";

        assertEquals(0, runHook(codexPatch(repo, patch)));

        assertEquals("", logText());
    }

    @Test
    @DisplayName("a Codex move: only the lines the patch changed are formatted in the moved file")
    void formatsChangedLinesOfMovedFile() throws Exception {
        var repo = repository("moved");
        Files.writeString(repo.resolve("Old.java"), "class Old {\n    int  a ;\n    int  b ;\n}\n", StandardCharsets.UTF_8);
        commitAll(repo);
        Files.delete(repo.resolve("Old.java"));
        Files.writeString(repo.resolve("New.java"), "class Old {\n    int  a ;\n    int  b2 ;\n}\n", StandardCharsets.UTF_8);
        var patch = "*** Begin Patch\n*** Update File: Old.java\n*** Move to: New.java\n@@\n-    int  b ;\n+    int  b2 ;\n*** End Patch";

        assertEquals(0, runHook(codexPatch(repo, patch)));

        assertEquals("class Old {\n    int  a ;\n    int b2;\n}\n", Files.readString(repo.resolve("New.java")));
        assertEquals("", logText());
    }

    @Test
    @DisplayName("the JSON reader rejects text that is not one value")
    void jsonReaderRejectsGarbage() {
        assertThrows(IllegalArgumentException.class, () -> HookPayload.parse("{\"cwd\":\"/w\"} trailing"));
        assertThrows(IllegalArgumentException.class, () -> HookPayload.parse("[1,2]"));
    }
}
