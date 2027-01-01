package com.baba.idempotency;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.Part;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Request wrapper that replays a body the idempotency filter already
 * read for hashing, so downstream code sees the request as if the
 * filter had never touched the stream:
 *
 * <ul>
 *   <li>{@code getInputStream()}/{@code getReader()} serve the buffered
 *       bytes (JSON and other raw bodies);</li>
 *   <li>{@code getParts()}/{@code getPart(String)} serve parts parsed
 *       from the buffered multipart body, because the container can no
 *       longer parse a consumed stream;</li>
 *   <li>form parameters are merged from the query string and an
 *       {@code application/x-www-form-urlencoded} body.</li>
 * </ul>
 *
 * <p>Bodies over the configured limit never reach this wrapper: the
 * filter rejects them with 413 instead of buffering unbounded input
 * (only for requests carrying an Idempotency-Key; the limit leaves
 * room for the largest legitimate body, a 10 MB receipt image).
 */
final class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {

    private final byte[] body;
    private final List<MultipartBodyParser.ParsedPart> parts; // null when not parsed multipart
    private boolean streamUsed;
    private boolean readerUsed;
    private Map<String, String[]> parameters;

    CachedBodyHttpServletRequest(HttpServletRequest request, byte[] body,
                                 List<MultipartBodyParser.ParsedPart> parts) {
        super(request);
        this.body = body;
        this.parts = parts;
    }

    @Override
    public ServletInputStream getInputStream() {
        if (readerUsed) throw new IllegalStateException("getReader() already called");
        streamUsed = true;
        InputStream source = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override public int read() throws IOException { return source.read(); }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                return source.read(b, off, len);
            }
            @Override public boolean isFinished() {
                try { return source.available() == 0; } catch (IOException e) { return true; }
            }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(ReadListener listener) {
                throw new IllegalStateException("Async reads are not supported");
            }
        };
    }

    @Override
    public BufferedReader getReader() {
        if (streamUsed) throw new IllegalStateException("getInputStream() already called");
        readerUsed = true;
        String encoding = getCharacterEncoding();
        Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
        InputStream source = new ByteArrayInputStream(body);
        return new BufferedReader(new InputStreamReader(source, charset));
    }

    @Override
    public Collection<Part> getParts() throws IOException, ServletException {
        if (parts == null) {
            throw new ServletException("Request body is not parseable multipart content");
        }
        List<Part> result = new ArrayList<>(parts.size());
        for (MultipartBodyParser.ParsedPart part : parts) result.add(part.toServletPart());
        return result;
    }

    @Override
    public Part getPart(String name) throws IOException, ServletException {
        if (parts == null) {
            throw new ServletException("Request body is not parseable multipart content");
        }
        for (MultipartBodyParser.ParsedPart part : parts) {
            if (name.equals(part.name())) return part.toServletPart();
        }
        return null;
    }

    @Override
    public String getParameter(String name) {
        String[] values = getParameterMap().get(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    @Override
    public Map<String, String[]> getParameterMap() {
        if (parameters != null) return parameters;
        Map<String, List<String>> merged = new LinkedHashMap<>();
        collectParameters(merged, getQueryString());
        String contentType = getContentType();
        if (contentType != null && contentType.toLowerCase().startsWith(
                "application/x-www-form-urlencoded")) {
            collectParameters(merged, new String(body, StandardCharsets.UTF_8));
        }
        Map<String, String[]> result = new LinkedHashMap<>();
        merged.forEach((name, values) -> result.put(name, values.toArray(String[]::new)));
        parameters = Collections.unmodifiableMap(result);
        return parameters;
    }

    @Override
    public java.util.Enumeration<String> getParameterNames() {
        return Collections.enumeration(getParameterMap().keySet());
    }

    @Override
    public String[] getParameterValues(String name) {
        return getParameterMap().get(name);
    }

    private static void collectParameters(Map<String, List<String>> into, String encoded) {
        if (encoded == null || encoded.isBlank()) return;
        for (String pair : encoded.split("&")) {
            if (pair.isEmpty()) continue;
            int equals = pair.indexOf('=');
            String name = decode(equals < 0 ? pair : pair.substring(0, equals));
            String value = decode(equals < 0 ? "" : pair.substring(equals + 1));
            into.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
        }
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return value;
        }
    }

    @Override
    public int getContentLength() {
        return body.length;
    }

    @Override
    public long getContentLengthLong() {
        return body.length;
    }
}
