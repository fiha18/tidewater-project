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
                .contains("MISSING_MEMBER_FIELD");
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

    @Test
    void rejectsInvalidClaimsWithoutCreatingUsableClaimsOrEchoingValues() {
        List<MultipartFile> files = baseFiles();
        files.set(6, json("claims.json", "{\"type\":\"claims\",\"records\":[{"+
                "\"claim_id\":\"bad-claim-991\",\"member_id\":\"member-secret\",\"measure_key\":\"m\",\"service_date\":\"not-a-date\",\"claim_state\":\"qualifying\"},{"+
                "\"claim_id\":\"missing\",\"measure_key\":\"m\",\"service_date\":\"2026-12-01\",\"claim_state\":\"qualifying\"}]}"));

        ValidatedSourceBatch result = validator.validate(files);

        assertThat(result.claims()).isEmpty();
        assertThat(result.errors()).extracting(ValidationIssue::reasonCode)
                .contains("INVALID_CLAIM_DATE", "MISSING_CLAIM_FIELD");
        assertThat(result.errors().toString()).doesNotContain("bad-claim-991", "member-secret", "not-a-date");
    }

    @Test
    void rejectsMissingMemberFieldsAndMalformedPhoneWithoutEchoingValues() {
        List<MultipartFile> files = baseFiles();
        files.set(1, json("members-1.json", "{\"type\":\"member_page\",\"page_number\":1,\"page_count\":5,\"records\":[{"+
                "\"member_id\":\"missing-secret\",\"first_name\":\"Ada\"},{"+
                "\"member_id\":\"member-secret\",\"first_name\":\"Ada\",\"last_name\":\"B\",\"phone\":\"bad-phone-555\"}]}"));

        ValidatedSourceBatch result = validator.validate(files);

        assertThat(result.memberRecords()).hasSize(4);
        assertThat(result.errors()).extracting(ValidationIssue::reasonCode)
                .contains("MISSING_MEMBER_FIELD", "INVALID_MEMBER_PHONE");
        assertThat(result.errors().toString()).doesNotContain("member-secret", "bad-phone-555");
    }

    @Test
    void rejectsWhitespaceOnlyRequiredMemberFieldsWithoutEchoingValues() {
        List<MultipartFile> files = baseFiles();
        files.set(1, json("members-1.json", "{\"type\":\"member_page\",\"page_number\":1,\"page_count\":5,\"records\":[{"+
                "\"member_id\":\"   \",\"first_name\":\" Ada \",\"last_name\":\"B\"},{"+
                "\"member_id\":\"m2\",\"first_name\":\"   \",\"last_name\":\"B\"},{"+
                "\"member_id\":\"m3\",\"first_name\":\"Ada\",\"last_name\":\"   \"}]}"));

        ValidatedSourceBatch result = validator.validate(files);

        assertThat(result.memberRecords()).hasSize(4);
        assertThat(result.errors()).extracting(ValidationIssue::reasonCode)
                .containsOnly("MISSING_MEMBER_FIELD");
        assertThat(result.errors().toString()).doesNotContain("   ");
    }

    @Test
    void rejectsNonNumericAndOutOfRangePagesAndDoesNotAppendDuplicateRows() {
        List<MultipartFile> files = baseFiles();
        files.set(1, json("members-x.json", "{\"type\":\"member_page\",\"page_number\":\"x\",\"page_count\":5,\"records\":[{"+
                "\"member_id\":\"x\",\"first_name\":\"A\",\"last_name\":\"B\"}]}"));
        files.set(2, json("members-2.json", page(2, 1)));
        files.add(json("members-6.json", page(6, 1)));
        files.add(json("members-2-copy.json", page(2, 1)));

        ValidatedSourceBatch result = validator.validate(files);

        assertThat(result.errors()).extracting(ValidationIssue::reasonCode)
                .contains("INVALID_PAGE_NUMBER", "DUPLICATE_MEMBER_PAGE");
        assertThat(result.memberRecords()).hasSize(4);
    }

    @Test
    void validatesVendorExportInAnyFileOrder() throws Exception {
        var files = new ArrayList<MultipartFile>();
        String directory = System.getProperty("vendor.export.dir");
        for (int page = 1; page <= 5; page++) {
            String name = "members_page_" + page + ".json";
            String next = page == 5 ? "null" : "\"/v1/members?page=" + (page + 1) + "\"";
            String rows = page(page, page == 5 ? 15 : 25);
            files.add(json(name, """
                    {"snapshot_date":"2026-12-10","page":%d,"page_size":25,"total_pages":5,
                     "next_page":%s,"data":%s}
                    """.formatted(page, next, rows.substring(rows.indexOf('['), rows.lastIndexOf(']') + 1))));
        }
        files.add(json("recent_claims.json", """
                {"data":[{"member_id":"m1","code":"CBP","service_date":"2026-12-13",
                "received_date":"2026-12-15","note":"closes_gap"}]}
                """));
        files.add(json("metadata.json", """
                {"api_version":"v1","pagination":{"page_size":25},"fields":{}}
                """));
        if (directory != null) {
            for (int i = 0; i < files.size(); i++) {
                String name = files.get(i).getOriginalFilename();
                files.set(i, json(name, java.nio.file.Files.readString(java.nio.file.Path.of(directory, name))));
            }
        }
        var result = validator.validate(files.reversed());
        assertThat(result.errors()).isEmpty();
        assertThat(result.memberRecords().size()).isEqualTo(115);
        assertThat(result.claims().size()).isEqualTo(directory == null ? 1 : 8);
        assertThat(result.claims().stream().filter(c -> c.closesGap()).count()).isEqualTo(directory == null ? 1 : 4);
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
                .mapToObj(i -> "{\"member_id\":\"m" + number + "-" + i + "\",\"first_name\":\"A\",\"last_name\":\"B\"}")
                .collect(java.util.stream.Collectors.joining(","));
        return "{\"type\":\"member_page\",\"page_number\":" + number + ",\"page_count\":5,\"records\":[" + records + "]}";
    }

    private MockMultipartFile json(String name, String value) {
        return new MockMultipartFile("files", name, "application/json", value.getBytes(StandardCharsets.UTF_8));
    }
}
