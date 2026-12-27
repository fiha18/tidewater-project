package com.tidewater.business;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;
import java.util.*;

/** Each field carries its own event timestamp; contact time never dates demographics. */
public final class FactMerge {
 public record Result(ObjectNode facts,ObjectNode provenance){}
 public static Result merge(ObjectNode old,ObjectNode provenance,JsonNode incoming,LocalDate snapshot){
  ObjectNode facts=old.deepCopy(), times=provenance.deepCopy();
  incoming.fields().forEachRemaining(entry->{
   String field=entry.getKey();JsonNode value=entry.getValue();
   if(field.equals("member_id")||value.isNull()||(value.isTextual()&&value.asText().isBlank()))return;
   if(field.equals("phone")&&!validPhone(value.asText()))return;
   boolean contact=field.equals("last_contact_at")||field.equals("last_contact_outcome");
   Instant at=contact?(incoming.hasNonNull("last_contact_at")?Instant.parse(incoming.get("last_contact_at").asText()):null):snapshot.atStartOfDay(ZoneOffset.UTC).toInstant();
   if(at==null)return;
   Instant prior=times.has(field)?Instant.parse(times.get(field).path("eventTime").asText()):Instant.MIN;
   JsonNode current=facts.get(field);
   if(field.equals("outreach_consent")&&value.asText().equals("unknown")&&current!=null&&!current.asText().equals("unknown"))return;
   if(field.equals("deceased_date")&&current!=null)return;
   boolean apply=at.isAfter(prior)||current==null;
   if(at.equals(prior)&&current!=null){
    if(field.equals("outreach_consent"))apply=rank(value.asText())>rank(current.asText());
    else if(field.equals("open_gaps")){
     var union=new TreeSet<String>();current.forEach(n->union.add(n.asText()));value.forEach(n->union.add(n.asText()));
     var array=facts.arrayNode();union.forEach(array::add);facts.set(field,array);return;
    }else apply=value.toString().compareTo(current.toString())<0;
   }
   if(apply){facts.set(field,value.deepCopy());var p=times.putObject(field);p.put("source","quillon");p.put("eventTime",at.toString());}
  });
  return new Result(facts,times);
 }
 private static int rank(String s){return switch(s){case "revoked"->3;case "unknown"->2;default->1;};}
 public static boolean validPhone(String s){if(s==null)return false;String n=s.replaceAll("\\D","");return n.length()==10||(n.length()==11&&n.startsWith("1"));}
}
