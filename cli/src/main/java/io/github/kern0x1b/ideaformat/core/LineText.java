package io.github.kern0x1b.ideaformat.core;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.util.LineSeparator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Line separators and line numbers in source text. The IntelliJ platform works on LF only, so
 * {@link StandaloneFormatter} formats the text with LF separators and gives it its own separators back.
 */
final class LineText {

    /** The offset where a 1-based line of an LF-only text starts. */
    static int lineStart(String text, int line) {
        var offset = StringUtil.lineColToOffset(text, line - 1, 0);
        return offset < 0 ? text.length() : offset;
    }

    /** The offset where a 1-based line of an LF-only text ends, before its line feed. */
    static int lineEnd(String text, int line) {
        var nextLine = text.indexOf('\n', lineStart(text, line));
        return nextLine < 0 ? text.length() : nextLine;
    }

    /** The separator of the text as the IDE detects it (the first one), or the system's for a single line. */
    static String separatorOf(String text) {
        var separator = StringUtil.detectSeparators(text);
        return (separator != null ? separator : LineSeparator.getSystemLineSeparator()).getSeparatorString();
    }

    /** The text with LF separators only. */
    static String withLineFeeds(String text) {
        return StringUtil.convertLineSeparators(text);
    }

    /** The LF-only text with the given separator. */
    static String withSeparator(String text, String separator) {
        return StringUtil.convertLineSeparators(text, separator);
    }

    /** One line of a text: its content and the separator that ends it ({@code ""} for an unterminated last line). */
    private record Line(String content, String ending) {
    }

    private static List<Line> split(String text) {
        var lines = new ArrayList<Line>();
        var start = 0;
        for (var i = 0; i < text.length(); i++) {
            var c = text.charAt(i);
            if (c == '\r' || c == '\n') {
                var end = c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n' ? i + 2 : i + 1;
                lines.add(new Line(text.substring(start, i), text.substring(i, end)));
                start = end;
                i = end - 1;
            }
        }
        if (start < text.length()) {
            lines.add(new Line(text.substring(start), ""));
        }
        return lines;
    }

    /** True when the text uses more than one kind of line separator. */
    static boolean hasMixedEndings(String text) {
        return split(text).stream().map(Line::ending).filter(ending -> !ending.isEmpty()).distinct().count() > 1;
    }

    /**
     * Gives a range-formatted text its line separators back: lines before and after the changed block keep the
     * separator they had in {@code original}; the lines of the changed block get the most common separator.
     *
     * @param formatted the formatted text, with LF separators only
     */
    static String restoreMixedEndings(String original, String formatted) {
        var before = split(original);
        var after = split(formatted);
        var limit = Math.min(before.size(), after.size());
        var head = 0;
        while (head < limit && before.get(head).content().equals(after.get(head).content())) {
            head++;
        }
        var tail = 0;
        while (tail < limit - head
                && before.get(before.size() - 1 - tail).content().equals(after.get(after.size() - 1 - tail).content())) {
            tail++;
        }
        var counts = new HashMap<String, Integer>();
        before.stream().map(Line::ending).filter(ending -> !ending.isEmpty()).forEach(ending -> counts.merge(ending, 1, Integer::sum));
        var common = counts.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse("\n");
        var result = new StringBuilder();
        for (var i = 0; i < after.size(); i++) {
            var line = after.get(i);
            String ending;
            if (i < head) {
                ending = before.get(i).ending();
            } else if (i >= after.size() - tail) {
                ending = before.get(before.size() - (after.size() - i)).ending();
            } else {
                ending = line.ending().isEmpty() ? "" : common;
            }
            result.append(line.content()).append(ending);
        }
        return result.toString();
    }
}
