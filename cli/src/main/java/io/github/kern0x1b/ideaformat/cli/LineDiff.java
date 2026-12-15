package io.github.kern0x1b.ideaformat.cli;

import com.intellij.util.diff.Diff;
import com.intellij.util.diff.FilesTooBigForDiffException;

import java.util.List;

/**
 * Line-based difference between two texts, reported as hunks over the first text: the platform's {@link Diff}, the
 * one the IDE compares texts with.
 */
public final class LineDiff {

    /**
     * A changed region.
     *
     * @param originalStart  1-based first line of the region in the original text; for a pure insertion
     *                       the line before which the new lines would appear
     * @param originalCount  number of original lines in the region (0 for a pure insertion)
     * @param formattedCount number of lines that replace them
     */
    public record Hunk(int originalStart, int originalCount, int formattedCount) {
    }

    /** Returns the hunks that turn {@code original} into {@code formatted}; empty if the texts are equal. */
    public static List<Hunk> hunks(String original, String formatted) {
        var originalLines = original.split("\n", -1);
        var formattedLines = formatted.split("\n", -1);
        try {
            var changes = Diff.buildChanges(originalLines, formattedLines);
            return changes == null ? List.of()
                    : changes.toList().stream().map(change -> new Hunk(change.line0 + 1, change.deleted, change.inserted)).toList();
        } catch (FilesTooBigForDiffException e) {
            // too big for a line-exact diff: the whole text is one changed region
            return List.of(new Hunk(1, originalLines.length, formattedLines.length));
        }
    }
}
