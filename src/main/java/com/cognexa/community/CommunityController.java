package com.cognexa.community;

import com.cognexa.access.AccessService;
import com.cognexa.community.CommunityDtos.*;
import com.cognexa.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/communities")
public class CommunityController {
    private final CommunityService service;
    private final AccessService access;
    private final CurrentUser current;

    public CommunityController(CommunityService service, AccessService access, CurrentUser current) {
        this.service = service;
        this.access = access;
        this.current = current;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CommunityDto create(@Valid @RequestBody WriteCommunity body) {
        return service.create(current.id(), body);
    }

    @GetMapping
    public PageDto<CommunityDto> list(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "50") int size) {
        return service.list(current.id(), page, size);
    }

    @GetMapping("/{id}")
    public CommunityDto get(@PathVariable UUID id) {
        return service.get(current.id(), id);
    }

    @PutMapping("/{id}")
    public CommunityDto update(@PathVariable UUID id, @Valid @RequestBody WriteCommunity body) {
        return service.update(current.id(), id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(current.id(), id);
    }

    @GetMapping("/{id}/permissions")
    public AccessService.Permissions permissions(@PathVariable UUID id) {
        return access.permissions(current.id(), id);
    }

    @GetMapping("/{id}/members")
    public PageDto<MemberDto> members(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "50") int size) {
        return service.members(current.id(), id, page, size);
    }

    @PostMapping("/{id}/join")
    public MemberDto join(@PathVariable UUID id) {
        return service.join(current.id(), id);
    }

    @PostMapping("/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable UUID id) {
        service.leave(current.id(), id);
    }

    @PostMapping("/{id}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public MemberDto add(@PathVariable UUID id, @Valid @RequestBody AddMember body) {
        return service.addMember(current.id(), id, body);
    }

    @PostMapping("/{id}/members/by-email")
    @ResponseStatus(HttpStatus.CREATED)
    public MemberDto addByEmail(@PathVariable UUID id,@Valid @RequestBody AddByEmail body) {
        return service.addByEmail(current.id(),id,body);
    }

    @PatchMapping("/{id}/members/{userId}")
    public MemberDto role(@PathVariable UUID id, @PathVariable UUID userId, @Valid @RequestBody AssignRole body) {
        return service.changeRole(current.id(), id, userId, body);
    }

    @DeleteMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID id, @PathVariable UUID userId) {
        service.removeMember(current.id(), id, userId);
    }

    @PostMapping("/{id}/ownership")
    public MemberDto transfer(@PathVariable UUID id, @Valid @RequestBody TransferOwnership body) {
        return service.transfer(current.id(), id, body.userId());
    }
}
