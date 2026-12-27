package com.tidewater.business;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tidewater.ingest.domain.*;
import com.tidewater.ingest.validation.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class MemberBusinessService {
 private final JdbcTemplate db;private final TenantTransactions tx;private final ObjectMapper mapper;private final WorklistPolicy policy;
 public MemberBusinessService(JdbcTemplate db,TenantTransactions tx,ObjectMapper mapper,WorklistPolicy policy){this.db=db;this.tx=tx;this.mapper=mapper;this.policy=policy;}
 private ObjectNode json(Object value){try{return value==null?mapper.createObjectNode():(ObjectNode)mapper.readTree(value.toString());}catch(Exception e){throw new IllegalStateException("INVALID_STORED_STATE");}}
 private static UUID id(String value){return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));}
 private static String text(JsonNode n,String key){return n.hasNonNull(key)?n.get(key).asText():null;}
 private static Timestamp timestamp(String value){return value==null?null:Timestamp.from(Instant.parse(value));}
 private void ensureTenant(UUID tenant){db.update("INSERT INTO tenant(tenant_id,tenant_key,display_name) VALUES (?,?,?) ON CONFLICT DO NOTHING",tenant,tenant.toString(),"Tenant");}
 public Map<String,Object> ingest(UUID tenant,List<MultipartFile> files){
  if(files==null||files.isEmpty()||files.size()>16)throw new BusinessException(400,"INVALID_FILE_COUNT");
  var batch=new SourceFileValidator().validate(files);UUID run=UUID.randomUUID();
  tx.run(tenant,()->{ensureTenant(tenant);db.update("INSERT INTO ingestion_run(tenant_id,run_id,status,files_processed,records_received) VALUES (?,?,'started',?,?)",tenant,run,files.size(),batch.memberRecords().size()+batch.claims().size());return null;});
  try{return tx.run(tenant,()->{
   tx.lock(tenant);
   if(!batch.errors().isEmpty()){
    batch.errors().forEach(e->db.update("INSERT INTO ingestion_reject(tenant_id,reject_id,run_id,reason_code) VALUES (?,?,?,?)",tenant,UUID.randomUUID(),run,e.reasonCode()));
    db.update("UPDATE ingestion_run SET status='rejected',completed_at=now(),rejected_count=? WHERE tenant_id=? AND run_id=?",batch.errors().size(),tenant,run);return run(tenant,run);
   }
   int inserted=0,updated=0,unchanged=0;
   var sorted=batch.memberRecords().stream().sorted(Comparator.comparing(SourceMember::memberId).thenComparing(m->m.attributes().toString())).toList();
   for(var source:sorted){
    ObjectNode canonical=mapper.createObjectNode();var keys=new TreeSet<String>();source.attributes().fieldNames().forEachRemaining(keys::add);keys.forEach(k->canonical.set(k,source.attributes().get(k)));
    String fingerprint=id("quillon|"+batch.metadata().snapshotDate()+"|"+canonical).toString();
    int fresh=db.update("INSERT INTO source_event(tenant_id,event_id,source_name,event_fingerprint,event_time) VALUES (?,?,'quillon',?,?) ON CONFLICT DO NOTHING",tenant,id(tenant+fingerprint),fingerprint,Timestamp.from(batch.metadata().snapshotDate().atStartOfDay(ZoneOffset.UTC).toInstant()));
    if(fresh==0){unchanged++;continue;}
    var mapped=db.queryForList("SELECT member_id FROM source_member_mapping WHERE tenant_id=? AND source_name='quillon' AND source_member_key=?",tenant,source.memberId());
    UUID member=mapped.isEmpty()?null:(UUID)mapped.getFirst().get("member_id");
    if(member==null){
     // Require exact names, birth year, sex and valid phone; never match by phone alone.
     JsonNode a=source.attributes();
     var candidates=FactMerge.validPhone(source.phone())&&a.hasNonNull("birth_year")&&a.hasNonNull("sex")?db.queryForList("SELECT member_id FROM member WHERE tenant_id=? AND lower(trim(first_name))=lower(trim(?)) AND lower(trim(last_name))=lower(trim(?)) AND facts->>'birth_year'=? AND facts->>'sex'=? AND regexp_replace(phone,'[^0-9]','','g')=?",tenant,source.firstName(),source.lastName(),a.get("birth_year").asText(),a.get("sex").asText(),source.phone().replaceAll("\\D","")):List.<Map<String,Object>>of();
     if(candidates.size()==1)member=(UUID)candidates.getFirst().get("member_id");
     else {member=id(tenant+"|quillon|"+source.memberId());db.update("INSERT INTO member(tenant_id,member_id,source_member_key,identity_review_state) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",tenant,member,source.memberId(),candidates.size()>1?"ambiguous":"clear");inserted++;}
     db.update("INSERT INTO source_member_mapping(tenant_id,source_name,source_member_key,member_id) VALUES (?,'quillon',?,?)",tenant,source.memberId(),member);
    }else updated++;
    var row=db.queryForMap("SELECT facts,field_provenance FROM member WHERE tenant_id=? AND member_id=?",tenant,member);
    var merged=FactMerge.merge(json(row.get("facts")),json(row.get("field_provenance")),source.attributes(),batch.metadata().snapshotDate());var f=merged.facts();
    db.update("UPDATE member SET facts=?::jsonb,field_provenance=?::jsonb,first_name=?,last_name=?,phone=?,phone_valid=?,consent_state=?,deceased=?,care_manager=?,risk_tier=?,last_contact_at=?,last_contact_outcome=?,contact_remediation=?,snapshot_date=GREATEST(snapshot_date,?),updated_at=now() WHERE tenant_id=? AND member_id=?",
     f.toString(),merged.provenance().toString(),text(f,"first_name"),text(f,"last_name"),text(f,"phone"),FactMerge.validPhone(text(f,"phone")),Objects.toString(text(f,"outreach_consent"),"unknown"),f.hasNonNull("deceased_date"),text(f,"care_manager"),f.hasNonNull("risk_tier")?f.get("risk_tier").asInt():null,timestamp(text(f,"last_contact_at")),text(f,"last_contact_outcome"),"wrong_number".equals(text(f,"last_contact_outcome")),batch.metadata().snapshotDate(),tenant,member);
    if(source.attributes().hasNonNull("open_gaps")){
     var gaps=new TreeSet<String>();f.path("open_gaps").forEach(g->gaps.add(g.asText()));
     LocalDate gapDate=Instant.parse(merged.provenance().path("open_gaps").path("eventTime").asText()).atZone(ZoneOffset.UTC).toLocalDate();
     db.update("UPDATE care_gap SET status='closed',snapshot_date=? WHERE tenant_id=? AND member_id=? AND snapshot_date < ?",gapDate,tenant,member,gapDate);
     for(String gap:gaps)db.update("INSERT INTO care_gap(tenant_id,gap_id,member_id,measure_key,status,snapshot_date) VALUES (?,?,?,?,'open',?) ON CONFLICT (tenant_id,member_id,measure_key) DO UPDATE SET status='open',snapshot_date=EXCLUDED.snapshot_date WHERE care_gap.snapshot_date<=EXCLUDED.snapshot_date AND NOT (care_gap.status='closed' AND care_gap.provenance->>'source'='claim' AND care_gap.snapshot_date>=EXCLUDED.snapshot_date)",tenant,id(tenant+"|"+member+"|"+gap),member,gap,gapDate);
    }
   }
   for(var c:batch.claims())db.update("INSERT INTO claim(tenant_id,claim_id,external_claim_key,source_member_key,measure_key,service_date,received_date,claim_state,closes_gap) VALUES (?,?,?,?,?,?,?,'unmatched',?) ON CONFLICT DO NOTHING",tenant,id(tenant+"|"+c.claimId()),c.claimId(),c.memberId(),c.measureKey(),c.serviceDate(),c.receivedDate(),c.closesGap());
   db.update("UPDATE claim c SET member_id=m.member_id,claim_state=CASE WHEN c.closes_gap THEN 'qualifying' ELSE 'informational' END FROM source_member_mapping m WHERE c.tenant_id=? AND m.tenant_id=c.tenant_id AND m.source_name='quillon' AND m.source_member_key=c.source_member_key AND c.member_id IS NULL",tenant);
   db.update("UPDATE care_gap g SET status='closed',snapshot_date=c.service_date,provenance=jsonb_build_object('source','claim','eventTime',c.service_date::text) FROM (SELECT tenant_id,member_id,measure_key,max(service_date) service_date FROM claim WHERE tenant_id=? AND closes_gap AND claim_state='qualifying' AND service_date BETWEEN DATE '2026-01-01' AND DATE '2026-12-31' GROUP BY tenant_id,member_id,measure_key) c WHERE g.tenant_id=c.tenant_id AND g.member_id=c.member_id AND g.measure_key=c.measure_key AND c.service_date>=g.snapshot_date",tenant);
   db.update("UPDATE ingestion_run SET status='completed',completed_at=now(),inserted_count=?,updated_count=?,unchanged_count=?,ambiguous_count=(SELECT count(*) FROM member WHERE tenant_id=? AND identity_review_state='ambiguous') WHERE tenant_id=? AND run_id=?",inserted,updated,unchanged,tenant,tenant,run);
   return run(tenant,run);
  });}catch(RuntimeException e){tx.run(tenant,()->{db.update("UPDATE ingestion_run SET status='failed',completed_at=now() WHERE tenant_id=? AND run_id=?",tenant,run);db.update("INSERT INTO ingestion_reject(tenant_id,reject_id,run_id,reason_code) VALUES (?,?,?,'PROCESSING_FAILED')",tenant,UUID.randomUUID(),run);return null;});throw new BusinessException(500,"INGESTION_FAILED");}
 }
 public Map<String,Object> lookup(UUID tenant,UUID member,String source){return tx.run(tenant,()->{
  List<Map<String,Object>> found=member!=null?db.queryForList("SELECT * FROM member WHERE tenant_id=? AND member_id=?",tenant,member):db.queryForList("SELECT m.* FROM member m JOIN source_member_mapping s ON s.tenant_id=m.tenant_id AND s.member_id=m.member_id WHERE m.tenant_id=? AND s.source_name='quillon' AND s.source_member_key=?",tenant,source);
  if(found.isEmpty())throw new BusinessException(404,"MEMBER_NOT_FOUND");return view(tenant,found.getFirst());
 });}
 private Map<String,Object> view(UUID tenant,Map<String,Object> row){
  var gaps=db.queryForList("SELECT measure_key FROM care_gap WHERE tenant_id=? AND member_id=? AND status='open' ORDER BY measure_key",String.class,tenant,row.get("member_id"));
  var out=new LinkedHashMap<String,Object>();out.put("memberId",row.get("member_id"));out.put("firstName",row.get("first_name"));out.put("lastName",row.get("last_name"));out.put("phone",row.get("phone"));out.put("careManager",row.get("care_manager"));out.put("riskTier",row.get("risk_tier"));out.put("lastContactAt",row.get("last_contact_at"));out.put("lastContactOutcome",row.get("last_contact_outcome"));out.put("openGaps",gaps);out.put("consent",row.get("consent_state"));out.put("deceased",row.get("deceased"));out.put("policy",policy.evaluate(row,gaps.size()));return out;
 }
 @SuppressWarnings("unchecked")
 public List<Map<String,Object>> search(UUID tenant,String manager,int limit,int offset,boolean worklist){
  if(manager==null||manager.isBlank()||limit<1||limit>100||offset<0||offset>100000)throw new BusinessException(400,"INVALID_SEARCH");
  return tx.run(tenant,()->{
   if(!worklist)return db.queryForList("SELECT * FROM member WHERE tenant_id=? AND care_manager=? ORDER BY member_id LIMIT ? OFFSET ?",tenant,manager,limit,offset).stream().map(m->view(tenant,m)).toList();
   // The assessment batch is small. Ranking occurs before pagination; benchmark before large deployment.
   var all=db.queryForList("SELECT * FROM member WHERE tenant_id=? AND care_manager=?",tenant,manager).stream().map(m->view(tenant,m)).filter(m->Boolean.TRUE.equals(((Map<String,Object>)m.get("policy")).get("eligible"))).sorted(Comparator.<Map<String,Object>>comparingInt(m->(Integer)((Map<String,Object>)m.get("policy")).get("score")).reversed().thenComparing(Comparator.<Map<String,Object>>comparingInt(m->((List<?>)m.get("openGaps")).size()).reversed()).thenComparing(m->(Timestamp)m.get("lastContactAt"),Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(m->m.get("memberId").toString())).skip(offset).limit(limit).toList();return all;
  });
 }
 public Map<String,Object> outcome(UUID tenant,UUID member,String key,String type,Instant at){
  if(member==null||key==null||key.isBlank()||key.length()>128||type==null||!Set.of("reached","voicemail","no_answer","wrong_number","declined","scheduled").contains(type)||at==null||at.isAfter(Instant.now().plusSeconds(300)))throw new BusinessException(400,"INVALID_OUTCOME");
  return tx.run(tenant,()->{
   tx.lock(tenant);
   var rows=db.queryForList("SELECT * FROM member WHERE tenant_id=? AND member_id=? FOR UPDATE",tenant,member);if(rows.isEmpty())throw new BusinessException(404,"MEMBER_NOT_FOUND");
   var prior=db.queryForList("SELECT * FROM outcome WHERE tenant_id=? AND idempotency_key=?",tenant,key);
   if(!prior.isEmpty()){
    var p=prior.getFirst();if(!member.equals(p.get("member_id"))||!type.equals(p.get("outcome_type"))||!at.equals(((Timestamp)p.get("occurred_at")).toInstant()))throw new BusinessException(409,"IDEMPOTENCY_CONFLICT");return Map.of("outcomeId",p.get("outcome_id"),"replayed",true);
   }
   UUID oid=UUID.randomUUID();db.update("INSERT INTO outcome(tenant_id,outcome_id,member_id,idempotency_key,outcome_type,occurred_at) VALUES (?,?,?,?,?,?)",tenant,oid,member,key,type,Timestamp.from(at));
   var row=rows.getFirst();ObjectNode facts=json(row.get("facts")),provenance=json(row.get("field_provenance"));
   Instant last=row.get("last_contact_at")==null?Instant.MIN:((Timestamp)row.get("last_contact_at")).toInstant();
   if(at.isAfter(last)||(at.equals(last)&&("wrong_number".equals(type)||!"wrong_number".equals(row.get("last_contact_outcome"))&&type.compareTo(Objects.toString(row.get("last_contact_outcome"),"~"))<0))){
    facts.put("last_contact_at",at.toString());facts.put("last_contact_outcome",type);
    for(String field:List.of("last_contact_at","last_contact_outcome")){var p=provenance.putObject(field);p.put("source","local_outcome");p.put("eventTime",at.toString());}
    db.update("UPDATE member SET last_contact_at=?,last_contact_outcome=?,contact_remediation=?,facts=?::jsonb,field_provenance=?::jsonb,updated_at=now() WHERE tenant_id=? AND member_id=?",Timestamp.from(at),type,type.equals("wrong_number"),facts.toString(),provenance.toString(),tenant,member);
   }
   return Map.of("outcomeId",oid,"replayed",false);
  });
 }
 public List<Map<String,Object>> runs(UUID tenant){return tx.run(tenant,()->db.queryForList("SELECT * FROM ingestion_run WHERE tenant_id=? ORDER BY started_at DESC LIMIT 100",tenant));}
 public Map<String,Object> run(UUID tenant,UUID run){return tx.run(tenant,()->{var rows=db.queryForList("SELECT * FROM ingestion_run WHERE tenant_id=? AND run_id=?",tenant,run);if(rows.isEmpty())throw new BusinessException(404,"RUN_NOT_FOUND");var r=rows.getFirst();r.put("rejects",db.queryForList("SELECT reason_code,count(*) AS count FROM ingestion_reject WHERE tenant_id=? AND run_id=? GROUP BY reason_code",tenant,run));return r;});}
 public Map<String,Object> counts(UUID tenant){return tx.run(tenant,()->{var result=new LinkedHashMap<String,Object>();for(String table:List.of("member","claim","care_gap","outcome","ingestion_run","ingestion_reject"))result.put(table,db.queryForObject("SELECT count(*) FROM "+table+" WHERE tenant_id=?",Long.class,tenant));result.put("unmatchedClaims",db.queryForObject("SELECT count(*) FROM claim WHERE tenant_id=? AND claim_state='unmatched'",Long.class,tenant));return result;});}
}
