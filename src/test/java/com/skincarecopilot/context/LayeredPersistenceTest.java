package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class LayeredPersistenceTest extends LayeredTestFixture {
    @Test void evidenceSurvivesServiceRestartAndPagesUnicodeWithoutExceedingSerializedBudget()throws Exception{
        String raw="中文🙂\\\"".repeat(2000);var ref=evidence.write(scope,EvidenceStore.Kind.TOOL,"1",raw,60000);
        var restarted=new EvidenceStore(jdbc,json);StringBuilder restored=new StringBuilder();int offset=0,pages=0;
        do{var page=restarted.read(ref.id(),scope,offset,512,List.of());assertTrue(ContextBudget.estimate(json.writeValueAsString(page))<=512);assertNotEquals(EvidenceStore.Status.UNKNOWN,page.status());restored.append(page.content());offset=page.nextOffset();assertTrue(++pages<2000);}while(offset>=0);
        assertEquals(raw,restored.toString());assertTrue(pages>1);
    }
    @Test void evidenceIsFencedByOwnerSessionRoleVersionExpiryAndPublicProof(){
        var ref=evidence.write(scope,EvidenceStore.Kind.TOOL,"1","secret",60000);
        assertEquals(EvidenceStore.Status.NOT_FOUND,evidence.read(ref.id(),new ContextScope("other","s","task","RESEARCH","1"),0,512,List.of()).status());
        assertEquals(EvidenceStore.Status.NOT_FOUND,evidence.read(ref.id(),new ContextScope(scope.owner(),"other","task","RESEARCH","1"),0,512,List.of()).status());
        var reader=new ContextScope(scope.owner(),scope.session(),scope.contextId(),"QUOTE","1");
        assertThrows(SecurityException.class,()->evidence.grant(ref.id(),scope,reader,"1"));
        assertEquals(EvidenceStore.Status.NOT_FOUND,evidence.read(ref.id(),reader,0,512,List.of()).status());
        var changed=new ContextScope(scope.owner(),"s","task","RESEARCH","2");
        assertEquals(EvidenceStore.Status.STALE,evidence.read(ref.id(),changed,0,512,List.of()).status());
        var fact=evidence.write(scope,EvidenceStore.Kind.PRODUCT_FACT,"sku:v1","{\"price\":5,\"status\":\"UNKNOWN\"}",60000);
        var quote=new ContextScope(scope.owner(),"s","task","QUOTE","2");evidence.grant(fact.id(),scope,quote,"sku:v1");
        assertEquals(EvidenceStore.Status.AVAILABLE,evidence.read(fact.id(),quote,0,512,List.of("price"),"sku:v1").status());
        assertEquals(EvidenceStore.Status.STALE,evidence.read(fact.id(),quote,0,512,List.of()).status());
        var future=new EvidenceStore(jdbc,json,Clock.offset(Clock.systemUTC(),Duration.ofMinutes(2)));
        assertEquals(EvidenceStore.Status.EXPIRED,future.read(ref.id(),scope,0,512,List.of()).status());
        assertEquals(2,future.purgeExpired());assertEquals(EvidenceStore.Status.NOT_FOUND,future.read(ref.id(),scope,0,512,List.of()).status());
    }
    @Test void automaticNThenNPlusOneCompactsOnlyAfterSuccessAndPersistsBoundaries(){
        var request=tools(3,1800);var captured=new ArrayList<ChatRequest>();var delegate=new ChatModel(){public ChatResponse doChat(ChatRequest r){captured.add(r);return ok();}};
        var first=new ContextWork(scope.owner(),scope.session());runtime("AUTOMATIC_PREFIX").wrap(delegate,noSummary(),scope,first).chat(request);
        assertNull(states.load(scope).data().pendingCompactStart());assertNotNull(first.current(scope,states).data().pendingCompactStart());
        assertFalse(captured.get(0).messages().toString().contains("COMPACTED"));commit(first);
        var second=new ContextWork(scope.owner(),scope.session());runtime("AUTOMATIC_PREFIX").wrap(delegate,noSummary(),scope,second).chat(request);commit(second);
        var saved=states.load(scope);assertNull(saved.data().pendingCompactStart());assertNotNull(saved.data().protectedPrefixEnd());assertTrue(captured.get(1).messages().toString().contains("COMPACTED"));
        assertFalse(((ToolExecutionResultMessage)captured.get(1).messages().get(6)).text().contains("COMPACTED"));
        var third=new ContextWork(scope.owner(),scope.session());runtime("AUTOMATIC_PREFIX").wrap(delegate,noSummary(),scope,third).chat(request);commit(third);
        assertEquals(captured.get(1).messages(),captured.get(2).messages());assertEquals(3,states.load(scope).version());
    }
    @Test void unsupportedCleansImmediatelyAndKeepsPairsAndFullRawEvidence(){
        var request=tools(3,1800);var sent=new AtomicReference<ChatRequest>();var work=new ContextWork(scope.owner(),scope.session());
        runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){sent.set(r);return ok();}},noSummary(),scope,work).chat(request);commit(work);
        assertTrue(sent.get().messages().toString().contains("COMPACTED"));assertEquals(7,sent.get().messages().size());
        var saved=states.load(scope);String id=saved.data().evidenceByMessage().get("tool:c0");assertNotNull(id);
        assertTrue(evidence.read(id,scope,0,4096,List.of()).content().contains("UNKNOWN"));
        assertFalse(saved.data().fullTextVisible().contains("tool:c0"));assertTrue(saved.data().fullTextVisible().contains("tool:c2"));
        assertEquals(1800+30,((ToolExecutionResultMessage)request.messages().get(2)).text().length());
    }
    @Test void failedProviderCancelAndRollbackNeverAdvance(){
        var work=new ContextWork(scope.owner(),scope.session());ChatModel failing=new ChatModel(){public ChatResponse doChat(ChatRequest r){throw new IllegalStateException("provider down");}};
        assertThrows(IllegalStateException.class,()->runtime("AUTOMATIC_PREFIX").wrap(failing,noSummary(),scope,work).chat(tools(3,1800)));
        assertEquals(0,work.stagedCount());assertEquals(0,states.load(scope).version());
        runtime("AUTOMATIC_PREFIX").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},noSummary(),scope,work).chat(tools(3,1800));
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{work.commit(states);throw new IllegalStateException("final save fails");}));
        assertEquals(0,states.load(scope).version());work.abort();assertThrows(ContextLimitException.class,()->work.stage(scope,states.load(scope),0));
        var late=new ContextWork(scope.owner(),scope.session());assertThrows(ContextLimitException.class,()->runtime("AUTOMATIC_PREFIX").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){late.abort();return ok();}},noSummary(),scope,late).chat(tools(3,1800)));assertEquals(0,late.stagedCount());
    }
    @Test void concurrentCheckpointsCannotOverwriteAndRoleWorkIsExplicit(){
        var a=new ContextWork(scope.owner(),"s");var b=new ContextWork(scope.owner(),"s");var model=new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}};
        runtime("AUTOMATIC_PREFIX").wrap(model,noSummary(),scope,a).chat(tools(3,1800));runtime("AUTOMATIC_PREFIX").wrap(model,noSummary(),scope,b).chat(tools(3,1800));commit(a);
        assertThrows(RuntimeException.class,()->commit(b));assertEquals(1,states.load(scope).version());
        assertThrows(SecurityException.class,()->new ContextWork(scope.owner(),"s").current(new ContextScope("other","s","task","RESEARCH","1"),states));
    }
    @Test void lowPressureHundredTurnsNeverTriggersSummaryOrCompaction(){
        var messages=new ArrayList<ChatMessage>();for(int i=0;i<100;i++){messages.add(UserMessage.from("问"));messages.add(AiMessage.from("答"));}
        // Use the production-size window; number of turns is not a compression trigger.
        var rt=new LayeredContextRuntime(new ContextPolicy(true,131072,2048,1024,8192,16384,8,16,8192,1024),LayeredPolicy.defaults(),ContextOptimizationPolicy.defaults(),evidence,states,json);
        var work=new ContextWork(scope.owner(),"s");rt.wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){assertEquals(200,r.messages().size());return ok();}},noSummary(),scope,work).chat(ChatRequest.builder().messages(messages).build());
        assertEquals(0,work.current(scope,states).epoch());assertNull(work.current(scope,states).data().pendingCompactStart());
    }
    @Test void malformedGroupsFailBeforeProvider(){
        var work=new ContextWork(scope.owner(),"s");assertThrows(ContextLimitException.class,()->runtime("UNSUPPORTED").wrap(noSummary(),noSummary(),scope,work).chat(ChatRequest.builder().messages(UserMessage.from("问"),ToolExecutionResultMessage.from("orphan","x","data")).build()));
    }
    @Test void failedEvidenceWriteReturnsBoundedUnknownWithoutInventedReference(){
        var broken=new EvidenceStore(jdbc,json){@Override public Reference write(ContextScope s,Kind k,String v,String raw,long ttl){throw new IllegalStateException("disk");}};
        var rt=new LayeredContextRuntime(budget,layers,ContextOptimizationPolicy.defaults(),broken,states,json);var sent=new AtomicReference<ChatRequest>();
        rt.wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){sent.set(r);return ok();}},noSummary(),scope,new ContextWork(scope.owner(),"s")).chat(tools(1,20000));
        String text=((ToolExecutionResultMessage)sent.get().messages().get(2)).text();assertTrue(text.contains("EVIDENCE_WRITE_FAILED"));assertFalse(text.contains("evidenceSetId"));assertTrue(text.length()<256);
    }

    ChatRequest natural(String marker){var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("给身体用；预算250；不接受香精；UNKNOWN不是通过"));
        for(int i=0;i<8;i++){messages.add(AiMessage.from(marker+"历史解释"+"x".repeat(1300)));messages.add(UserMessage.from("继续核对"+i));}
        messages.add(UserMessage.from("现在核对版本和证据"));return ChatRequest.builder().messages(messages).build();}
    ChatModel validSummary(AtomicInteger calls,List<ChatRequest> requests){return new ChatModel(){public ChatResponse doChat(ChatRequest r){calls.incrementAndGet();requests.add(r);
        try{String text=((UserMessage)r.messages().get(1)).singleText();String src=text.substring(text.indexOf("NEW_SOURCES\n")+12);var sources=json.readTree(src);
            var fields=json.createObjectNode();ConversationSummary.FIELDS.forEach(f->fields.putArray(f));
            var names=sources.fieldNames();if(names.hasNext()){String id=names.next();String raw=sources.get(id).asText();fields.withArray("position").addObject().put("sourceId",id).put("text",raw.substring(0,Math.min(80,raw.length())));}
            return ChatResponse.builder().aiMessage(AiMessage.from(json.createObjectNode().set("sections",fields).toString())).build();
        }catch(Exception e){throw new IllegalStateException(e);}}};}
    @Test void naturalHistoryEscalatesOnlyAtPressureThenUsesPreviousSummaryWithoutRepeatingRetiredSources()throws Exception{
        var count=new AtomicInteger();var summaryRequests=new ArrayList<ChatRequest>();var captured=new ArrayList<ChatRequest>();
        var model=new ChatModel(){public ChatResponse doChat(ChatRequest r){captured.add(r);return ok();}};
        var first=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(model,validSummary(count,summaryRequests),scope,first).chat(natural("第一批"));commit(first);
        assertEquals(1,count.get());var saved=states.load(scope);assertEquals(1,saved.epoch());assertNull(saved.data().pendingCompactStart());assertFalse(saved.data().retiredIds().isEmpty());
        assertTrue(ContextBudget.estimate(captured.get(0))<layers.l2At(budget.inputLimit()));
        var second=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(model,validSummary(count,summaryRequests),scope,second).chat(natural("第一批"));commit(second);
        assertEquals(1,count.get());assertEquals(captured.get(0).messages(),captured.get(1).messages());
        var combined=new ArrayList<ChatMessage>(natural("第一批").messages());combined.addAll(natural("第二批").messages().subList(1,natural("第二批").messages().size()));
        var third=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(model,validSummary(count,summaryRequests),scope,third).chat(ChatRequest.builder().messages(combined).build());commit(third);
        assertEquals(2,count.get());assertEquals(2,states.load(scope).epoch());assertTrue(summaryRequests.get(1).messages().toString().contains("PREVIOUS_SUMMARY"));
        String nextInput=((UserMessage)summaryRequests.get(1).messages().get(1)).singleText();
        var newSources=json.readTree(nextInput.substring(nextInput.indexOf("NEW_SOURCES\n")+12));
        for(String retired:saved.data().retiredIds())assertFalse(newSources.has(retired));
        assertTrue(captured.get(2).messages().toString().contains("预算250"));assertTrue(captured.get(2).messages().toString().contains("UNKNOWN不是通过"));
    }
    @Test void summaryFailureUsesOneBoundedStructureRepairThenKeepsSafeViewOrStops(){
        var calls=new AtomicInteger();ChatModel bad=new ChatModel(){public ChatResponse doChat(ChatRequest r){calls.incrementAndGet();return ChatResponse.builder().aiMessage(AiMessage.from("not json")).build();}};
        var sent=new AtomicInteger();ChatModel main=new ChatModel(){public ChatResponse doChat(ChatRequest r){sent.incrementAndGet();return ok();}};
        var work=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(main,bad,scope,work).chat(natural("safe"));assertEquals(2,calls.get());assertEquals(1,sent.get());assertEquals(0,work.current(scope,states).epoch());
        var huge=new ArrayList<ChatMessage>(natural("unsafe").messages());huge.add(UserMessage.from("硬限制"+"x".repeat(20000)));
        assertThrows(ContextLimitException.class,()->runtime("UNSUPPORTED").wrap(main,bad,scope,new ContextWork(scope.owner(),"s")).chat(ChatRequest.builder().messages(huge).build()));assertEquals(1,sent.get());
    }
    @Test void urgentPressureBypassesAutomaticWaitingAndL2EnoughMeansNoSummary(){
        var sent=new AtomicReference<ChatRequest>();var work=new ContextWork(scope.owner(),"s");
        var request=tools(7,1800);runtime("AUTOMATIC_PREFIX").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){sent.set(r);return ok();}},noSummary(),scope,work).chat(request);
        assertTrue(sent.get().messages().toString().contains("COMPACTED"));assertNull(work.current(scope,states).data().pendingCompactStart());assertEquals(0,work.current(scope,states).epoch());
        assertTrue(ContextBudget.estimate(sent.get())<layers.l3At(budget.inputLimit()));
    }
    @Test void revisionAndPrefixExpiryResetPendingWithoutRestoringRetiredHistory(){
        var work=new ContextWork(scope.owner(),"s");var model=new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}};
        runtime("AUTOMATIC_PREFIX").wrap(model,noSummary(),scope,work).chat(tools(3,1800));commit(work);
        jdbc.update("UPDATE context_state SET prefix_version='expired-version',last_success=0 WHERE state_key=?",scope.key());
        var next=new ContextWork(scope.owner(),"s");runtime("AUTOMATIC_PREFIX").wrap(model,noSummary(),scope,next).chat(tools(3,1800));
        // Stale pending must be replanned, not applied using an obsolete cache boundary.
        assertNull(next.current(scope,states).data().protectedPrefixEnd());assertNotNull(next.current(scope,states).data().pendingCompactStart());
        var changed=new ContextScope(scope.owner(),"s","task","RESEARCH","2");var revised=new ContextWork(scope.owner(),"s");runtime("AUTOMATIC_PREFIX").wrap(model,noSummary(),changed,revised).chat(tools(3,1800));
        assertNull(revised.current(changed,states).data().protectedPrefixEnd());
    }

    @Test void resumedExpertRestoresCommittedToolsWithoutCallerReplayingThem(){
        var first=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},noSummary(),scope,first).chat(tools(3,1800));commit(first);
        var captured=new AtomicReference<ChatRequest>();var next=new ContextWork(scope.owner(),"s");
        runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){captured.set(r);return ok();}},noSummary(),scope,next).chat(ChatRequest.builder().messages(UserMessage.from("从中断位置继续核对证据")).build());
        assertTrue(captured.get().messages().stream().anyMatch(m->m instanceof ToolExecutionResultMessage));assertTrue(captured.get().messages().toString().contains("COMPACTED"));
        assertTrue(next.current(scope,states).data().nextAction().contains("等待用户"));
        String ref=next.current(scope,states).data().evidenceByMessage().get("tool:c0");assertEquals(EvidenceStore.Status.AVAILABLE,runtime("UNSUPPORTED").tools(scope,next).evidencePage(ref,0,4096).status());
    }
    @Test void l3ThenDeletionAndRevisionChangeNeverRestoreOldPrivateWorkingData(){
        var work=new ContextWork(scope.owner(),"s");var count=new AtomicInteger();var requests=new ArrayList<ChatRequest>();
        runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},validSummary(count,requests),scope,work).chat(natural("old-private"));commit(work);assertEquals(1,states.load(scope).epoch());
        var resumedRuntime=new LayeredContextRuntime(budget,layers,ContextOptimizationPolicy.defaults(),new EvidenceStore(jdbc,json),new ContextStateStore(jdbc,json),json);
        var continued=new ArrayList<ChatMessage>(natural("old-private").messages());continued.addAll(natural("second-private").messages().subList(1,natural("second-private").messages().size()));
        var second=new ContextWork(scope.owner(),"s");resumedRuntime.wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},validSummary(count,requests),scope,second).chat(ChatRequest.builder().messages(continued).build());commit(second);assertEquals(2,states.load(scope).epoch());
        var changed=new ContextScope(scope.owner(),"s","task","RESEARCH","2");var next=new ContextWork(scope.owner(),"s");var captured=new AtomicReference<ChatRequest>();
        runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){captured.set(r);return ok();}},noSummary(),changed,next)
                .chat(ChatRequest.builder().messages(SystemMessage.from("当前Store偏好为空，旧偏好已删除；已确认过敏仍有效"),UserMessage.from("继续" )).build());commit(next);
        assertFalse(captured.get().messages().toString().contains("old-private"));assertFalse(captured.get().messages().toString().contains("历史工作摘要"));assertTrue(states.load(changed).data().summaryJson().isEmpty());
        var other=new ContextScope("other-user","s","task","RESEARCH","2");assertEquals(0,states.load(other).version());
    }
    @Test void parallelBatchProjectionIsBoundedAndDoesNotChangeJavaRawResults(){
        var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("查询"));var calls=new ArrayList<ToolExecutionRequest>();for(int i=0;i<6;i++)calls.add(ToolExecutionRequest.builder().id("p"+i).name("details").arguments("{}").build());messages.add(AiMessage.from(calls));
        for(var c:calls)messages.add(ToolExecutionResultMessage.from(c,"🙂".repeat(4000)));var captured=new AtomicReference<ChatRequest>();var work=new ContextWork(scope.owner(),"s");
        runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){captured.set(r);return ok();}},noSummary(),scope,work).chat(ChatRequest.builder().messages(messages).build());
        int total=captured.get().messages().stream().filter(m->m instanceof ToolExecutionResultMessage).mapToInt(m->ContextBudget.estimate(((ToolExecutionResultMessage)m).text())).sum();assertTrue(total<=budget.allToolTokens());
        assertEquals(16000,ContextBudget.estimate(((ToolExecutionResultMessage)messages.get(2)).text()));assertFalse(work.current(scope,states).data().fullTextVisible().contains("tool:p0"));
    }

    @Test void readingLastPageAloneDoesNotPretendFullEvidenceWasVisible()throws Exception{
        var ref=evidence.write(scope,EvidenceStore.Kind.TOOL,"1","x".repeat(3000),60000);
        var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("按页补读"));var call=ToolExecutionRequest.builder().id("read-last").name("evidencePage").arguments(json.writeValueAsString(Map.of("evidenceSetId",ref.id(),"offset",2900,"bytes",512))).build();
        messages.add(AiMessage.from(call));messages.add(ToolExecutionResultMessage.from(call,json.writeValueAsString(evidence.read(ref.id(),scope,2900,512,List.of()))));
        var work=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},noSummary(),scope,work).chat(ChatRequest.builder().messages(messages).build());
        assertFalse(work.current(scope,states).data().fullTextVisible().contains("evidence:"+ref.id()));
        var full=evidence.write(scope,EvidenceStore.Kind.TOOL,"1","短原文",60000);var c=ToolExecutionRequest.builder().id("read-full").name("evidencePage").arguments(json.writeValueAsString(Map.of("evidenceSetId",full.id(),"offset",0,"bytes",512))).build();messages.add(AiMessage.from(c));messages.add(ToolExecutionResultMessage.from(c,json.writeValueAsString(evidence.read(full.id(),scope,0,512,List.of()))));
        runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},noSummary(),scope,work).chat(ChatRequest.builder().messages(messages).build());assertTrue(work.current(scope,states).data().fullTextVisible().contains("evidence:"+full.id()));
    }

    @Test void aggregateToolLimitDoesNotTruncateConfirmedProfileOrSendItOverBudget(){
        var call=ToolExecutionRequest.builder().id("profile").name("getConfirmedProfile").arguments("{}").build();String original="p".repeat(10000);
        var request=ChatRequest.builder().messages(UserMessage.from("读取已确认画像"),AiMessage.from(call),ToolExecutionResultMessage.from(call,original)).build();var count=new AtomicInteger();
        var work=new ContextWork(scope.owner(),"s");assertThrows(ContextLimitException.class,()->runtime("AUTOMATIC_PREFIX").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){count.incrementAndGet();return ok();}},noSummary(),scope,work).chat(request));
        assertEquals(0,count.get());assertEquals(0,work.stagedCount());assertEquals(original,((ToolExecutionResultMessage)request.messages().get(2)).text());
    }

    @Test void protectedProfileAloneIsNotAnEligibleL2CleanupCandidate(){
        var profile=ToolExecutionRequest.builder().id("old-profile").name("getConfirmedProfile").arguments("{}").build();var recent=ToolExecutionRequest.builder().id("recent").name("details").arguments("{}").build();
        var request=ChatRequest.builder().messages(UserMessage.from("初始任务"+"x".repeat(1500)),AiMessage.from(profile),ToolExecutionResultMessage.from(profile,"已确认画像"+"x".repeat(1600)),AiMessage.from(recent),ToolExecutionResultMessage.from(recent,"UNKNOWN")).build();
        assertTrue(ContextBudget.estimate(request)>=layers.l2At(budget.inputLimit()));
        var work=new ContextWork(scope.owner(),"s");runtime("AUTOMATIC_PREFIX").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){assertTrue(r.messages().toString().contains("已确认画像"));return ok();}},noSummary(),scope,work).chat(request);
        assertNull(work.current(scope,states).data().pendingCompactStart());assertTrue(work.current(scope,states).data().evidenceByMessage().isEmpty());
    }

    @Test void modelConfigurationChangeInvalidatesPendingPrefixButKeepsCommittedWorkingView(){
        java.util.function.Function<String,ChatModel> model=name->new ChatModel(){
            public dev.langchain4j.model.chat.request.ChatRequestParameters defaultRequestParameters(){return dev.langchain4j.model.openai.OpenAiChatRequestParameters.builder().modelName(name).build();}
            public ChatResponse doChat(ChatRequest r){return ok();}};
        var first=new ContextWork(scope.owner(),"s");runtime("AUTOMATIC_PREFIX").wrap(model.apply("model-a"),noSummary(),scope,first).chat(tools(3,1800));commit(first);
        var old=states.load(scope);assertNotNull(old.data().pendingCompactStart());
        var changed=new ContextWork(scope.owner(),"s");runtime("AUTOMATIC_PREFIX").wrap(model.apply("model-b"),noSummary(),scope,changed).chat(tools(3,1800));
        var staged=changed.current(scope,states);assertNotEquals(old.prefixVersion(),staged.prefixVersion());assertNull(staged.data().protectedPrefixEnd());assertNotNull(staged.data().pendingCompactStart());
    }
}
