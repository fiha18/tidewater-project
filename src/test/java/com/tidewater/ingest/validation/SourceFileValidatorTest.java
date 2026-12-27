package com.tidewater.ingest.validation;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SourceFileValidatorTest {
    private final SourceFileValidator validator = new SourceFileValidator();

    @Test
    void acceptsMetadataFiveMemberPagesAndClaimsWithoutAssumingPageSize() {
        List<MultipartFile> files = new ArrayList<>();
        files.add(json("metadata.json", "{\"type\":\"metadata\",\"snapshot_date\":\"2026-12-10\"}"));
        int[] sizes = {25, 25, 25, 25, 15};
        for (int page = 1; page <= 5; page++) {
            files.add(json("members-" + page + ".json", page(page, sizes[page - 1])));
        }
        files.add(json("claims.json", "{\"type\":\"claims\",\"records\":[{\"claim_id\":\"c1\",\"member_id\":\"m1\",\"measure_key\":\"m\",\"service_date\":\"2026-12-01\",\"claim_state\":\"qualifying\",\"closes_gap\":true}]}"));

        ValidatedSourceBatch result = validator.validate(files);

        assertThat(result.memberRecords()).hasSize(115);
        assertThat(result.claims()).hasSize(1);
        assertThat(result.metadata().snapshotDate()).hasToString("2026-12-10");
    }

    @Test
    void rejectsAbsentDuplicateMalformedAndInvalidFilesWithStableCodes() {
        List<MultipartFile> missing = List.of(json("metadata.json", "{\"type\":\"metadata\"}"));
        assertThat(validator.validate(missing).errors()).extracting(ValidationIssue::reasonCode)
                .contains("MISSING_MEMBER_PAGE", "MISSING_CLAIMS");

        List<MultipartFile> duplicate = baseFiles();
        duplicate.add(json("members-1-copy.json", page(1, 1)));
        assertThat(validator.validate(duplicate).errors()).extracting(ValidationIssue::reasonCode)
                .contains("DUPLICATE_MEMBER_PAGE");

        List<MultipartFile> malformed = baseFiles();
        malformed.set(1, json("members-1.json", "{"));
        assertThat(validator.validate(malformed).errors()).extracting(ValidationIssue::reasonCode)
                .contains("MALFORMED_JSON");

        List<MultipartFile> badField = baseFiles();
        badField.set(1, json("members-1.json", "{\"type\":\"member_page\",\"page_number\":1,\"page_count\":5,\"records\":[{\"member_id\":4}]}"));
        assertThat(validator.validate(badField).errors()).extracting(ValidationIssue::reasonCode)
                .contains("INVALID_MEMBER_RECORD");
    }

    @Test
    void doesNotCountMetadataAsMemberRowsAndRejectsInconsistentPageEnvelope() {
        List<MultipartFile> files = baseFiles();
        files.set(1, json("members-1.json", "{\"type\":\"metadata\",\"records\":[{\"snapshot_date\":\"2026-12-10\"}]}"));

        ValidatedSourceBatch result = validator.validate(files);

        assertThat(result.memberRecords()).hasSize(4);
        assertThat(result.memberRecords()).noneMatch(member -> "2026-12-10".equals(member.memberId()));
        assertThat(result.errors()).extracting(ValidationIssue::reasonCode)
                .contains("WRONG_RECORD_TYPE", "INVALID_PAGE_ENVELOPE");
    }

    private List<MultipartFile> baseFiles() {
        List<MultipartFile> files = new ArrayList<>();
        files.add(json("metadata.json", "{\"type\":\"metadata\",\"snapshot_date\":\"2026-12-10\"}"));
        for (int page = 1; page <= 5; page++) files.add(json("members-" + page + ".json", page(page, 1)));
        files.add(json("claims.json", "{\"type\":\"claims\",\"records\":[]}"));
        return files;
    }

    private String page(int number, int size) {
        String records = java.util.stream.IntStream.range(0, size)
                .mapToObj(i -> "{\"member_id\":\"m" + number + "-" + i + "\",\"first_name\":\"A\"}")
                .collect(java.util.stream.Collectors.joining(","));
        return "{\"type\":\"member_page\",\"page_number\":" + number + ",\"page_count\":5,\"records\":[" + records + "]}";
    }

    private MockMultipartFile json(String name, String value) {
        return new MockMultipartFile("files", name, "application/json", value.getBytes(StandardCharsets.UTF_8));
    }
}
