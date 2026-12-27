package com.tidewater.ingest.validation;

import com.fasterxml.jackson.databind.*;
import com.tidewater.ingest.domain.*;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Validates the vendor export contract. Error codes never include source values. */
public final class SourceFileValidator {
 private final ObjectMapper mapper = new ObjectMapper();
 public ValidatedSourceBatch validate(List<MultipartFile> files) {
  var errors=new ArrayList<ValidationIssue>(); var members=new ArrayList<SourceMember>(); var claims=new ArrayList<SourceClaim>();
  int recordsReceived = 0;
  var pages=new HashSet<Integer>(); LocalDate snapshot=null; boolean metadata=false,claimsSeen=false;
  // Older typed bundles put the snapshot date in metadata, which can arrive last.
  boolean typed = files.stream().anyMatch(f -> "claims.json".equals(f.getOriginalFilename()));
  if (typed) {
   for (var file : files) {
    if (!"metadata.json".equals(file.getOriginalFilename())) continue;
    try (var input = file.getInputStream()) {
     snapshot = LocalDate.parse(mapper.readTree(input).path("snapshot_date").asText());
    } catch (Exception ignored) {
     errors.add(new ValidationIssue("INVALID_METADATA"));
    }
   }
  }
  for(var file:files){
   JsonNode root;
   try(var in=file.getInputStream()){root=mapper.readTree(in);}catch(Exception e){errors.add(new ValidationIssue("MALFORMED_JSON"));continue;}
   if(root==null||!root.isObject()){errors.add(new ValidationIssue("INVALID_ENVELOPE"));continue;}
   String name=Objects.toString(file.getOriginalFilename(),"");
   if(name.equals("metadata.json")){
    if(metadata)errors.add(new ValidationIssue("DUPLICATE_METADATA"));
    metadata=true;
    if (typed && "metadata".equals(root.path("type").asText())) continue;
    if(!root.path("api_version").isTextual()||root.path("pagination").path("page_size").asInt()!=25||!root.path("fields").isObject())errors.add(new ValidationIssue("INVALID_METADATA"));
   }else if(root.has("page")||name.startsWith("members")){
    if (typed) {
     if (!"member_page".equals(root.path("type").asText())) {
      errors.add(new ValidationIssue("WRONG_RECORD_TYPE"));
      errors.add(new ValidationIssue("INVALID_PAGE_ENVELOPE"));
      continue;
     }
     var pageNode = (com.fasterxml.jackson.databind.node.ObjectNode) root;
     pageNode.set("page", root.path("page_number"));
     pageNode.set("total_pages", root.path("page_count"));
     pageNode.set("data", root.path("records"));
     pageNode.put("page_size", 25);
     int number = root.path("page").asInt();
     pageNode.put("next_page", number == 5 ? null : "/v1/members?page=" + (number + 1));
     if (snapshot != null) pageNode.put("snapshot_date", snapshot.toString());
    }
    if (root.path("data").isArray()) recordsReceived += root.path("data").size();
    int page=root.path("page").asInt(-1);
    if(!root.path("page").isIntegralNumber()||page<1||page>5){errors.add(new ValidationIssue("INVALID_PAGE_NUMBER"));continue;}
    if(root.path("total_pages").asInt()!=5||root.path("page_size").asInt()!=25||!root.path("data").isArray()||root.path("data").size()>25||!root.has("next_page")||(page==5?!root.path("next_page").isNull():!root.path("next_page").asText().equals("/v1/members?page="+(page+1)))){errors.add(new ValidationIssue("INVALID_PAGE_ENVELOPE"));continue;}
    LocalDate date;
    try{date=LocalDate.parse(root.path("snapshot_date").asText());}catch(Exception e){errors.add(new ValidationIssue("INVALID_SNAPSHOT_DATE"));continue;}
    if(snapshot!=null&&!snapshot.equals(date))errors.add(new ValidationIssue("INCONSISTENT_SNAPSHOT")); snapshot=date;
    if(!pages.add(page)){errors.add(new ValidationIssue("DUPLICATE_MEMBER_PAGE"));continue;}
    for(var row:root.path("data")){
     if(blank(row,"member_id")||blank(row,"first_name")||blank(row,"last_name")){errors.add(new ValidationIssue("MISSING_MEMBER_FIELD"));continue;}
     try{
      if(row.hasNonNull("last_contact_at"))Instant.parse(row.get("last_contact_at").asText());
      if(row.hasNonNull("deceased_date"))LocalDate.parse(row.get("deceased_date").asText());
      if(row.hasNonNull("risk_tier")&&(!row.get("risk_tier").isIntegralNumber()||row.get("risk_tier").asInt()<1||row.get("risk_tier").asInt()>4))throw new IllegalArgumentException();
      if(row.hasNonNull("outreach_consent")&&!Set.of("granted","revoked","unknown").contains(row.get("outreach_consent").asText()))throw new IllegalArgumentException();
      if(row.hasNonNull("open_gaps")){if(!row.get("open_gaps").isArray())throw new IllegalArgumentException();for(var gap:row.get("open_gaps"))if(!gap.isTextual()||gap.asText().isBlank())throw new IllegalArgumentException();}
     }catch(Exception e){errors.add(new ValidationIssue("INVALID_MEMBER_FIELD"));continue;}
     if (typed && row.hasNonNull("phone") && !com.tidewater.business.FactMerge.validPhone(text(row,"phone"))) {
      errors.add(new ValidationIssue("INVALID_MEMBER_PHONE"));
      continue;
     }
     members.add(new SourceMember(row.get("member_id").asText(),row.get("first_name").asText(),row.get("last_name").asText(),text(row,"phone"),row.deepCopy()));
    }
   } else if (typed && name.equals("claims.json") && "claims".equals(root.path("type").asText())) {
    if (claimsSeen) errors.add(new ValidationIssue("DUPLICATE_CLAIMS"));
    claimsSeen = true;
    if (root.path("records").isArray()) recordsReceived += root.path("records").size();
    if (!root.path("records").isArray()) errors.add(new ValidationIssue("INVALID_CLAIMS_ENVELOPE"));
    for (var row : root.path("records")) {
     if (blank(row,"claim_id") || blank(row,"member_id") || blank(row,"measure_key") || blank(row,"claim_state")) {
      errors.add(new ValidationIssue("MISSING_CLAIM_FIELD"));
      continue;
     }
     try {
      var date = LocalDate.parse(row.path("service_date").asText());
      boolean closes = "qualifying".equals(text(row,"claim_state")) && row.path("closes_gap").asBoolean(false);
      claims.add(new SourceClaim(text(row,"claim_id"), text(row,"member_id"), text(row,"measure_key"),
          date, text(row,"claim_state"), closes));
     } catch (java.time.format.DateTimeParseException invalidDate) {
      errors.add(new ValidationIssue("INVALID_CLAIM_DATE"));
     }
    }
   }else if(name.equals("recent_claims.json")){
    if(claimsSeen)errors.add(new ValidationIssue("DUPLICATE_CLAIMS"));claimsSeen=true;
    if (root.path("data").isArray()) recordsReceived += root.path("data").size();
    if(!root.path("data").isArray()){errors.add(new ValidationIssue("INVALID_CLAIMS_ENVELOPE"));continue;}
    for(var row:root.path("data")){
     if(blank(row,"member_id")||blank(row,"code")||blank(row,"note")){errors.add(new ValidationIssue("MISSING_CLAIM_FIELD"));continue;}
     try{
      var service=LocalDate.parse(row.path("service_date").asText());var received=LocalDate.parse(row.path("received_date").asText());
      boolean closes="closes_gap".equals(row.get("note").asText());
      if(!closes&&!"informational".equals(row.get("note").asText()))throw new IllegalArgumentException();
      String key=UUID.nameUUIDFromBytes((row.get("member_id").asText()+"|"+row.get("code").asText()+"|"+service+"|"+received+"|"+row.get("note").asText()).getBytes(StandardCharsets.UTF_8)).toString();
      claims.add(new SourceClaim(key,row.get("member_id").asText(),row.get("code").asText(),service,closes?"qualifying":"informational",closes,received));
     }catch(Exception e){errors.add(new ValidationIssue("INVALID_CLAIM_DATE"));}
    }
   }else errors.add(new ValidationIssue("WRONG_RECORD_TYPE"));
  }
  if(!metadata)errors.add(new ValidationIssue("MISSING_METADATA"));if(!claimsSeen)errors.add(new ValidationIssue("MISSING_CLAIMS"));
  for(int p=1;p<=5;p++)if(!pages.contains(p))errors.add(new ValidationIssue("MISSING_MEMBER_PAGE"));
  return new ValidatedSourceBatch(snapshot==null?null:new ValidatedSourceBatch.Metadata(snapshot),members,claims,errors,recordsReceived);
 }
 private static boolean blank(JsonNode n,String f){return !n.path(f).isTextual()||n.path(f).asText().isBlank();}
 private static String text(JsonNode n,String f){return n.path(f).isTextual()?n.path(f).asText():null;}
}
