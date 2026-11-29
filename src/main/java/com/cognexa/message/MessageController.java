package com.cognexa.message;

import com.cognexa.message.dto.EditMessageRequest;
import com.cognexa.message.dto.MessageDto;
import com.cognexa.message.dto.MessagePageDto;
import com.cognexa.message.dto.PostMessageRequest;
import com.cognexa.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class MessageController {

    private final MessageService service;
    private final CurrentUser currentUser;

    public MessageController(MessageService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping("/channels/{channelId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageDto post(@PathVariable UUID channelId, @Valid @RequestBody PostMessageRequest request) {
        return service.post(currentUser.id(), channelId, request);
    }

    @GetMapping("/channels/{channelId}/messages")
    public MessagePageDto list(@PathVariable UUID channelId,
                               @RequestParam(required = false) UUID before,
                               @RequestParam(required = false) Integer limit) {
        return service.list(currentUser.id(), channelId, before, limit);
    }

    @PatchMapping("/messages/{messageId}")
    public MessageDto edit(@PathVariable UUID messageId, @Valid @RequestBody EditMessageRequest request) {
        return service.edit(currentUser.id(), messageId, request);
    }

    @DeleteMapping("/messages/{messageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID messageId) {
        service.delete(currentUser.id(), messageId);
    }
}
