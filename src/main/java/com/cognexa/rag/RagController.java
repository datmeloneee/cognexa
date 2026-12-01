package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;
import com.cognexa.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/ai")
public class RagController {
    private final RagService service;
    private final CurrentUser current;
    public RagController(RagService service,CurrentUser current) { this.service=service; this.current=current; }

    @PostMapping("/ask")
    public ResponseEntity<AnswerDto> ask(@Valid @RequestBody AskRequest request) {
        AnswerDto answer=service.ask(current.id(),request);
        int status=200;
        if ("FAILED".equals(answer.status())) {
            status=answer.errorCode().endsWith("RATE_LIMITED")?429:
                    "SOURCES_CHANGED".equals(answer.errorCode())?409:
                    answer.errorCode().contains("RESPONSE")?502:503;
        }
        return ResponseEntity.status(status).body(answer);
    }

    @GetMapping("/requests/{id}")
    public AnswerDto get(@PathVariable UUID id) { return service.get(current.id(),id); }
}
