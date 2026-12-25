package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;

/** Only committed model-view state is authoritative; visible conversation history remains unchanged. */
@Service
public class ContextStateStore {
    public record Message(String id,String json){public ChatMessage value(){return ChatMessageDeserializer.messageFromJson(json);}}
    public record Data(String protectedPrefixEnd,String pendingCompactStart,String recentWindowBoundary,String cacheCapability,
                       List<Message> messages,Map<String,String> evidenceByMessage,Set<String> fullTextVisible,
                       String summaryJson,List<String> workingEvidence,boolean completed,String nextAction,Set<String> retiredIds){
        public static Data empty(String mode){return new Data(null,null,null,mode,List.of(),Map.of(),Set.of(),"",List.of(),false,"",Set.of());}
    }
    public record Snapshot(ContextScope scope,long version,long epoch,String prefixVersion,long lastSuccess,Data data){}
    public record Candidate(long expectedVersion,Snapshot value){}
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public ContextStateStore(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public Snapshot load(ContextScope scope){
        return jdbc.query("SELECT * FROM context_state WHERE state_key=? AND owner_id=? AND session_id=?",(r,n)->{
            try{return new Snapshot(new ContextScope(r.getString("owner_id"),r.getString("session_id"),r.getString("context_id"),r.getString("role_name"),r.getString("request_revision")),r.getLong("state_version"),r.getLong("context_epoch"),r.getString("prefix_version"),r.getLong("last_success"),json.readValue(r.getString("state_json"),Data.class));}
            catch(Exception e){throw new IllegalStateException("Cannot restore context metadata",e);}
        },scope.key(),scope.owner(),scope.session()).stream().findFirst().orElse(new Snapshot(scope,0,0,"",0,Data.empty("UNSUPPORTED")));
    }
    public void commit(Candidate candidate){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Context checkpoint requires final transaction");
        var s=candidate.value;var p=s.scope;
        if(s.version!=candidate.expectedVersion+1)throw new IllegalArgumentException("Invalid context state version");
        try{
            String data=json.writeValueAsString(s.data);
            if(candidate.expectedVersion==0)jdbc.update("INSERT INTO context_state(state_key,owner_id,session_id,context_id,role_name,request_revision,state_version,context_epoch,prefix_version,last_success,state_json) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    p.key(),p.owner(),p.session(),p.contextId(),p.role(),p.revision(),s.version,s.epoch,s.prefixVersion,s.lastSuccess,data);
            else if(jdbc.update("UPDATE context_state SET request_revision=?,state_version=?,context_epoch=?,prefix_version=?,last_success=?,state_json=? WHERE state_key=? AND owner_id=? AND session_id=? AND state_version=?",
                    p.revision(),s.version,s.epoch,s.prefixVersion,s.lastSuccess,data,p.key(),p.owner(),p.session(),candidate.expectedVersion)!=1)
                throw new IllegalStateException("Context state version conflict");
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    }
    public static List<Message> identify(List<ChatMessage> messages){
        var counts=new HashMap<String,Integer>();var out=new ArrayList<Message>();
        for(ChatMessage message:messages){
            String raw=ChatMessageSerializer.messageToJson(message),key;
            if(message instanceof ToolExecutionResultMessage result)key="tool:"+result.id();
            else if(message instanceof AiMessage ai&&ai.hasToolExecutionRequests())key="calls:"+String.join(",",ai.toolExecutionRequests().stream().map(t->t.id()).toList());
            else {String hash=ContextScope.digest(raw);int occurrence=counts.merge(hash,1,Integer::sum);key=message.type().name()+":"+hash+":"+occurrence;}
            out.add(new Message(key,raw));
        }
        return List.copyOf(out);
    }
}
