package com.intelligentallocator.web;

import com.intelligentallocator.service.DocumentService.FileDownload;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.UriUtils;

/** A stored document as a download that a browser cannot turn into a page: attachment and a CSP that forbids everything. "nosniff" is not set here: SecurityHeadersFilter sets it on every response, and adding it again sends the header twice. */
final class FileResponses {
    private FileResponses() {}

    static ResponseEntity<byte[]> attachment(FileDownload f) {
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(f.mediaType()))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + UriUtils.encode(f.filename(), StandardCharsets.UTF_8))
            .header("Content-Security-Policy", "default-src 'none'; sandbox")
            .body(f.content());
    }
}
