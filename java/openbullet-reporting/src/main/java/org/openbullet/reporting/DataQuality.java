package org.openbullet.reporting;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;

/** Local structural checks. Only counts, issue codes and record positions leave the parser. */
public final class DataQuality {
    public enum Issue { EMPTY, DUPLICATE, WIDTH, QUOTE, HEADER, CONTROL, KEYS, JSON, UTF8, NO_DATA }
    public record Finding(int record, Issue issue, int firstOccurrence) {}
    public record Result(String format, int records, int duplicates, int emptyFields, int errors,
                         List<Finding> examples) {
        public Result { examples = List.copyOf(examples); }
    }

    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private final Map<Object, Integer> seen = new HashMap<>();
    private final List<Finding> examples = new ArrayList<>();
    private int records, duplicates, empty, errors, values;
    private int width = -1;
    private Set<?> keys;

    private DataQuality() {}

    public static Result inspect(Path file, char separator, boolean header) throws IOException {
        var name = file.getFileName().toString();
        String format = name.substring(name.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        if (!Set.of("TXT", "CSV", "JSON").contains(format) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected a regular CSV, TXT or JSON file");
        byte[] bytes;
        try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = in.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) throw new IOException("Input too large");
        var audit = new DataQuality();
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            switch (format) {
                case "CSV" -> audit.csv(text, separator, header);
                case "TXT" -> {
                    var lines = text.lines().iterator();
                    while (lines.hasNext()) {
                        var line = lines.next();
                        if (line.chars().filter(c -> c == 9).count() >= 400_000) throw new IOException("Too many fields");
                        audit.row(Arrays.asList(line.split("\t", -1)), false, false);
                    }
                }
                case "JSON" -> audit.json(text);
            }
            if (audit.records == 0 && audit.errors == 0) audit.issue(0, Issue.NO_DATA);
        } catch (CharacterCodingException malformed) {
            audit.issue(0, Issue.UTF8);
        }
        return new Result(format, audit.records, audit.duplicates, audit.empty, audit.errors, audit.examples);
    }

    private void issue(int record, Issue issue) {
        if (issue == Issue.EMPTY) empty++;
        else errors++;
        if (examples.size() < 100) examples.add(new Finding(record, issue, 0));
        else if (issue == Issue.JSON) examples.set(99, new Finding(record, issue, 0));
    }

    private void accept(Object value) {
        var first = seen.putIfAbsent(value, records);
        if (first != null) {
            duplicates++;
            if (examples.size() < 100) examples.add(new Finding(records, Issue.DUPLICATE, first));
        }
    }

    private void limit(int amount) throws IOException {
        values += amount;
        if (records > 100_000 || values > 400_000) throw new IOException("Too many records or values");
    }

    private void row(List<String> cells, boolean header, boolean badQuote) throws IOException {
        if (!header) records++;
        limit(cells.size());
        if (width < 0) width = cells.size();
        boolean wrongWidth = cells.size() != width;
        if (wrongWidth) issue(records, Issue.WIDTH);
        if (badQuote) issue(records, Issue.QUOTE);
        if (header && new HashSet<>(cells).size() != cells.size()) issue(0, Issue.HEADER);
        for (String cell : cells) {
            if (cell.isBlank()) issue(records, Issue.EMPTY);
            if (cell.chars().anyMatch(c -> c < 32 && c != '\t' && c != '\n' && c != '\r'))
                issue(records, Issue.CONTROL);
        }
        if (!header && !badQuote && !wrongWidth) accept(cells);
    }

    private void csv(String text, char separator, boolean header) throws IOException {
        if (",;\t".indexOf(separator) < 0) throw new IllegalArgumentException("Invalid separator");
        var cells = new ArrayList<String>();
        var field = new StringBuilder();
        boolean quoted = false, closed = false, bad = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c != '"') field.append(c);
                else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else {
                    quoted = false;
                    closed = true;
                }
            } else if (c == separator || c == '\n' || c == '\r') {
                cells.add(field.toString());
                if (cells.size() > 400_000) throw new IOException("Too many fields");
                field.setLength(0);
                closed = false;
                if (c != separator) {
                    if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    row(cells, header, bad);
                    cells = new ArrayList<>();
                    header = bad = false;
                }
            } else if (c == '"' && field.isEmpty() && !closed) {
                quoted = true;
            } else {
                bad |= closed || c == '"';
                field.append(c);
            }
        }
        if (quoted || closed || !field.isEmpty() || !cells.isEmpty()) {
            cells.add(field.toString());
            row(cells, header, bad || quoted);
        }
    }

    private record NumberLiteral(String text) {}

    private void json(String text) throws IOException {
        try (var reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(Strictness.STRICT);
            if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                reader.beginArray();
                while (reader.hasNext()) jsonRow(reader);
                reader.endArray();
            } else if (reader.peek() == JsonToken.BEGIN_OBJECT) jsonRow(reader);
            else { issue(0, Issue.JSON); return; }
            if (reader.peek() != JsonToken.END_DOCUMENT) issue(0, Issue.JSON);
        } catch (com.google.gson.stream.MalformedJsonException | java.io.EOFException | IllegalStateException malformed) {
            issue(records, Issue.JSON);
        }
    }

    private void jsonRow(JsonReader reader) throws IOException {
        records++;
        int before = errors;
        Object value = value(reader, 0);
        boolean validKeys = before == errors;
        if (value instanceof Map<?, ?> map) {
            if (keys == null) keys = map.keySet();
            else if (!keys.equals(map.keySet())) issue(records, Issue.KEYS);
        }
        if (validKeys) accept(value);
    }

    private Object value(JsonReader reader, int depth) throws IOException {
        limit(1);
        if (depth > 64) throw new IOException("Excessive nesting");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                reader.beginObject();
                var map = new HashMap<String, Object>();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (key.isBlank() || map.containsKey(key)) issue(records, Issue.KEYS);
                    map.put(key, value(reader, depth + 1));
                }
                reader.endObject();
                if (map.isEmpty()) issue(records, Issue.EMPTY);
                yield map;
            }
            case BEGIN_ARRAY -> {
                reader.beginArray();
                var list = new ArrayList<>();
                while (reader.hasNext()) list.add(value(reader, depth + 1));
                reader.endArray();
                if (list.isEmpty()) issue(records, Issue.EMPTY);
                yield list;
            }
            case STRING -> {
                String string = reader.nextString();
                if (string.isBlank()) issue(records, Issue.EMPTY);
                yield string;
            }
            case NUMBER -> new NumberLiteral(reader.nextString());
            case BOOLEAN -> reader.nextBoolean();
            case NULL -> { reader.nextNull(); issue(records, Issue.EMPTY); yield null; }
            default -> throw new IllegalStateException("Unexpected JSON token");
        };
    }
}
