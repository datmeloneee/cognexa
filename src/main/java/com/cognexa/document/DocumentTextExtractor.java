package com.cognexa.document;

import com.cognexa.embedding.EmbeddingFailure;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import javax.xml.stream.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.Locale;
import java.util.zip.ZipInputStream;

@Component
public class DocumentTextExtractor {
    public static final int MAX_TEXT = 200_000;
    public static final int MAX_FILE = 10 * 1024 * 1024;

    public String mimeType(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txt")) return "text/plain";
        if (lower.endsWith(".md")) return "text/markdown";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        throw new EmbeddingFailure("UNSUPPORTED_DOCUMENT_TYPE", false);
    }

    public String extract(String mime, byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_FILE) throw failure("INVALID_DOCUMENT_SIZE");
        try {
            String text = switch (mime) {
                case "text/plain", "text/markdown" -> StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
                case "application/pdf" -> pdf(bytes);
                case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> docx(bytes);
                default -> throw failure("UNSUPPORTED_DOCUMENT_TYPE");
            };
            text = text.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
            if (text.length() > MAX_TEXT) throw failure("DOCUMENT_TEXT_TOO_LARGE");
            if (text.indexOf('\0') >= 0) throw failure("INVALID_DOCUMENT_TEXT");
            if (text.isBlank()) throw failure("DOCUMENT_HAS_NO_TEXT");
            return text;
        } catch (EmbeddingFailure e) {
            throw e;
        } catch (Exception e) {
            throw failure("DOCUMENT_EXTRACTION_FAILED");
        }
    }

    private String pdf(byte[] bytes) throws IOException {
        try (var pdf = Loader.loadPDF(bytes)) {
            if (pdf.isEncrypted() || !pdf.getCurrentAccessPermission().canExtractContent()) throw failure("PDF_PROTECTED");
            if (pdf.getNumberOfPages() > 200) throw failure("PDF_TOO_MANY_PAGES");
            var writer = new LimitedWriter();
            new PDFTextStripper().writeText(pdf, writer);
            return writer.toString();
        }
    }

    private String docx(byte[] bytes) throws Exception {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int entries = 0, expanded = 0;
            byte[] xml = null;
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > 1000) throw failure("DOCX_TOO_LARGE");
                byte[] content = zip.readNBytes(8_000_001 - expanded);
                expanded += content.length;
                if (expanded > 8_000_000) throw failure("DOCX_TOO_LARGE");
                if (entry.getName().equals("word/document.xml")) xml = content;
            }
            if (xml == null) throw failure("INVALID_DOCX");
            var factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            var reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            try {
                var output = new LimitedWriter();
                boolean text = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE) throw failure("INVALID_DOCX");
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String name = reader.getLocalName();
                        text = name.equals("t");
                        if (name.equals("tab")) output.write("\t");
                        if (name.equals("br")) output.write("\n");
                    } else if (event == XMLStreamConstants.CHARACTERS && text) {
                        output.write(reader.getText());
                    } else if (event == XMLStreamConstants.END_ELEMENT) {
                        if (reader.getLocalName().equals("p")) output.write("\n");
                        text = false;
                    }
                }
                return output.toString();
            } finally { reader.close(); }
        }
    }

    private static EmbeddingFailure failure(String code) { return new EmbeddingFailure(code, false); }

    private static class LimitedWriter extends Writer {
        private final StringBuilder text = new StringBuilder();
        @Override public void write(char[] chars, int offset, int length) {
            if (text.length() + length > MAX_TEXT) throw failure("DOCUMENT_TEXT_TOO_LARGE");
            text.append(chars, offset, length);
        }
        @Override public void flush() {}
        @Override public void close() {}
        @Override public String toString() { return text.toString(); }
    }
}
