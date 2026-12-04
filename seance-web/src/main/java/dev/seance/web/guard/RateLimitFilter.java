package dev.seance.web.guard;

import dev.seance.web.api.ErrorResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Counts every POST to the expensive endpoints per Client_IP, before the body is read: {@code /api/verify} and
 * {@code /api/haunt} share one limiter, {@code /api/explain} has its own.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter verify;
    private final RateLimiter explain;

    public RateLimitFilter(RateLimiter verify, RateLimiter explain) {
        this.verify = verify;
        this.explain = explain;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimiter limiter = "POST".equalsIgnoreCase(request.getMethod()) ? limiterFor(path(request)) : null;
        if (limiter != null) {
            String client = ClientIpResolver.resolve(request.getRemoteAddr(), request.getHeaders("X-Forwarded-For"));
            if (limiter.tryAcquire(client) instanceof RateLimiter.Decision.Rejected rejected) {
                long seconds = rejected.retryAfterSeconds();
                ErrorResponses.write(response, 429, "Too many requests. Please wait " + seconds + " seconds.",
                        Map.of("Retry-After", Long.toString(seconds)));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private RateLimiter limiterFor(String path) {
        return switch (path) {
            case "/api/verify", "/api/haunt" -> verify;
            case "/api/explain" -> explain;
            default -> null;
        };
    }

    /** The request path without the context path and without {@code ;} parameters. */
    static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && uri.startsWith(context)) {
            uri = uri.substring(context.length());
        }
        int semicolon = uri.indexOf(';');
        return semicolon >= 0 ? uri.substring(0, semicolon) : uri;
    }
}
