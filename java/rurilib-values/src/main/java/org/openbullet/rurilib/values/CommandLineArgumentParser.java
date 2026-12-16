package org.openbullet.rurilib.values;

import java.util.ArrayList;
import java.util.List;

/** Text tokenizer. Each segment has independent quoting and escaping. */
public final class CommandLineArgumentParser {
    private CommandLineArgumentParser() {}

    public static String[] parse(String segment) {
        return parseMany(segment);
    }

    public static String[] parseMany(String... segments) {
        var result = new ArrayList<String>();
        for (String segment : segments) {
            if (segment != null) appendTokens(segment, result);
        }
        return result.toArray(String[]::new);
    }

    private static void appendTokens(String segment, List<String> result) {
        var token = new StringBuilder();
        char quote = 0;
        boolean started = false;
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                    continue;
                }
                if (c == '\\' && i + 1 < segment.length()) {
                    char next = segment.charAt(i + 1);
                    if (next == quote || next == '\\') {
                        c = next;
                        i++;
                    }
                }
                token.append(c);
            } else if (c == '"' || c == '\'') {
                quote = c;
                started = true;
            } else if (Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == '\u0085') {
                // .NET Char.IsWhiteSpace includes non-breaking spaces and NEXT LINE.
                if (started) result.add(token.toString());
                token.setLength(0);
                started = false;
            } else {
                token.append(c);
                started = true;
            }
        }
        if (started) result.add(token.toString());
    }
}
