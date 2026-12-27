package com.tidewater.ingest;

import com.tidewater.business.BusinessException;
import com.tidewater.ingest.validation.SourceFileValidator;
import com.tidewater.ingest.validation.ValidatedSourceBatch;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public final class FileSourceAdapter {
    private final SourceFileValidator validator = new SourceFileValidator();
    private static final Set<String> KNOWN_NAMES = Set.of("metadata.json", "claims.json", "recent_claims.json");
    private static final Pattern MEMBER_PAGE = Pattern.compile("members(?:_page_|-)[1-5]\\.json");

    List<String> fileNames(List<MultipartFile> files) {
        if (files == null || files.isEmpty() || files.size() > 16) {
            throw new BusinessException(400, "INVALID_FILE_COUNT");
        }
        return files.stream().map(file -> auditName(file.getOriginalFilename())).sorted().toList();
    }

    ValidatedSourceBatch read(List<MultipartFile> files) {
        return validator.validate(files);
    }

    // Client-provided filenames may contain identifiers or local paths.
    private static String auditName(String name) {
        return name != null && (KNOWN_NAMES.contains(name) || MEMBER_PAGE.matcher(name).matches()) ? name : "unknown";
    }
}
