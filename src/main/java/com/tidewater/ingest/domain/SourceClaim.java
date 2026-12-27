package com.tidewater.ingest.domain;
import java.time.LocalDate;
public record SourceClaim(String claimId, String memberId, String measureKey, LocalDate serviceDate,
 String claimState, boolean closesGap, LocalDate receivedDate) {
 public SourceClaim(String id,String member,String measure,LocalDate date,String state,boolean closes){this(id,member,measure,date,state,closes,null);}
}
