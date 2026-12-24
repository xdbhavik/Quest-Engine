package com.questengine.shared.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.BodyTooLargeException;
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
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits the size of a request body. Saving a draft sends a whole graph, as JSON, and gets more room than everything
 * else; any other content type on that route gets the default. nginx sets the same limits by path; these hold when the
 * backend is reached without it.
 *
 * <p>Registered by {@link BodySizeConfig}, which keeps it out of the web test slice, where the settings are not loaded.
 */
class BodySizeFilter extends OncePerRequestFilter {

    /** frontend/nginx.conf matches the same path. */
    private static final Pattern DRAFT = Pattern.compile("/api/roadmaps/[^/]+/draft");

    private final long defaultLimit;
    private final long draftLimit;
    private final ObjectMapper json;

    BodySizeFilter(QuestEngineProperties properties, ObjectMapper json) {
        this.defaultLimit = properties.requestSize().defaultMax().toBytes();
        this.draftLimit = properties.requestSize().draftMax().toBytes();
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long limit = limit(request);
        long declared = request.getContentLengthLong();
        if (declared > limit) {
            refuse(response);
            return;
        }
        try {
            // A declared length is all the container will read. Without one, the bytes are counted as they arrive.
            chain.doFilter(declared < 0 ? new LimitedRequest(request, limit) : request, response);
        } catch (IOException | ServletException | RuntimeException ex) {
            // Spring MVC handles its own. This covers a filter that reads the body before MVC does.
            if (response.isCommitted() || !BodyTooLargeException.isCauseOf(ex)) {
                throw ex;
            }
            refuse(response);
        }
    }

    private long limit(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean savesDraft = "PUT".equals(request.getMethod()) && DRAFT.matcher(path).matches()
                && isJson(request.getContentType());
        return savesDraft ? draftLimit : defaultLimit;
    }

    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
        } catch (InvalidMediaTypeException ex) {
            return false;
        }
    }

    private void refuse(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), BodyTooLargeException.error());
    }

    private static final class LimitedRequest extends HttpServletRequestWrapper {

        private final long limit;
        private ServletInputStream stream;

        LimitedRequest(HttpServletRequest request, long limit) {
            super(request);
            this.limit = limit;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                stream = new LimitedStream(super.getInputStream(), limit);
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(getInputStream(),
                    encoding == null ? StandardCharsets.ISO_8859_1 : Charset.forName(encoding)));
        }
    }

    private static final class LimitedStream extends ServletInputStream {

        private final ServletInputStream source;
        private final long limit;
        private long count;

        LimitedStream(ServletInputStream source, long limit) {
            this.source = source;
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int next = source.read();
            if (next >= 0) {
                counted(1);
            }
            return next;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = source.read(buffer, offset, length);
            if (read > 0) {
                counted(read);
            }
            return read;
        }

        private void counted(int bytes) throws BodyTooLargeException {
            count += bytes;
            if (count > limit) {
                throw new BodyTooLargeException();
            }
        }

        @Override
        public int available() throws IOException {
            return source.available();
        }

        @Override
        public boolean isFinished() {
            return source.isFinished();
        }

        @Override
        public boolean isReady() {
            return source.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            source.setReadListener(listener);
        }
    }
}
