package com.intelligentallocator.security;

import com.intelligentallocator.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Caps request bodies by counting the bytes that really arrive. The Content-Length header can be absent (a chunked upload) or a lie, so
 * checking it alone would let one client stream gigabytes into server memory. No JSON request in this API comes near {@link #MAX_JSON_BYTES};
 * the document upload has its own, larger limit (the configured file size plus 1 MB for the multipart framing).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class BodyLimitFilter extends OncePerRequestFilter {
    public static final long MAX_JSON_BYTES = 2_000_000L;
    private final long uploadLimit;

    public BodyLimitFilter(AppProperties props) { this.uploadLimit = props.upload().maxBytes() + 1_000_000L; }

    /** Thrown from the request stream; the exception handler turns it (wherever it was wrapped) into a 413. */
    public static class RequestTooLargeException extends IOException {
        public RequestTooLargeException() { super("request body is too large"); }
    }

    public static boolean causedByTooLarge(Throwable t) {
        for (int depth = 0; t != null && depth < 12; depth++, t = t.getCause()) if (t instanceof RequestTooLargeException) return true;
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        boolean upload = "POST".equals(request.getMethod()) && "/api/me/documents".equals(request.getRequestURI());
        long limit = upload ? uploadLimit : MAX_JSON_BYTES;
        if (request.getContentLengthLong() > limit) {
            response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            response.setContentType("application/json");
            response.getWriter().write("{\"detail\":\"The request is too large.\"}");
            return;
        }
        chain.doFilter(new CountingRequest(request, limit), response);
    }

    private static final class CountingRequest extends HttpServletRequestWrapper {
        private final long limit;
        private ServletInputStream stream;

        CountingRequest(HttpServletRequest request, long limit) {
            super(request);
            this.limit = limit;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) stream = new Counting(super.getInputStream(), limit);
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String enc = getCharacterEncoding();
            Charset cs = enc == null ? StandardCharsets.UTF_8 : Charset.forName(enc);
            return new BufferedReader(new InputStreamReader(getInputStream(), cs));
        }
    }

    private static final class Counting extends ServletInputStream {
        private final ServletInputStream in;
        private final long limit;
        private long seen;

        Counting(ServletInputStream in, long limit) {
            this.in = in;
            this.limit = limit;
        }

        private void count(long n) throws IOException {
            if (n > 0 && (seen += n) > limit) throw new RequestTooLargeException();
        }

        @Override public int read() throws IOException {
            int b = in.read();
            if (b >= 0) count(1);
            return b;
        }

        @Override public int read(byte[] buffer, int off, int len) throws IOException {
            int n = in.read(buffer, off, len);
            if (n > 0) count(n);
            return n;
        }

        @Override public boolean isFinished() { return in.isFinished(); }
        @Override public boolean isReady() { return in.isReady(); }
        @Override public void setReadListener(ReadListener listener) { in.setReadListener(listener); }
    }
}
