package com.cognexa.document;

import com.cognexa.security.CurrentUser;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DocumentController {
    private final DocumentService service;
    private final CurrentUser current;
    public DocumentController(DocumentService service, CurrentUser current) { this.service = service; this.current = current; }

    @PostMapping(value = "/channels/{channelId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DocumentService.DocumentDto upload(@PathVariable UUID channelId, @RequestParam("file") MultipartFile file) {
        return service.upload(current.id(), channelId, file);
    }

    @GetMapping("/channels/{channelId}/documents")
    public List<DocumentService.DocumentDto> list(@PathVariable UUID channelId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return service.list(current.id(), channelId, page, size);
    }

    @GetMapping("/documents/{id}")
    public DocumentService.DocumentDto get(@PathVariable UUID id) { return service.get(current.id(), id); }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable UUID id) {
        var file = service.download(current.id(), id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(file.content());
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(current.id(), id); }

    @PostMapping("/documents/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DocumentService.DocumentDto retry(@PathVariable UUID id) { return service.retry(current.id(), id); }
}
