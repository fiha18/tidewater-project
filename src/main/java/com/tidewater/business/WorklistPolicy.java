package com.tidewater.business;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Component
public class WorklistPolicy {
 private final Clock clock;private final int riskWeight,gapWeight;private final String version;
 @Autowired
 public WorklistPolicy(@Value("${app.reference-date:2026-12-16}") String date,
  @Value("${app.policy.risk-weight:100}") int riskWeight,@Value("${app.policy.gap-weight:10}") int gapWeight,
  @Value("${app.policy.version:provisional-v1}") String version){
  this(date.isBlank()?Clock.systemUTC():Clock.fixed(LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant(),ZoneOffset.UTC),riskWeight,gapWeight,version);
 }
 public WorklistPolicy(Clock clock,int riskWeight,int gapWeight,String version){this.clock=clock;this.riskWeight=riskWeight;this.gapWeight=gapWeight;this.version=version;}
 public Map<String,Object> evaluate(Map<String,Object> m,int gaps){
  var reasons=new ArrayList<String>();
  if(!"granted".equals(m.get("consent_state")))reasons.add("CONSENT_"+Objects.toString(m.get("consent_state"),"unknown").toUpperCase(Locale.ROOT));
  if(Boolean.TRUE.equals(m.get("deceased")))reasons.add("DECEASED");
  if(!"active".equals(m.get("attribution_state")))reasons.add("INACTIVE_ATTRIBUTION");
  if("ambiguous".equals(m.get("identity_review_state")))reasons.add("IDENTITY_REVIEW");
  if(!Boolean.TRUE.equals(m.get("phone_valid")))reasons.add("INVALID_PHONE");
  if(Boolean.TRUE.equals(m.get("contact_remediation")))reasons.add("CONTACT_REMEDIATION");
  if(gaps==0)reasons.add("NO_OPEN_GAPS");
  Object contact=m.get("last_contact_at");Instant at=contact instanceof java.sql.Timestamp t?t.toInstant():contact instanceof Instant t?t:null;
  long days=at==null?Long.MAX_VALUE:ChronoUnit.DAYS.between(at.atZone(ZoneOffset.UTC).toLocalDate(),LocalDate.now(clock));
  int recency=at==null?30:days>90?25:days>60?20:days>30?15:days>7?5:0;
  int risk=m.get("risk_tier") instanceof Number n?n.intValue()*riskWeight:0;
  return Map.of("eligible",reasons.isEmpty(),"reasons",reasons,"policyVersion",version,"score",reasons.isEmpty()?risk+gaps*gapWeight+recency:0,
   "contributions",Map.of("risk",risk,"gaps",gaps*gapWeight,"recency",recency));
 }
}
