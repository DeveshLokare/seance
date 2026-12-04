package dev.seance.web.api;

import dev.seance.core.SeanceException;
import dev.seance.core.TranslationException;
import dev.seance.web.guard.BodyTooLargeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps every exception that reaches Spring MVC to an Error_Body (the error table of the design). */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(SeanceException.class)
    ResponseEntity<ErrorBody> seance(SeanceException e) {
        String message = e.getMessage();
        if (e instanceof TranslationException && e.getCause() != null) {
            LOG.error("Internal translator error at line {}", e.line(), e.getCause());
            message = "Internal error while translating the statement at line " + e.line();
        }
        return ErrorResponses.entity(HttpStatus.UNPROCESSABLE_ENTITY, new ErrorBody(message, e.line(), e.column()));
    }

    @ExceptionHandler(SourceTooLargeException.class)
    ResponseEntity<ErrorBody> sourceTooLarge(SourceTooLargeException e) {
        return ErrorResponses.entity(HttpStatus.PAYLOAD_TOO_LARGE, e.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    ResponseEntity<ErrorBody> badRequest(BadRequestException e) {
        return ErrorResponses.entity(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorBody> notReadable(HttpMessageNotReadableException e) {
        if (hasCause(e, BodyTooLargeException.class)) {
            return ErrorResponses.entity(HttpStatus.PAYLOAD_TOO_LARGE, ErrorResponses.BODY_TOO_LARGE);
        }
        return ErrorResponses.entity(HttpStatus.BAD_REQUEST, ErrorResponses.BAD_BODY);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorBody> mediaType(HttpMediaTypeNotSupportedException e) {
        return ErrorResponses.entity(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorResponses.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorBody> method(HttpRequestMethodNotSupportedException e) {
        String m = e.getMethod();
        String shown = m != null && m.matches("[A-Z]{1,16}") ? m : "this method";
        return ErrorResponses.entity(HttpStatus.METHOD_NOT_ALLOWED, "Method " + shown + " is not allowed here");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorBody> noResource(NoResourceFoundException e) {
        return ErrorResponses.entity(HttpStatus.NOT_FOUND, ErrorResponses.NOT_FOUND);
    }

    @ExceptionHandler(SampleNotFoundException.class)
    ResponseEntity<ErrorBody> noSample(SampleNotFoundException e) {
        return ErrorResponses.entity(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(NothingToHauntException.class)
    ResponseEntity<ErrorBody> nothingToHaunt(NothingToHauntException e) {
        return ErrorResponses.entity(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }

    @ExceptionHandler(BusyException.class)
    ResponseEntity<ErrorBody> busy(BusyException e) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "5");
        return ErrorResponses.entity(HttpStatus.TOO_MANY_REQUESTS, BusyException.MESSAGE, headers);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorBody> other(Exception e) {
        if (hasCause(e, BodyTooLargeException.class)) {
            return ErrorResponses.entity(HttpStatus.PAYLOAD_TOO_LARGE, ErrorResponses.BODY_TOO_LARGE);
        }
        if (e instanceof ErrorResponse spring && spring.getStatusCode().value() < 500) {
            // Other Spring MVC client errors (406, missing parameters, ...): a fixed text per status.
            int status = spring.getStatusCode().value();
            return ErrorResponses.entity(HttpStatus.valueOf(status), ErrorResponses.genericText(status));
        }
        LOG.error("Unhandled exception", e);
        return ErrorResponses.entity(HttpStatus.INTERNAL_SERVER_ERROR, ErrorResponses.SERVER_ERROR);
    }

    static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
