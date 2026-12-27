package com.tidewater.ingest.domain;
import com.fasterxml.jackson.databind.JsonNode;
public record SourceMember(String memberId, String firstName, String lastName, String phone, JsonNode attributes) {
 public SourceMember(String id,String first,String last,String phone){this(id,first,last,phone,null);}
}
