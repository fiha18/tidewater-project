package com.tidewater.ingest.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.ingest.domain.SourceClaim;
import com.tidewater.ingest.domain.SourceMember;
import org.springframework.web.multipart.MultipartFile;
import java.time.LocalDate;
import java.util.*;

public final class SourceFileValidator {
    private final ObjectMapper mapper = new ObjectMapper();

    public ValidatedSourceBatch validate(List<MultipartFile> files) {
        List<ValidationIssue> errors = new ArrayList<>();
        ValidatedSourceBatch.Metadata metadata = null;
        List<SourceMember> members = new ArrayList<>();
        List<SourceClaim> claims = new ArrayList<>();
        Set<Integer> pages = new HashSet<>();
        boolean claimsEnvelopeSeen = false;
        for (MultipartFile file : files) {
            JsonNode root;
            try { root = mapper.readTree(file.getInputStream()); }
            catch (Exception e) { errors.add(new ValidationIssue("MALFORMED_JSON")); continue; }
            if (root == null || !root.isObject()) { errors.add(new ValidationIssue("INVALID_ENVELOPE")); continue; }
            String type = text(root, "type");
            String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
            if (filename.startsWith("members-") && !"member_page".equals(type)) {
                errors.add(new ValidationIssue("WRONG_RECORD_TYPE"));
                errors.add(new ValidationIssue("INVALID_PAGE_ENVELOPE"));
                continue;
            }
            if ("metadata".equals(type)) {
                if (metadata != null) errors.add(new ValidationIssue("DUPLICATE_METADATA"));
                else { try { metadata = new ValidatedSourceBatch.Metadata(LocalDate.parse(textRequired(root, "snapshot_date"))); }
                       catch (Exception e) { errors.add(new ValidationIssue("INVALID_METADATA")); } }
            } else if ("member_page".equals(type)) {
                int page = root.path("page_number").asInt(-1);
                if (page < 1 || root.path("page_count").asInt(-1) != 5 || !root.path("records").isArray()) errors.add(new ValidationIssue("INVALID_PAGE_ENVELOPE"));
                if (!pages.add(page)) errors.add(new ValidationIssue("DUPLICATE_MEMBER_PAGE"));
                for (JsonNode row : root.path("records")) {
                    if (!row.isObject() || !row.path("member_id").isTextual()) errors.add(new ValidationIssue("INVALID_MEMBER_RECORD"));
                    else members.add(new SourceMember(text(row,"member_id"), text(row,"first_name"), text(row,"last_name"), text(row,"phone")));
                }
            } else if ("claims".equals(type)) {
                claimsEnvelopeSeen = true;
                if (!root.path("records").isArray()) { errors.add(new ValidationIssue("INVALID_CLAIMS_ENVELOPE")); continue; }
                for (JsonNode row : root.path("records")) {
                    if (!row.isObject() || !row.path("claim_id").isTextual()) errors.add(new ValidationIssue("INVALID_CLAIM_RECORD"));
                    else claims.add(new SourceClaim(text(row,"claim_id"), text(row,"member_id"), text(row,"measure_key"), parseDate(row,"service_date"), text(row,"claim_state"), row.path("closes_gap").asBoolean(false)));
                }
            } else errors.add(new ValidationIssue("WRONG_RECORD_TYPE"));
        }
        if (metadata == null) errors.add(new ValidationIssue("MISSING_METADATA"));
        for (int i=1;i<=5;i++) if (!pages.contains(i)) errors.add(new ValidationIssue("MISSING_MEMBER_PAGE"));
        if (!claimsEnvelopeSeen) errors.add(new ValidationIssue("MISSING_CLAIMS"));
        return new ValidatedSourceBatch(metadata, List.copyOf(members), List.copyOf(claims), List.copyOf(errors));
    }
    private String text(JsonNode n, String field) { return n.path(field).isTextual() ? n.path(field).textValue() : null; }
    private String textRequired(JsonNode n, String field) { String v=text(n,field); if(v==null) throw new IllegalArgumentException(); return v; }
    private LocalDate parseDate(JsonNode n,String f) { try { return LocalDate.parse(text(n,f)); } catch(Exception e) { return null; } }
}
