package com.tidewater.export.api;

import com.tidewater.export.QuillonSmsExportService;
import com.tidewater.security.TenantPrincipal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
public class QuillonSmsExportController {
    private final QuillonSmsExportService service;

    public QuillonSmsExportController(QuillonSmsExportService service) {
        this.service = service;
    }

    @GetMapping(value = "/api/v1/admin/exports/quillon-sms", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<?> download(@AuthenticationPrincipal TenantPrincipal principal,
            @RequestParam String date) {
        if (date.length() != 10) return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
        LocalDate exportDate;
        try {
            exportDate = LocalDate.parse(date);
        } catch (DateTimeParseException invalid) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
        }

        final QuillonSmsExportService.CsvExport file;
        try {
            file = service.export(principal.tenantId(), exportDate);
        } catch (QuillonSmsExportService.TemplateConfigurationException missingConfiguration) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("code", "EXPORT_NOT_CONFIGURED"));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename()).build().toString())
                .body(file.bytes());
    }
}
