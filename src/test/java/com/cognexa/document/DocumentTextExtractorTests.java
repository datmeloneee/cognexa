package com.cognexa.document;

import com.cognexa.chunking.ChunkingService;
import com.cognexa.embedding.EmbeddingFailure;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import static org.assertj.core.api.Assertions.*;

class DocumentTextExtractorTests {
    private final DocumentTextExtractor extractor = new DocumentTextExtractor();

    @Test void readsUtf8AndUsesCommonChunkingForDocumentsAndMessages() {
        String text = "Привет 🦊! ".repeat(500);
        String extracted = extractor.extract("text/plain", text.getBytes(StandardCharsets.UTF_8));
        var chunks = new ChunkingService();
        assertThat(chunks.chunkDocument(extracted)).isEqualTo(chunks.chunkText(text));
        assertThat(String.join("", chunks.chunkDocument(extracted))).isEqualTo(text);
    }

    @Test void readsDocxBodyAndTablesWithoutExternalEntities() throws Exception {
        String xml = """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                <w:body><w:p><w:r><w:t>Hello document</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Table cell</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                </w:body></w:document>
                """;
        assertThat(extractor.extract(extractor.mimeType("report.docx"), docx(xml))).contains("Hello document", "Table cell");
        byte[] unsafe = docx("<!DOCTYPE foo [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]><foo>&xxe;</foo>");
        assertThatThrownBy(() -> extractor.extract(extractor.mimeType("report.docx"), unsafe)).isInstanceOf(EmbeddingFailure.class);
    }

    @Test void readsPdfTextAndRejectsImageOnlyPdf() throws Exception {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var page = new PDPage(); document.addPage(page);
            try (var stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(30, 700); stream.showText("PDF document text"); stream.endText();
            }
            document.save(output);
            assertThat(extractor.extract("application/pdf", output.toByteArray())).contains("PDF document text");
        }
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage()); document.save(output);
            assertThatThrownBy(() -> extractor.extract("application/pdf", output.toByteArray())).hasMessage("DOCUMENT_HAS_NO_TEXT");
        }
    }

    @Test void rejectsMalformedBinaryOversizedAndEmptyInputs() {
        assertThatThrownBy(() -> extractor.extract("text/plain", new byte[]{(byte) 0xff})).isInstanceOf(EmbeddingFailure.class);
        assertThatThrownBy(() -> extractor.extract("text/plain", new byte[]{0})).hasMessage("INVALID_DOCUMENT_TEXT");
        assertThatThrownBy(() -> extractor.extract("text/plain", " ".getBytes())).hasMessage("DOCUMENT_HAS_NO_TEXT");
        assertThatThrownBy(() -> extractor.extract("text/plain", "a".repeat(200001).getBytes())).hasMessage("DOCUMENT_TEXT_TOO_LARGE");
        assertThatThrownBy(() -> extractor.extract("application/pdf", "not pdf".getBytes())).isInstanceOf(EmbeddingFailure.class);
        assertThatThrownBy(() -> extractor.mimeType("program.exe")).hasMessage("UNSUPPORTED_DOCUMENT_TYPE");
    }

    private byte[] docx(String xml) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(xml.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
