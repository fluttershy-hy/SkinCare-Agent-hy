package com.skincarecopilot.chat;

import com.skincarecopilot.context.ContextBudget;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import java.time.Clock;
import java.util.*;

/** Bounded ephemeral optimization, never a source of business truth or durable history. */
final class MainRequestPrefixCache {
    record Snapshot(long latestTurnId,ChatRequest request,AiMessage reply){}
    private record Entry(Snapshot snapshot,long preferencesRevision,Object profile,long expiresAt){}
    private final LinkedHashMap<ConversationId,Entry> entries=new LinkedHashMap<>(16,.75f,true);
    private record Health(int misses,long retryAfter,long expiresAt){}
    private final LinkedHashMap<ConversationId,Health> health=new LinkedHashMap<>(16,.75f,true);
    private final Clock clock;private final int capacity;private final long ttl;
    MainRequestPrefixCache(){this(Clock.systemUTC(),64,15*60_000L);}
    MainRequestPrefixCache(Clock clock,int capacity,long ttl){this.clock=clock;this.capacity=capacity;this.ttl=ttl;}
    synchronized void put(ConversationId id,long turn,ChatRequest request,AiMessage reply,long revision,Object profile){
        var old=entries.remove(id);purge();
        if(old!=null&&(old.preferencesRevision()!=revision||!Objects.equals(old.profile(),profile)))health.remove(id);
        if(request==null||reply==null||reply.hasToolExecutionRequests()||reply.text()==null
                ||ContextBudget.estimate(request)+ContextBudget.estimate(reply.text())>65_536)return;
        // Do not retain the provider's reasoning body in the added final reply.
        var snapshot=new Snapshot(turn,request,AiMessage.from(reply.text()));
        entries.put(id,new Entry(snapshot,revision,profile,clock.millis()+ttl));
        while(entries.size()>capacity){var evicted=entries.keySet().iterator().next();entries.remove(evicted);health.remove(evicted);}
    }
    synchronized Snapshot get(ConversationId id,long revision,Object profile){
        purge();var e=entries.get(id);if(e==null)return null;
        if(e.preferencesRevision()!=revision||!Objects.equals(e.profile(),profile)){entries.remove(id);health.remove(id);return null;}
        var h=health.get(id);if(h!=null&&h.retryAfter()>clock.millis())return null;
        return e.snapshot();
    }
    synchronized void recordCacheRead(ConversationId id,Integer cachedTokens){
        purge();if(cachedTokens==null||cachedTokens<0)return; // Missing usage is unknown, not a cache miss.
        if(cachedTokens>0){health.remove(id);return;}
        var prior=health.get(id);int misses=prior==null?1:prior.misses()+1;long now=clock.millis();
        health.put(id,new Health(misses,misses>=2?now+ttl:0,now+ttl));
        while(health.size()>capacity)health.remove(health.keySet().iterator().next());
    }
    synchronized void remove(ConversationId id){entries.remove(id);health.remove(id);}
    synchronized int size(){purge();return entries.size();}
    private void purge(){long now=clock.millis();entries.values().removeIf(e->e.expiresAt()<=now);health.values().removeIf(h->h.expiresAt()<=now);}
}
