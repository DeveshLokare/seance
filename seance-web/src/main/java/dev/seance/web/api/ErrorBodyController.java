package dev.seance.web.api;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Replaces Spring Boot's {@code /error} page for errors that never reach an MVC handler (Tomcat-level errors,
 * exceptions thrown in filters): a fixed text per status in an Error_Body.
 */
@Controller
public class ErrorBodyController implements ErrorController {

    @RequestMapping("/error")
    public void error(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = code instanceof Integer i && i >= 400 ? i : 404;
        Object exception = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        if (exception instanceof Throwable t
                && ApiExceptionHandler.hasCause(t, dev.seance.web.guard.BodyTooLargeException.class)) {
            ErrorResponses.write(response, 413, ErrorResponses.BODY_TOO_LARGE, Map.of());
            return;
        }
        ErrorResponses.write(response, status, ErrorResponses.genericText(status), Map.of());
    }
}
