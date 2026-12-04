package dev.seance.web.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class BodySizeLimitFilterTest {

    private static final int LIMIT = 131_072;

    /** A request that reports no Content-Length, like a chunked upload. */
    private static MockHttpServletRequest chunked(byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/translate") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }

            @Override
            public int getContentLength() {
                return -1;
            }
        };
        request.setContent(body);
        return request;
    }

    @Test
    void contentLengthOverTheLimitIsRejectedAtOnce() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/translate");
        request.setContent(new byte[LIMIT + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean();
        new BodySizeLimitFilter().doFilter(request, response, (req, res) -> called.set(true));
        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString())
                .isEqualTo("{\"error\":\"Request body is larger than 128 KB\",\"line\":0,\"column\":0}");
    }

    @Test
    void chunkedBodyOverTheLimitThrowsWhileRead() throws Exception {
        MockHttpServletRequest request = chunked(new byte[LIMIT + 10]);
        FilterChain chain = (ServletRequest req, jakarta.servlet.ServletResponse res) ->
                req.getInputStream().readAllBytes();
        assertThatThrownBy(() -> new BodySizeLimitFilter().doFilter(request, new MockHttpServletResponse(), chain))
                .isInstanceOf(BodyTooLargeException.class);
    }

    @Test
    void exactlyTheLimitIsAccepted() throws Exception {
        AtomicInteger read = new AtomicInteger();
        FilterChain chain = (req, res) -> read.set(req.getInputStream().readAllBytes().length);
        new BodySizeLimitFilter().doFilter(chunked(new byte[LIMIT]), new MockHttpServletResponse(), chain);
        assertThat(read).hasValue(LIMIT);

        MockHttpServletRequest withLength = new MockHttpServletRequest("POST", "/api/translate");
        withLength.setContent(new byte[LIMIT]);
        new BodySizeLimitFilter().doFilter(withLength, new MockHttpServletResponse(), chain);
        assertThat(read).hasValue(LIMIT);
    }

    @Test
    void readerIsLimitedToo() {
        FilterChain chain = (req, res) -> {
            char[] buffer = new char[8192];
            java.io.Reader reader = req.getReader();
            while (reader.read(buffer) >= 0) {
                // drain
            }
        };
        assertThatThrownBy(() -> new BodySizeLimitFilter().doFilter(chunked(new byte[LIMIT + 1]),
                new MockHttpServletResponse(), chain)).isInstanceOf(BodyTooLargeException.class);
    }
}
