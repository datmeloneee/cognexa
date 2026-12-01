package com.cognexa.channel;

import com.cognexa.security.CurrentUser;
import com.cognexa.community.CommunityDtos.PageDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ChannelController {
    private final ChannelService service;
    private final CurrentUser current;
    public ChannelController(ChannelService service,CurrentUser current) { this.service=service; this.current=current; }
    public record WriteChannel(@NotBlank @Size(max=100) String name,@Size(max=5000) String description) {}
    public record ChannelDto(UUID id,UUID communityId,String name,String description,Instant createdAt) {}

    @GetMapping("/communities/{id}/channels")
    public PageDto<ChannelDto> list(@PathVariable UUID id,@RequestParam(defaultValue="0") int page,
                                    @RequestParam(defaultValue="50") int size) { return service.list(current.id(),id,page,size); }
    @PostMapping("/communities/{id}/channels")
    @ResponseStatus(HttpStatus.CREATED)
    public ChannelDto create(@PathVariable UUID id,@Valid @RequestBody WriteChannel body) { return service.create(current.id(),id,body); }
    @PutMapping("/channels/{id}")
    public ChannelDto update(@PathVariable UUID id,@Valid @RequestBody WriteChannel body) { return service.update(current.id(),id,body); }
    @DeleteMapping("/channels/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(current.id(),id); }
}
