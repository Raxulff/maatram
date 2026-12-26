package org.maatram.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.maatram.service.AskService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import java.util.Map;

/** Questions about the planner, open to everybody: see AskService. */
@RestController
public class AskController {
    private final AskService ask;
    public AskController(AskService ask) { this.ask = ask; }

    /** Is the AI there, or does the page use the prepared answers? */
    @GetMapping("/api/ask")
    public Map<String, Object> ready() { return Map.of("ai", ask.ready()); }

    /** The answer comes piece by piece, one line of JSON for each. */
    @PostMapping("/api/ask")
    public ResponseEntity<StreamingResponseBody> ask(@RequestBody AskService.Question q, HttpServletRequest r) {
        String via = r.getHeader("X-Forwarded-For"); AskService.Answer a = ask.ask(q, via == null || via.isBlank() ? r.getRemoteAddr() : via.split(",")[0].trim());
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/x-ndjson;charset=UTF-8")).header("Cache-Control", "no-store, no-transform").header("X-Accel-Buffering", "no").body(a::write);
    }
}
