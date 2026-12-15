package io.github.kern0x1b.ideaformat.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The files one PostToolUse event of an agent edited: Claude Code's Edit, Write and MultiEdit ({@code tool_input.file_path})
 * or Codex's apply_patch ({@code tool_input.command}, the patch text).
 *
 * @param cwd       the working directory of the agent; a relative path is resolved against it
 * @param files     the edited files, in the order they were named
 * @param fromPatch true for a patch: a file the patch deleted or moved away is skipped instead of reported
 */
record HookPayload(Path cwd, List<EditedFile> files, boolean fromPatch) {

    private static final String ADD_FILE = "*** Add File: ";
    private static final String UPDATE_FILE = "*** Update File: ";
    private static final String MOVE_TO = "*** Move to: ";

    /**
     * @param path      the file as the event names it
     * @param movedFrom for a patch's {@code *** Move to:}, the path the file had before the move; otherwise null
     */
    record EditedFile(String path, String movedFrom) {
    }

    /**
     * @param json the hook JSON; an empty text is an event without files
     * @throws IllegalArgumentException if the text is not one JSON object
     */
    static HookPayload parse(String json) {
        var root = json.isBlank() ? new JsonObject() : object(json);
        var cwd = stringField(root, "cwd");
        var workingDirectory = cwd.isEmpty() ? Path.of("").toAbsolutePath() : Path.of(cwd);
        var toolInput = root.get("tool_input") instanceof JsonObject object ? object : new JsonObject();
        var filePath = stringField(toolInput, "file_path");
        if (!filePath.isEmpty()) {
            return new HookPayload(workingDirectory, List.of(new EditedFile(filePath, null)), false);
        }
        return new HookPayload(workingDirectory, parsePatch(stringField(toolInput, "command")), true);
    }

    /** The files named by {@code *** Add File:}, {@code *** Update File:} and {@code *** Move to:} lines. */
    private static List<EditedFile> parsePatch(String patch) {
        var files = new ArrayList<EditedFile>();
        var lastUpdated = "";
        for (var line : patch.split("\n")) {
            if (line.startsWith(ADD_FILE)) {
                files.add(new EditedFile(line.substring(ADD_FILE.length()), null));
            } else if (line.startsWith(UPDATE_FILE)) {
                lastUpdated = line.substring(UPDATE_FILE.length());
                files.add(new EditedFile(lastUpdated, null));
            } else if (line.startsWith(MOVE_TO) && !files.isEmpty()) {
                var movedFrom = lastUpdated.isEmpty() ? null : lastUpdated;
                files.set(files.size() - 1, new EditedFile(line.substring(MOVE_TO.length()), movedFrom));
            }
        }
        return files;
    }

    private static JsonObject object(String json) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        if (root instanceof JsonObject object) {
            return object;
        }
        throw new IllegalArgumentException("hook JSON is not an object");
    }

    private static String stringField(JsonObject object, String name) {
        return object.get(name) instanceof JsonPrimitive value && value.isString() ? value.getAsString() : "";
    }
}
