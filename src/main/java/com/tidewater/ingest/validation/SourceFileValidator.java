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
                JsonNode pageNode = root.path("page_number");
                int page = pageNode.isIntegralNumber() ? pageNode.intValue() : -1;
                boolean validPage = pageNode.isIntegralNumber() && page >= 1 && page <= 5;
                if (!validPage) errors.add(new ValidationIssue("INVALID_PAGE_NUMBER"));
                boolean validEnvelope = root.path("page_count").asInt(-1) == 5 && root.path("records").isArray();
                if (!validEnvelope) errors.add(new ValidationIssue("INVALID_PAGE_ENVELOPE"));
                if (!validPage || !validEnvelope) continue;
                if (!pages.add(page)) { errors.add(new ValidationIssue("DUPLICATE_MEMBER_PAGE")); continue; }
                for (JsonNode row : root.path("records")) {
                    if (!validMember(row, errors)) continue;
                    members.add(new SourceMember(text(row,"member_id"), text(row,"first_name"), text(row,"last_name"), text(row,"phone")));
                }
            } else if ("claims".equals(type)) {
                claimsEnvelopeSeen = true;
                if (!root.path("records").isArray()) { errors.add(new ValidationIssue("INVALID_CLAIMS_ENVELOPE")); continue; }
                for (JsonNode row : root.path("records")) {
                    if (!validClaim(row, errors)) continue;
                    claims.add(new SourceClaim(text(row,"claim_id"), text(row,"member_id"), text(row,"measure_key"), parseDate(row,"service_date"), text(row,"claim_state"), row.path("closes_gap").asBoolean(false)));
                }
            } else errors.add(new ValidationIssue("WRONG_RECORD_TYPE"));
        }
        if (metadata == null) errors.add(new ValidationIssue("MISSING_METADATA"));
        for (int i=1;i<=5;i++) if (!pages.contains(i)) errors.add(new ValidationIssue("MISSING_MEMBER_PAGE"));
        if (!claimsEnvelopeSeen) errors.add(new ValidationIssue("MISSING_CLAIMS"));
        return new ValidatedSourceBatch(metadata, members, claims, errors);
    }
    private String text(JsonNode n, String field) { return n.path(field).isTextual() ? n.path(field).textValue() : null; }
    private String textRequired(JsonNode n, String field) { String v=text(n,field); if(v==null) throw new IllegalArgumentException(); return v; }
    private LocalDate parseDate(JsonNode n,String f) { try { return LocalDate.parse(text(n,f)); } catch(Exception e) { return null; } }
    private boolean validMember(JsonNode row, List<ValidationIssue> errors) {
        if (!row.isObject() || !requiredText(row, "member_id") || !requiredText(row, "first_name") || !requiredText(row, "last_name")) {
            errors.add(new ValidationIssue("MISSING_MEMBER_FIELD")); return false;
        }
        String phone = text(row, "phone");
        if (phone != null && !phone.matches("[+0-9][0-9 ()-]{8,18}[0-9]")) { errors.add(new ValidationIssue("INVALID_MEMBER_PHONE")); return false; }
        return true;
    }
    private boolean requiredText(JsonNode row, String field) {
        return row.path(field).isTextual() && !row.path(field).textValue().isBlank();
    }
    private boolean validClaim(JsonNode row, List<ValidationIssue> errors) {
        if (!row.isObject() || !row.path("claim_id").isTextual() || row.path("claim_id").textValue().isBlank()) {
            errors.add(new ValidationIssue("MISSING_CLAIM_FIELD")); return false;
        }
        for (String field : List.of("member_id", "measure_key", "claim_state")) {
            if (!row.path(field).isTextual() || row.path(field).textValue().isBlank()) {
                errors.add(new ValidationIssue("MISSING_CLAIM_FIELD")); return false;
            }
        }
        if (parseDate(row, "service_date") == null) { errors.add(new ValidationIssue("INVALID_CLAIM_DATE")); return false; }
        if (!Set.of("qualifying", "informational", "unmatched").contains(text(row, "claim_state"))) {
            errors.add(new ValidationIssue("INVALID_CLAIM_STATE")); return false;
        }
        return true;
    }
}
