package com.tidewater.member.merge;
import com.tidewater.ingest.domain.SourceMember;
import com.tidewater.member.domain.*;
import java.time.Instant;
import java.util.*;
public final class MemberMergeService {
 public record MergeResult(MemberRecord member, Map<String,MergeDecision> decisions, Map<String,FieldValue<?>> provenance, boolean consentConflict) { public MergeResult { decisions=Map.copyOf(decisions); provenance=Map.copyOf(provenance); } }
 public MergeResult merge(MemberRecord c, SourceMember s, Instant t) { return merge(c,s,t,null); }
 public MergeResult merge(MemberRecord c, SourceMember s, Instant t, ConsentState incoming) {
  Instant prior=c.lastContactAt(); boolean newer=prior==null||t.isAfter(prior), equal=prior!=null&&t.equals(prior); Map<String,MergeDecision>d=new LinkedHashMap<>(); Map<String,FieldValue<?>>p=new LinkedHashMap<>();
  p.put("firstName",new FieldValue<>(c.firstName(),"existing",prior)); p.put("lastName",new FieldValue<>(c.lastName(),"existing",prior)); p.put("phone",new FieldValue<>(c.phone(),"existing",prior)); p.put("consent",new FieldValue<>(c.consentState(),"existing",prior));
  String f=pick("firstName",c.firstName(),s.firstName(),newer,equal,t,s.memberId(),d,p), l=pick("lastName",c.lastName(),s.lastName(),newer,equal,t,s.memberId(),d,p), ph=pick("phone",c.phone(),s.phone(),newer,equal,t,s.memberId(),d,p); ConsentState cs=c.consentState(); boolean conflict=false;
  if(incoming!=null) { if(newer){cs=incoming;d.put("consent",MergeDecision.APPLIED);p.put("consent",new FieldValue<>(incoming,"source",t));} else if(equal&&incoming!=cs){cs=restrictive(cs,incoming);d.put("consent",MergeDecision.CONFLICT_RESTRICTIVE);p.put("consent",new FieldValue<>(cs,"source",t));conflict=true;} else d.put("consent",MergeDecision.REJECTED_OLDER); } else d.put("consent",MergeDecision.PRESERVED_EXISTING);
  String key=c.sourceMemberKey()==null||c.sourceMemberKey().isBlank()?s.memberId():c.sourceMemberKey(); return new MergeResult(new MemberRecord(c.id(),c.tenantId(),key,f,l,ph,ph!=null&&!ph.isBlank(),cs,c.deceased(),c.attributionState(),newer?t:prior),d,p,conflict);
 }
 private String pick(String n,String old,String in,boolean newer,boolean equal,Instant t,String src,Map<String,MergeDecision>d,Map<String,FieldValue<?>>p){if(in==null||in.isBlank()){d.put(n,MergeDecision.PRESERVED_NULL);return old;}if(newer){d.put(n,MergeDecision.APPLIED);p.put(n,new FieldValue<>(in.trim(),src,t));return in.trim();}d.put(n,equal?MergeDecision.PRESERVED_EQUAL:MergeDecision.REJECTED_OLDER);return old;}
 private ConsentState restrictive(ConsentState a,ConsentState b){if(a==ConsentState.REVOKED||b==ConsentState.REVOKED)return ConsentState.REVOKED;if(a==ConsentState.UNKNOWN||b==ConsentState.UNKNOWN)return ConsentState.UNKNOWN;return ConsentState.GRANTED;}
}
