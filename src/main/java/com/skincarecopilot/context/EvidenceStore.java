package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.Clock;
import java.util.*;

/** Durable tool evidence. Public factual reuse requires an explicit server-verified semantic version. */
@Service
public class EvidenceStore {
    public enum Kind { PRODUCT_FACT,QUOTE,KNOWLEDGE,TOOL,PRIVATE }
    public enum Status { AVAILABLE,PARTIAL,UNKNOWN,EXPIRED,STALE,NOT_FOUND }
    public record Reference(String id,String semanticVersion,Kind kind,long expiresAt){}
    public record Page(String evidenceSetId,Status status,String content,int nextOffset,boolean complete,String semanticVersion,String format){}
    private record Saved(Reference reference,ContextScope scope,String raw){}
    private final JdbcTemplate jdbc;private final ObjectMapper json;private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public EvidenceStore(JdbcTemplate jdbc,ObjectMapper json){this(jdbc,json,Clock.systemUTC());}
    public EvidenceStore(JdbcTemplate jdbc,ObjectMapper json,Clock clock){this.jdbc=jdbc;this.json=json;this.clock=clock;}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Reference write(ContextScope scope,Kind kind,String semanticVersion,String raw,long ttlMillis){
        if(raw==null||ContextBudget.estimate(raw)>2_097_152||ttlMillis<1||ttlMillis>86_400_000L
                ||semanticVersion==null||semanticVersion.length()>128)throw new IllegalArgumentException("Evidence write exceeds limits");
        String id=UUID.randomUUID().toString();long expiry=clock.millis()+ttlMillis;
        jdbc.update("INSERT INTO context_evidence_set(evidence_id,owner_id,session_id,context_id,role_name,request_revision,kind,semantic_version,expires_at,raw_text) VALUES (?,?,?,?,?,?,?,?,?,?)",
                id,scope.owner(),scope.session(),scope.contextId(),scope.role(),scope.revision(),kind.name(),semanticVersion,expiry,raw);
        return new Reference(id,semanticVersion,kind,expiry);
    }
    private Saved lookup(String id){
        if(id==null||!id.matches("[A-Za-z0-9-]{36}"))return null;
        return jdbc.query("SELECT * FROM context_evidence_set WHERE evidence_id=?",(r,n)->new Saved(
                new Reference(id,r.getString("semantic_version"),Kind.valueOf(r.getString("kind")),r.getLong("expires_at")),
                new ContextScope(r.getString("owner_id"),r.getString("session_id"),r.getString("context_id"),r.getString("role_name"),r.getString("request_revision")),r.getString("raw_text")),id).stream().findFirst().orElse(null);
    }
    @Transactional
    public void grant(String id,ContextScope issuer,ContextScope reader,String verifiedSemanticVersion){
        var saved=lookup(id);
        if(saved==null||!saved.scope.key().equals(issuer.key())||!issuer.sameTask(reader)||saved.reference.expiresAt<=clock.millis())throw new SecurityException("Evidence grant denied");
        boolean publicMatch=saved.reference.kind==Kind.PRODUCT_FACT&&saved.reference.semanticVersion.equals(verifiedSemanticVersion);
        if(!saved.scope.revision().equals(issuer.revision())&&!publicMatch)throw new SecurityException("Evidence version is stale");
        if(!reader.revision().equals(saved.scope.revision())&&!publicMatch)throw new SecurityException("Evidence version is stale");
        if((saved.reference.kind==Kind.PRIVATE||saved.reference.kind==Kind.TOOL)&&!issuer.role().equals(reader.role()))throw new SecurityException("Private evidence cannot cross roles");
        if(reader.role().contains("QUOTE")&&saved.reference.kind!=Kind.QUOTE&&saved.reference.kind!=Kind.PRODUCT_FACT)throw new SecurityException("Quote role evidence denied");
        com.skincarecopilot.storage.SqlUpsert.write(jdbc,"context_evidence_grant",List.of("evidence_id","reader_key","request_revision"),List.of("evidence_id","reader_key"),id,reader.key(),reader.revision());
    }
    public Page read(String id,ContextScope reader,int offset,int requestedBytes,List<String> fields){return read(id,reader,offset,requestedBytes,fields,null);}
    public Page read(String id,ContextScope reader,int offset,int requestedBytes,List<String> fields,String verifiedSemanticVersion){
        if(offset<0||requestedBytes<512||requestedBytes>4096||fields==null||fields.size()>16||fields.stream().anyMatch(f->!f.matches("[A-Za-z0-9_]{1,64}")))throw new IllegalArgumentException("Invalid evidence page");
        var s=lookup(id);
        if(s==null||!s.scope.sameTask(reader))return empty(id,Status.NOT_FOUND);
        if(!s.scope.role().equals(reader.role())&&jdbc.queryForObject("SELECT COUNT(*) FROM context_evidence_grant WHERE evidence_id=? AND reader_key=? AND request_revision=?",Integer.class,id,reader.key(),reader.revision())!=1)return empty(id,Status.NOT_FOUND);
        if(s.reference.expiresAt<=clock.millis())return empty(id,Status.EXPIRED);
        if(!s.scope.revision().equals(reader.revision())&&!(s.reference.kind==Kind.PRODUCT_FACT&&s.reference.semanticVersion.equals(verifiedSemanticVersion)))return empty(id,Status.STALE);
        String text=s.raw;String format="TEXT_FRAGMENT";
        if(!fields.isEmpty()){
            try{
                var source=json.readTree(text);var out=json.createObjectNode();
                for(String field:fields)if(source.isObject()&&source.has(field))out.set(field,source.get(field));
                if(out.isEmpty())return new Page(id,Status.UNKNOWN,"{}",-1,false,s.reference.semanticVersion,"JSON_FIELD_PROJECTION");
                text=out.toString();format="JSON_FRAGMENT";
            }catch(Exception e){throw new IllegalArgumentException("Evidence does not support field projection");}
        }
        int count=text.codePointCount(0,text.length());if(offset>count)throw new IllegalArgumentException("Invalid evidence cursor");
        int start=text.offsetByCodePoints(0,offset);int fragment=Math.max(0,requestedBytes-384);
        for(int attempt=0;attempt<16;attempt++){
            String chunk=ContextBudget.prefix(text.substring(start),fragment);
            int next=offset+chunk.codePointCount(0,chunk.length());boolean done=next==count;
            var page=new Page(id,done?Status.AVAILABLE:Status.PARTIAL,chunk,done?-1:next,done,s.reference.semanticVersion,format);
            try{if(ContextBudget.estimate(json.writeValueAsString(page))<=requestedBytes)return page;}
            catch(Exception e){throw new IllegalStateException("Cannot serialize evidence page",e);}
            fragment/=2;
        }
        throw new ContextLimitException();
    }
    /** The authenticated human owner may inspect their own evidence; model tools use the stricter scoped read above. */
    public Page readForOwner(String id,String owner,int offset,int bytes,List<String> fields){
        var s=lookup(id);if(s==null||!s.scope.owner().equals(owner))return empty(id,Status.NOT_FOUND);
        return read(id,s.scope,offset,bytes,fields);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public int purgeExpired(){
        var ids=jdbc.query("SELECT evidence_id FROM context_evidence_set WHERE expires_at<=? ORDER BY expires_at LIMIT 256",(r,n)->r.getString(1),clock.millis());
        for(String id:ids){jdbc.update("DELETE FROM context_evidence_grant WHERE evidence_id=?",id);jdbc.update("DELETE FROM context_evidence_set WHERE evidence_id=? AND expires_at<=?",id,clock.millis());}
        return ids.size();
    }
    private Page empty(String id,Status status){return new Page(id,status,"",-1,false,"","NONE");}
}
