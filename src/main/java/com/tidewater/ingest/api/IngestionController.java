package com.tidewater.ingest.api;

import com.tidewater.business.BusinessException;
import com.tidewater.ingest.IngestionResult;
import com.tidewater.ingest.IngestionService;
import com.tidewater.security.TenantPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public record IngestionController(IngestionService ingestion) {
    @PostMapping(path = "/api/v1/admin/ingest", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<IngestionResult> ingest(@AuthenticationPrincipal TenantPrincipal principal,
            @RequestParam("files") List<MultipartFile> files) {
        var result = ingestion.ingest(principal.tenantId(), files);
        return ResponseEntity.status(result.status().equals("rejected") ? 400 : 200)
                .cacheControl(CacheControl.noStore()).body(result);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, String>> failure(BusinessException failure) {
        return ResponseEntity.status(failure.status).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.getMessage()));
    }
}
