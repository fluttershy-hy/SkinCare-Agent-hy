package com.skincarecopilot.chat;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.request.ChatRequest;
import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class MainRequestPrefixCacheTest {
    static final class MutableClock extends Clock {
        long now;public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return Instant.ofEpochMilli(now);}
    }
    @Test void snapshotsAreScopedBoundedExpireAndInvalidateOnAuthorityChange(){
        var clock=new MutableClock();var cache=new MainRequestPrefixCache(clock,1,1000);
        var a=new ConversationId("a","s");var b=new ConversationId("b","s");
        var request=ChatRequest.builder().messages(UserMessage.from("原问题")).build();
        cache.put(a,1,request,AiMessage.from("答复"),2,"profile1");
        assertNull(cache.get(b,2,"profile1"));assertEquals(1,cache.get(a,2,"profile1").latestTurnId());
        assertNull(cache.get(a,3,"profile1"));assertEquals(0,cache.size());
        cache.put(a,1,request,AiMessage.from("答复"),2,"profile1");assertNull(cache.get(a,2,"profile2"));
        cache.put(a,1,request,AiMessage.from("答复"),2,"profile1");cache.put(b,2,request,AiMessage.from("答复"),2,"profile1");
        assertNull(cache.get(a,2,"profile1"));assertEquals(1,cache.size());clock.now=1000;assertNull(cache.get(b,2,"profile1"));
    }
    @Test void oversizedSnapshotsAreNotKept(){
        var cache=new MainRequestPrefixCache();var id=new ConversationId("a","s");
        cache.put(id,1,ChatRequest.builder().messages(UserMessage.from("大".repeat(30000))).build(),AiMessage.from("答复"),0,null);
        assertEquals(0,cache.size());
    }
    @Test void twoKnownMissesPauseReuseButUnknownUsageDoesNotAndExpiryAllowsRetry(){
        var clock=new MutableClock();var cache=new MainRequestPrefixCache(clock,4,1000);var id=new ConversationId("a","s");
        var request=ChatRequest.builder().messages(UserMessage.from("问题")).build();
        cache.put(id,1,request,AiMessage.from("回答"),0,null);
        cache.recordCacheRead(id,null);assertNotNull(cache.get(id,0,null));
        cache.recordCacheRead(id,0);assertNotNull(cache.get(id,0,null));
        cache.recordCacheRead(id,0);assertNull(cache.get(id,0,null));
        cache.put(id,2,request,AiMessage.from("新回答"),0,null);assertNull(cache.get(id,0,null));
        clock.now=1000;cache.put(id,3,request,AiMessage.from("新回答"),0,null);assertNotNull(cache.get(id,0,null));
        cache.recordCacheRead(id,0);cache.recordCacheRead(id,128);cache.recordCacheRead(id,0);assertNotNull(cache.get(id,0,null));
    }
}
