package com.baba.idempotency;

import jakarta.servlet.http.Part;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal multipart/form-data parser over an already-buffered body.
 *
 * <p>The idempotency filter reads the request body to hash it, which
 * consumes the container's input stream, so the container can no longer
 * parse the parts itself. This parser produces {@link Part} instances
 * from the buffered bytes instead, and the request wrapper serves them
 * through {@code getParts()}/{@code getPart(String)} exactly where
 * Spring's {@code StandardServletMultipartResolver} looks for them.
 *
 * <p>Parsing follows RFC 7578 closely enough for browser/FormData
 * bodies: parts are split on the boundary delimiter, headers end at the
 * first blank line, and the CRLF immediately before a delimiter belongs
 * to the delimiter, not to the part body.
 */
final class MultipartBodyParser {

    private MultipartBodyParser() {
    }

    /** One parsed part: headers (lower-cased names) plus raw body bytes. */
    record ParsedPart(Map<String, List<String>> headers, byte[] body) {

        String header(String name) {
            List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
            return values == null || values.isEmpty() ? null : values.get(0);
        }

        String name() {
            return dispositionParameter("name");
        }

        String submittedFileName() {
            return dispositionParameter("filename");
        }

        String contentType() {
            return header("content-type");
        }

        private String dispositionParameter(String parameter) {
            String disposition = header("content-disposition");
            if (disposition == null) return null;
            for (String segment : disposition.split(";")) {
                String trimmed = segment.trim();
                int equals = trimmed.indexOf('=');
                if (equals <= 0) continue;
                if (!trimmed.substring(0, equals).trim().equalsIgnoreCase(parameter)) continue;
                String value = trimmed.substring(equals + 1).trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1)
                            .replace("\\\"", "\"").replace("\\\\", "\\");
                }
                return value;
            }
            return null;
        }

        Part toServletPart() {
            return new BufferedPart(this);
        }
    }

    /** Boundary from a Content-Type header, or null if absent. */
    static String boundaryOf(String contentType) {
        if (contentType == null) return null;
        for (String segment : contentType.split(";")) {
            String trimmed = segment.trim();
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("boundary=")) {
                String value = trimmed.substring("boundary=".length()).trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    static boolean isMultipart(String contentType) {
        return contentType != null
                && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }

    /**
     * Parses the body, or returns null when it is not a well-formed
     * multipart body for the given boundary (the caller then hashes the
     * raw bytes and lets downstream parsing report the problem).
     */
    static List<ParsedPart> parse(byte[] body, String boundary) {
        if (boundary == null || body == null) return null;
        byte[] delimiter = ("--" + boundary).getBytes(StandardCharsets.US_ASCII);
        List<ParsedPart> parts = new ArrayList<>();
        int cursor = indexOf(body, delimiter, 0);
        if (cursor < 0) return null;
        cursor += delimiter.length;
        while (true) {
            // After a delimiter: "--" ends the body, CRLF starts a part.
            if (matches(body, cursor, (byte) '-', (byte) '-')) {
                return parts;
            }
            if (matches(body, cursor, (byte) '\r', (byte) '\n')) {
                cursor += 2;
            } else if (cursor < body.length && body[cursor] == '\n') {
                cursor += 1;
            } else {
                return null;
            }
            int headerEnd = indexOf(body, new byte[]{'\r', '\n', '\r', '\n'}, cursor);
            int headerTerminator = 4;
            if (headerEnd < 0) {
                headerEnd = indexOf(body, new byte[]{'\n', '\n'}, cursor);
                headerTerminator = 2;
            }
            if (headerEnd < 0) return null;
            Map<String, List<String>> headers = parseHeaders(body, cursor, headerEnd);
            int bodyStart = headerEnd + headerTerminator;
            // The part body ends at CRLF + delimiter; that CRLF is the
            // delimiter's, so it is not part of the body. A delimiter
            // look-alike inside binary part content only counts when it
            // is followed by "--", a line break, or transport padding.
            int closingAt = -1;
            int closingLength = 0;
            for (int search = bodyStart; ; ) {
                int found = indexOf(body, delimiter, search);
                if (found < 0) break;
                int lineBreak = found >= 2 && body[found - 2] == '\r' && body[found - 1] == '\n'
                        ? 2 : (found >= 1 && body[found - 1] == '\n' ? 1 : 0);
                int after = found + delimiter.length;
                boolean terminates = lineBreak > 0 && (after >= body.length
                        || matches(body, after, (byte) '-', (byte) '-')
                        || matches(body, after, (byte) '\r', (byte) '\n')
                        || body[after] == '\n' || body[after] == ' ' || body[after] == '\t');
                if (terminates) {
                    closingAt = found - lineBreak;
                    closingLength = lineBreak + delimiter.length;
                    break;
                }
                search = found + 1;
            }
            if (closingAt < 0) return null;
            parts.add(new ParsedPart(headers, slice(body, bodyStart, closingAt)));
            cursor = closingAt + closingLength;
            // Skip optional transport padding before the line break / "--".
            while (cursor < body.length && (body[cursor] == ' ' || body[cursor] == '\t')) cursor++;
        }
    }

    private static Map<String, List<String>> parseHeaders(byte[] body, int start, int end) {
        String block = new String(body, start, end - start, StandardCharsets.UTF_8);
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (String line : block.split("\r\n|\n")) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            headers.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
        }
        return headers;
    }

    private static byte[] slice(byte[] body, int start, int end) {
        byte[] copy = new byte[end - start];
        System.arraycopy(body, start, copy, 0, copy.length);
        return copy;
    }

    private static boolean matches(byte[] body, int offset, byte first, byte second) {
        return offset + 1 < body.length && body[offset] == first && body[offset + 1] == second;
    }

    private static int indexOf(byte[] body, byte[] needle, int from) {
        outer:
        for (int i = Math.max(0, from); i <= body.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (body[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** In-memory {@link Part} backed by the buffered body. */
    private static final class BufferedPart implements Part {
        private final ParsedPart part;

        BufferedPart(ParsedPart part) {
            this.part = part;
        }

        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream(part.body());
        }

        @Override public String getContentType() { return part.contentType(); }
        @Override public String getName() { return part.name(); }
        @Override public String getSubmittedFileName() { return part.submittedFileName(); }
        @Override public long getSize() { return part.body().length; }

        @Override public void write(String fileName) throws IOException {
            Files.write(Path.of(fileName), part.body());
        }

        /** Nothing on disk to clean up; Spring calls this after the request. */
        @Override public void delete() {
        }

        @Override public String getHeader(String name) { return part.header(name); }

        @Override public Collection<String> getHeaders(String name) {
            List<String> values = part.headers().get(name.toLowerCase(Locale.ROOT));
            return values == null ? List.of() : List.copyOf(values);
        }

        @Override public Collection<String> getHeaderNames() {
            return List.copyOf(part.headers().keySet());
        }
    }
}
