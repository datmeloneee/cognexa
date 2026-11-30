package com.cognexa.document;

import com.cognexa.access.AccessService;
import com.cognexa.dataaccess.repository.ChannelRepository;
import com.cognexa.embedding.*;
import com.cognexa.shared.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class DocumentService {
    private final JdbcTemplate jdbc;
    private final ChannelRepository channels;
    private final AccessService access;
    private final EmbeddingJobs jobs;
    private final DocumentTextExtractor extractor;
    private final EmbeddingProperties properties;

    public DocumentService(JdbcTemplate jdbc, ChannelRepository channels, AccessService access,
                            EmbeddingJobs jobs, DocumentTextExtractor extractor, EmbeddingProperties properties) {
        this.jdbc = jdbc; this.channels = channels; this.access = access;
        this.jobs = jobs; this.extractor = extractor; this.properties = properties;
    }

    @Transactional
    public DocumentDto upload(UUID actor, UUID channel, MultipartFile file) {
        access.requireMember(actor, community(channel));
        if (!properties.enabled()) throw ApiException.conflict("Document processing is disabled");
        if (file.isEmpty() || file.getSize() > DocumentTextExtractor.MAX_FILE) throw ApiException.badRequest("File must be between 1 byte and 10 MiB");
        String filename = file.getOriginalFilename();
        if (filename == null) throw ApiException.badRequest("Filename is required");
        filename = filename.replace('\\', '/');
        filename = filename.substring(filename.lastIndexOf('/') + 1);
        if (filename.isBlank() || filename.length() > 255 || filename.chars().anyMatch(Character::isISOControl)) throw ApiException.badRequest("Invalid filename");
        String mime;
        try { mime = extractor.mimeType(filename); }
        catch (EmbeddingFailure e) { throw ApiException.badRequest("Supported formats: TXT, MD, PDF, DOCX"); }
        byte[] bytes;
        try (var input = file.getInputStream()) { bytes = input.readNBytes(DocumentTextExtractor.MAX_FILE + 1); }
        catch (IOException e) { throw ApiException.badRequest("Cannot read uploaded file"); }
        if (bytes.length > DocumentTextExtractor.MAX_FILE) throw ApiException.badRequest("File exceeds 10 MiB");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO documents(id,channel_id,uploaded_by,filename,storage_key,mime_type,size_bytes)
                VALUES (?,?,?,?,?,?,?)
                """, id, channel, actor, filename, "db:" + id, mime, bytes.length);
        jdbc.update("INSERT INTO document_contents(document_id,content) VALUES (?,?)", id, bytes);
        jobs.enqueueDocument(id);
        return find(id, false);
    }

    public DocumentDto get(UUID actor, UUID id) {
        DocumentDto document = find(id, false);
        access.requireCanRead(actor, community(document.channelId()));
        return document;
    }

    public List<DocumentDto> list(UUID actor, UUID channel, int page, int size) {
        access.requireCanRead(actor, community(channel));
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) throw ApiException.badRequest("Invalid page or size (1-100)");
        return jdbc.query("SELECT * FROM documents WHERE channel_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                (rs, n) -> map(rs), channel, size, page * size);
    }

    public Download download(UUID actor, UUID id) {
        DocumentDto document = get(actor, id);
        var data = jdbc.query("SELECT content FROM document_contents WHERE document_id=?", (rs, n) -> rs.getBytes(1), id);
        if (data.isEmpty()) throw ApiException.notFound();
        return new Download(document.filename(), document.mimeType(), data.getFirst());
    }

    @Transactional
    public void delete(UUID actor, UUID id) {
        DocumentDto document = find(id, true);
        access.requireCanDeleteDocument(actor, community(document.channelId()), document.uploadedBy());
        jdbc.update("DELETE FROM documents WHERE id=?", id);
    }

    @Transactional
    public DocumentDto retry(UUID actor, UUID id) {
        DocumentDto document = find(id, true);
        access.requireCanDeleteDocument(actor, community(document.channelId()), document.uploadedBy());
        if (!properties.enabled()) throw ApiException.conflict("Document processing is disabled");
        if (!document.status().equals("FAILED")) throw ApiException.conflict("Only failed documents can be retried");
        jobs.retryDocument(id);
        jdbc.update("UPDATE documents SET status='UPLOADED',error_message=NULL,processed_at=NULL WHERE id=?", id);
        return find(id, false);
    }

    private UUID community(UUID channel) { return channels.findCommunityId(channel).orElseThrow(ApiException::notFound); }

    private DocumentDto find(UUID id, boolean lock) {
        var rows = jdbc.query("SELECT * FROM documents WHERE id=?" + (lock ? " FOR UPDATE" : ""), (rs, n) -> map(rs), id);
        if (rows.isEmpty()) throw ApiException.notFound();
        return rows.getFirst();
    }

    private DocumentDto map(java.sql.ResultSet rs) throws java.sql.SQLException {
        var processed = rs.getTimestamp("processed_at");
        return new DocumentDto(rs.getObject("id", UUID.class), rs.getObject("channel_id", UUID.class),
                rs.getObject("uploaded_by", UUID.class), rs.getString("filename"), rs.getString("mime_type"),
                rs.getLong("size_bytes"), rs.getString("status"), rs.getString("error_message"),
                rs.getTimestamp("created_at").toInstant(), processed == null ? null : processed.toInstant());
    }

    public record DocumentDto(UUID id, UUID channelId, UUID uploadedBy, String filename, String mimeType,
                              long sizeBytes, String status, String errorMessage, Instant createdAt, Instant processedAt) {}
    public record Download(String filename, String mimeType, byte[] content) {}
}
