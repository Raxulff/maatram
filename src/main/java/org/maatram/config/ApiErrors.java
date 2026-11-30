package org.maatram.config;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.time.Instant;
import java.util.Map;

/** Database errors become a short, safe message: no SQL or index names ever reach the browser. */
@RestControllerAdvice
public class ApiErrors {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> dataError(DataIntegrityViolationException e) {
        log.warn("Refused by the database: {}", e.getMostSpecificCause().getMessage());
        String text = String.valueOf(e.getMostSpecificCause().getMessage()).toLowerCase();
        boolean tooLong = text.contains("too long") || text.contains("value too");
        HttpStatus status = tooLong ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT;
        String message = tooLong ? "One of the fields is too long. Please shorten it." : "This was already saved. Refresh the page to see it.";
        return ResponseEntity.status(status).body(Map.of("timestamp", Instant.now().toString(), "status", status.value(),
                "error", status.getReasonPhrase(), "message", message));
    }
}
