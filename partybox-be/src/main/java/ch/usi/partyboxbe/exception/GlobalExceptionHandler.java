package ch.usi.partyboxbe.exception;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Unico punto di traduzione eccezione → risposta HTTP. Ogni errore esce come
 * {@code application/problem+json} con i campi aggiuntivi {@code code} e {@code timestamp}
 * (vedi BACKEND_SPECS.md, A.3). Controller e service non catturano eccezioni per l'HTTP.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    static final String CODE = "code";
    static final String TIMESTAMP = "timestamp";
    static final String ERRORS = "errors";

    // ---- Eccezioni di dominio ----

    @ExceptionHandler(PartyboxException.class)
    public ResponseEntity<Object> handlePartybox(PartyboxException ex, WebRequest request) {
        ErrorCode errorCode = ex.getErrorCode();
        log.warn("[API] {}: {}", errorCode.code(), ex.getMessage());
        ProblemDetail body = problem(errorCode, ex.getMessage());
        return handleExceptionInternal(ex, body, new HttpHeaders(), errorCode.status(), request);
    }

    // ---- Validazione ----

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> errors = ex.getBindingResult().getAllErrors().stream()
                .map(error -> new FieldViolation(
                        error instanceof FieldError fe ? toSnakeCase(fe.getField()) : error.getObjectName(),
                        error.getDefaultMessage()))
                .sorted(Comparator.comparing(FieldViolation::field))
                .toList();
        return validationFailed(ex, errors, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new FieldViolation(
                                fieldName(result.getMethodParameter().getParameterName(), error),
                                error.getDefaultMessage())))
                .sorted(Comparator.comparing(FieldViolation::field))
                .toList();
        return validationFailed(ex, errors, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex, WebRequest request) {
        List<FieldViolation> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldViolation(lastPathNode(v), v.getMessage()))
                .sorted(Comparator.comparing(FieldViolation::field))
                .toList();
        return validationFailed(ex, errors, request);
    }

    // ---- Body illeggibile ----

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        log.warn("[API] malformed_request: {}", ex.getMostSpecificCause().getMessage());
        ProblemDetail body = problem(ErrorCode.MALFORMED_REQUEST, "Il corpo della richiesta non è un JSON valido");
        return handleExceptionInternal(ex, body, headers, ErrorCode.MALFORMED_REQUEST.status(), request);
    }

    // ---- Fallback ----

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("[API] Errore non gestito su {}", request.getDescription(false), ex);
        // il messaggio interno non va al client
        ProblemDetail body = problem(ErrorCode.INTERNAL_ERROR, "Si è verificato un errore inatteso");
        return handleExceptionInternal(ex, body, new HttpHeaders(), ErrorCode.INTERNAL_ERROR.status(), request);
    }

    /**
     * Passaggio comune per tutte le risposte di errore, comprese le eccezioni MVC standard
     * gestite dalla superclasse (404, 405, 415...): aggiunge {@code code}, {@code timestamp},
     * {@code instance} (path della richiesta)
     * e forza il content type {@code application/problem+json}.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = body instanceof ProblemDetail pd
                ? pd
                : ProblemDetail.forStatus(statusCode);
        if (problem.getProperties() == null || !problem.getProperties().containsKey(CODE)) {
            problem.setProperty(CODE, codeFor(statusCode));
        }
        problem.setProperty(TIMESTAMP, Instant.now());
        if (problem.getInstance() == null && request instanceof ServletWebRequest servletRequest) {
            problem.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
        }

        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return super.handleExceptionInternal(ex, problem, responseHeaders, statusCode, request);
    }

    // ---- Helper ----

    private ResponseEntity<Object> validationFailed(Exception ex, List<FieldViolation> errors, WebRequest request) {
        log.warn("[API] validation_failed: {}", errors);
        ProblemDetail body = problem(ErrorCode.VALIDATION_FAILED, "Uno o più campi non sono validi");
        body.setProperty(ERRORS, errors);
        return handleExceptionInternal(ex, body, new HttpHeaders(), ErrorCode.VALIDATION_FAILED.status(), request);
    }

    private static ProblemDetail problem(ErrorCode errorCode, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.status(), detail);
        problem.setTitle(errorCode.title());
        problem.setProperty(CODE, errorCode.code());
        return problem;
    }

    /** Errori MVC standard: codice derivato dallo status, es. 404 → {@code not_found}. */
    private static String codeFor(HttpStatusCode statusCode) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        return status != null ? status.name().toLowerCase(Locale.ROOT) : "http_" + statusCode.value();
    }

    private static String fieldName(@Nullable String parameterName, MessageSourceResolvable error) {
        if (error instanceof FieldError fe) {
            return toSnakeCase(fe.getField());
        }
        return parameterName != null ? toSnakeCase(parameterName) : "request";
    }

    private static String lastPathNode(ConstraintViolation<?> violation) {
        String last = null;
        for (var node : violation.getPropertyPath()) {
            last = node.getName();
        }
        return last != null ? toSnakeCase(last) : "request";
    }

    /** I campi Java sono camelCase, il JSON è snake_case: {@code firstName} → {@code first_name}. */
    static String toSnakeCase(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
