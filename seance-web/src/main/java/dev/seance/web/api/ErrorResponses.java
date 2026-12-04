package dev.seance.web.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Builds Error_Body responses, for the exception handler, the {@code /error} controller, and the filters. */
public final class ErrorResponses {

    public static final String SERVER_ERROR = "Something went wrong on our side. Please try again.";
    public static final String NOT_FOUND = "Not found";
    public static final String BODY_TOO_LARGE = "Request body is larger than 128 KB";
    public static final String UNSUPPORTED_MEDIA_TYPE = "Content-Type must be application/json";
    public static final String BAD_BODY = "Request body must be a JSON object with a string \"source\" field";

    private static final ObjectMapper JSON = new ObjectMapper();

    private ErrorResponses() {
    }

    /** Writes an Error_Body directly to the servlet response (used by filters, which run outside MVC). */
    public static void write(HttpServletResponse response, int status, String message, Map<String, String> headers)
            throws IOException {
        response.resetBuffer();
        response.setStatus(status);
        headers.forEach(response::setHeader);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        byte[] body = JSON.writeValueAsBytes(ErrorBody.of(message));
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }

    /** An Error_Body response with a preset JSON content type, so content negotiation cannot turn it into a 406. */
    public static ResponseEntity<ErrorBody> entity(HttpStatus status, ErrorBody body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    public static ResponseEntity<ErrorBody> entity(HttpStatus status, String message) {
        return entity(status, ErrorBody.of(message));
    }

    public static ResponseEntity<ErrorBody> entity(HttpStatus status, String message, HttpHeaders headers) {
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_JSON)
                .body(ErrorBody.of(message));
    }

    /** A fixed public text for a status, used where no more specific message exists. */
    public static String genericText(int status) {
        return switch (status) {
            case 400 -> "Bad request";
            case 404 -> NOT_FOUND;
            case 405 -> "Method not allowed";
            case 406 -> "Not acceptable";
            case 413 -> "Request is too large";
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 429 -> "Too many requests. Please wait a few seconds.";
            default -> {
                if (status >= 500) {
                    yield SERVER_ERROR;
                }
                HttpStatus known = HttpStatus.resolve(status);
                yield known != null ? known.getReasonPhrase() : "Request failed";
            }
        };
    }
}
