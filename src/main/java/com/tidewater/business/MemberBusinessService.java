package com.tidewater.business;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tidewater.ingest.IngestionService;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Stream;

@Service
public class MemberBusinessService {
 private final JdbcTemplate db;private final TenantTransactions tx;private final ObjectMapper mapper;private final WorklistPolicy policy;
 private final IngestionService ingestion;
 public MemberBusinessService(JdbcTemplate db,TenantTransactions tx,ObjectMapper mapper,WorklistPolicy policy,IngestionService ingestion){this.ingestion=ingestion;this.db=db;this.tx=tx;this.mapper=mapper;this.policy=policy;}
 private ObjectNode json(Object value){try{return value==null?mapper.createObjectNode():(ObjectNode)mapper.readTree(value.toString());}catch(Exception e){throw new IllegalStateException("INVALID_STORED_STATE");}}
 public Map<String,Object> ingest(UUID tenant,List<MultipartFile> files){
  var result = ingestion.ingest(tenant, files);
  return run(tenant, result.runId());
 }
 public Map<String,Object> lookup(UUID tenant,UUID member,String source){return tx.run(tenant,()->{
  List<Map<String,Object>> found=member!=null?db.queryForList("SELECT * FROM member WHERE tenant_id=? AND member_id=?",tenant,member):db.queryForList("SELECT m.* FROM member m JOIN source_member_mapping s ON s.tenant_id=m.tenant_id AND s.member_id=m.member_id WHERE m.tenant_id=? AND s.source_name='quillon' AND s.source_member_key=?",tenant,source);
  if(found.isEmpty())throw new BusinessException(404,"MEMBER_NOT_FOUND");return view(tenant,found.getFirst());
 });}
 private Map<String,Object> view(UUID tenant,Map<String,Object> row){
  var gaps=db.queryForList("SELECT measure_key FROM care_gap WHERE tenant_id=? AND member_id=? AND status='open' ORDER BY measure_key",String.class,tenant,row.get("member_id"));
  var out=new LinkedHashMap<String,Object>();out.put("memberId",row.get("member_id"));out.put("firstName",row.get("first_name"));out.put("lastName",row.get("last_name"));out.put("phone",row.get("phone"));out.put("careManager",row.get("care_manager"));out.put("riskTier",row.get("risk_tier"));out.put("lastContactAt",row.get("last_contact_at"));out.put("lastContactOutcome",row.get("last_contact_outcome"));out.put("openGaps",gaps);out.put("consent",row.get("consent_state"));out.put("deceased",row.get("deceased"));out.put("policy",policy.evaluate(row,gaps.size()));return out;
 }
 public List<Map<String,Object>> search(UUID tenant,String manager,int limit,int offset,boolean worklist){
  if(manager==null||manager.isBlank()||limit<1||limit>100||offset<0||offset>100000)throw new BusinessException(400,"INVALID_SEARCH");
  return tx.run(tenant,()->{
   if(!worklist)return db.queryForList("SELECT * FROM member WHERE tenant_id=? AND care_manager=? ORDER BY member_id LIMIT ? OFFSET ?",tenant,manager,limit,offset).stream().map(m->view(tenant,m)).toList();
   // The assessment batch is small. Ranking occurs before pagination; benchmark before large deployment.
   var views = db.queryForList("SELECT * FROM member WHERE tenant_id=? AND care_manager=?", tenant, manager)
           .stream().map(member -> view(tenant, member));
   return rankedWorklist(views, limit, offset);
  });
 }

 static List<Map<String, Object>> rankedWorklist(Stream<Map<String, Object>> views, int limit, int offset) {
  var order = Comparator.<Map<String, Object>>comparingInt(m -> (int) ((Map<?, ?>) m.get("policy")).get("score"))
          .reversed()
          .thenComparing(Comparator.<Map<String, Object>>comparingInt(m -> ((List<?>) m.get("openGaps")).size()).reversed())
          .thenComparing(m -> (Timestamp) m.get("lastContactAt"), Comparator.nullsFirst(Comparator.naturalOrder()))
          .thenComparing(m -> m.get("memberId").toString());
  return views.filter(m -> Boolean.TRUE.equals(((Map<?, ?>) m.get("policy")).get("eligible")))
          .sorted(order).skip(offset).limit(limit).toList();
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
