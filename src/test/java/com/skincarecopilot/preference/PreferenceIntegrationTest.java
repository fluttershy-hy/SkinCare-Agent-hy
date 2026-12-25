package com.skincarecopilot.preference;

import com.fasterxml.jackson.databind.*;
import com.skincarecopilot.chat.*;
import com.skincarecopilot.profile.*;
import com.skincarecopilot.recommendation.*;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.product.OfficialIngredientService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import jakarta.servlet.http.Cookie;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:preference-tests;DB_CLOSE_DELAY=-1","SKINCARE_RERANK_AUTO=false"})
@AutoConfigureMockMvc
class PreferenceIntegrationTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final List<JsonNode> requests=new CopyOnWriteArrayList<>();
    static volatile CountDownLatch entered=new CountDownLatch(0),release=new CountDownLatch(0);
    static final HttpServer server=server();
    @DynamicPropertySource static void model(DynamicPropertyRegistry r){
        r.add("SKINCARE_LLM_API_KEY",()->"test");r.add("SKINCARE_LLM_MODEL",()->"fake");
        r.add("SKINCARE_LLM_BASE_URL",()->"http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
    }
    @Autowired PreferenceStore preferences;
    @Autowired ChatWorkflow workflow;
    @Autowired ConversationStore conversations;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProfileService profiles;
    @Autowired MockMvc mvc;
    @MockitoBean KnowledgeService knowledge;
    @MockitoBean RecommendationCandidateSource source;
    @MockitoBean OfficialIngredientService extractor;
    @BeforeEach void before()throws Exception{
        requests.clear();entered=new CountDownLatch(0);release=new CountDownLatch(0);
        when(knowledge.search(anyString(),anyInt())).thenReturn(new KnowledgeService.SearchResult("q","fake",.5,List.of()));
        when(source.find(anyString(),any(),any())).thenReturn(List.of(candidate()));
    }
    @AfterAll static void close(){server.stop(0);}
    String user(){return "pref"+UUID.randomUUID().toString().replace("-","").substring(0,15);}
    PreferenceSnapshot.Fact add(String user,String kind,String value){var p=preferences.propose(user,kind,value,null,null,null);return preferences.confirm(user,p.id(),p.version());}
    static Recommendation.Candidate candidate(){return new Recommendation.Candidate("fixture","测试数据保湿面霜","30ml","面霜",null,null,"https://example.com/fixture",Instant.now().toString(),List.of("水","Parfum"),Recommendation.Status.PASS,"USER_LABEL","固定测试成分",null,null,false);}

    @Test void simultaneousFirstOwnerCreationDoesNotResetRevisionOrFail()throws Exception{
        var pool=Executors.newFixedThreadPool(2);
        try{
            for(int i=0;i<8;i++){
                String u=user();var start=new CountDownLatch(1);
                var a=pool.submit(()->{start.await();return preferences.propose(u,"TEXTURE","清爽",null,null,null);});
                var b=pool.submit(()->{start.await();return preferences.propose(u,"TEXTURE","厚润",null,null,null);});
                start.countDown();assertNotEquals(a.get(10,TimeUnit.SECONDS).id(),b.get(10,TimeUnit.SECONDS).id());
                assertEquals(2,preferences.proposals(u).size());assertEquals(0,preferences.snapshot(u).revision());
                var first=preferences.proposals(u).get(0);preferences.confirm(u,first.id(),first.version());
                assertEquals(1,preferences.snapshot(u).revision());
                preferences.propose(u,"AVOID_INGREDIENT","烟酰胺",null,null,null);
                assertEquals(1,preferences.snapshot(u).revision());
            }
        }finally{pool.shutdownNow();}
    }
    @Test void proposalIsNotAnActiveFactAndConfirmationIsVersionBound(){
        String u=user();var p=preferences.propose(u,"TEXTURE","清爽",null,null,null);
        assertTrue(preferences.snapshot(u).facts().isEmpty());assertEquals(0,preferences.snapshot(u).revision());
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(u,p.id(),2));
        var f=preferences.confirm(u,p.id(),1);assertEquals("清爽",f.value());assertEquals(1,preferences.snapshot(u).revision());
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(u,p.id(),1));
        assertEquals("",jdbc.queryForObject("SELECT pref_value FROM preference_proposal WHERE proposal_id=?",String.class,p.id()));
    }
    @Test void twoEditsOnSameVersionConflictAndDoNotOverwrite(){
        String u=user();var f=add(u,"TEXTURE","清爽");
        var a=preferences.propose(u,"TEXTURE","厚润",f.id(),f.version(),null);
        var b=preferences.propose(u,"TEXTURE","不黏",f.id(),f.version(),null);
        assertEquals("清爽",preferences.snapshot(u).facts().get(0).value());
        preferences.confirm(u,a.id(),1);
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(u,b.id(),1));
        assertEquals("厚润",preferences.snapshot(u).facts().get(0).value());assertEquals(2,preferences.snapshot(u).facts().get(0).version());
    }
    @Test void deleteUsesVersionClearsTextAndReAddingCreatesNewIdentity(){
        String u=user();var f=add(u,"AVOID_INGREDIENT","香精");
        var pending=preferences.propose(u,"AVOID_INGREDIENT","烟酰胺",f.id(),f.version(),null);
        assertThrows(PreferenceConflictException.class,()->preferences.delete(u,f.id(),2));
        preferences.delete(u,f.id(),1);assertTrue(preferences.snapshot(u).facts().isEmpty());
        assertEquals("",jdbc.queryForObject("SELECT pref_value FROM user_preference WHERE fact_id=?",String.class,f.id()));
        assertTrue(preferences.proposals(u).isEmpty());
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(u,pending.id(),1));
        var replacement=add(u,"AVOID_INGREDIENT","香精");assertNotEquals(f.id(),replacement.id());
        assertThrows(PreferenceConflictException.class,()->preferences.delete(u,f.id(),1));
    }
    @Test void expiredCancelledDuplicateAndClinicalProposalsCannotSilentlyBecomeFacts(){
        String u=user();var p=preferences.propose(u,"TEXTURE","清爽",null,null,null);
        jdbc.update("UPDATE preference_proposal SET expires_at=0 WHERE proposal_id=?",p.id());
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(u,p.id(),1));
        assertTrue(preferences.proposals(u).isEmpty());
        var cancelled=preferences.propose(u,"TEXTURE","清爽",null,null,null);preferences.cancel(u,cancelled.id(),1);
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(u,cancelled.id(),1));
        add(u,"TEXTURE","清爽");var duplicate=preferences.propose(u,"TEXTURE","清爽",null,null,null);
        assertThrows(IllegalArgumentException.class,()->preferences.confirm(u,duplicate.id(),1));
        assertThrows(IllegalArgumentException.class,()->preferences.propose(u,"AVOID_INGREDIENT","对香精过敏",null,null,null));
        assertThrows(IllegalArgumentException.class,()->preferences.propose(u,"ALLERGY","香精",null,null,null));
        assertTrue(profiles.find(u).isEmpty());
    }
    @Test void ownerAndSourceScopeAreChecked(){
        String a=user(),b=user();var f=add(a,"TEXTURE","清爽");var p=preferences.propose(a,"TEXTURE","厚润",null,null,null);
        assertThrows(PreferenceConflictException.class,()->preferences.confirm(b,p.id(),1));
        assertThrows(PreferenceConflictException.class,()->preferences.delete(b,f.id(),1));
        conversations.save(a,"s","chat","来源原文",new ChatResponse("来源回答"));
        long id=conversations.find(a,"s").get(0).id();
        assertThrows(IllegalArgumentException.class,()->preferences.propose(b,"TEXTURE","清爽",null,null,id));
        assertTrue(preferences.snapshot(b).facts().isEmpty());
    }
    @Test void concurrentConfirmationsSerializeOnOwnerAndOnlyOneEditWins()throws Exception{
        String u=user();var f=add(u,"TEXTURE","清爽");
        var a=preferences.propose(u,"TEXTURE","厚润",f.id(),1L,null);
        var b=preferences.propose(u,"TEXTURE","不黏",f.id(),1L,null);
        var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var results=new ArrayList<Future<Boolean>>();
            for(var p:List.of(a,b))results.add(pool.submit(()->{start.await();try{preferences.confirm(u,p.id(),1);return true;}catch(PreferenceConflictException expected){return false;}}));
            start.countDown();int successes=0;for(var result:results)if(result.get(10,TimeUnit.SECONDS))successes++;
            assertEquals(1,successes);assertEquals(2,preferences.snapshot(u).revision());
        }finally{pool.shutdownNow();}
    }
    @Test void deletionDuringModelCallRejectsStaleReplyAndNextRoundUsesEmptyCurrentHint()throws Exception{
        String u=user();var f=add(u,"TEXTURE","清爽");entered=new CountDownLatch(1);release=new CountDownLatch(1);
        var pool=Executors.newSingleThreadExecutor();
        try{
            var future=pool.submit(()->workflow.execute(new ChatRequest(u,"s","什么叫多轮对话 inflight-marker")));
            assertTrue(entered.await(10,TimeUnit.SECONDS));preferences.delete(u,f.id(),1);release.countDown();
            var failure=assertThrows(ExecutionException.class,()->future.get(10,TimeUnit.SECONDS));
            assertInstanceOf(PreferenceConflictException.class,failure.getCause());
            assertTrue(conversations.find(u,"s").isEmpty());
        }finally{release.countDown();pool.shutdownNow();}
        workflow.execute(new ChatRequest(u,"s","什么叫多轮对话"));
        String sent=requests.get(requests.size()-1).toString();
        assertTrue(sent.contains("当前有效长期普通偏好"));assertTrue(sent.contains("\\\"facts\\\":[]"));assertFalse(sent.contains("清爽"));
    }
    @Test void recommendationRechecksAndDoesNotPersistMemoryDerivedAvoidAfterDeletion(){
        String u=user();var f=add(u,"AVOID_INGREDIENT","香精");
        var first=workflow.execute(new ChatRequest(u,"s","找基础保湿面霜"));
        assertEquals(Recommendation.Status.FAIL,first.response().recommendation().results().get(0).status());
        assertTrue(first.response().recommendation().requirements().avoid().contains("FRAGRANCE"));
        var exception=workflow.execute(new ChatRequest(u,"s","本次可以含香精"));
        assertEquals(Recommendation.Status.PASS,exception.response().recommendation().results().get(0).status());
        assertTrue(exception.response().recommendation().requirements().revision()>first.response().recommendation().requirements().revision());
        assertEquals(1,preferences.snapshot(u).facts().size());
        var resumed=workflow.execute(new ChatRequest(u,"s","查看最终推荐"));
        assertEquals(Recommendation.Status.FAIL,resumed.response().recommendation().results().get(0).status());
        assertTrue(resumed.response().recommendation().requirements().revision()>exception.response().recommendation().requirements().revision());
        preferences.delete(u,f.id(),1);
        var next=workflow.execute(new ChatRequest(u,"s","查看最终推荐"));
        assertFalse(next.response().recommendation().requirements().avoid().contains("FRAGRANCE"));
        assertEquals(Recommendation.Status.PASS,next.response().recommendation().results().get(0).status());
        assertTrue(next.response().recommendation().reused());
        assertTrue(next.response().recommendation().requirements().revision()>first.response().recommendation().requirements().revision());
    }
    @Test void ordinaryRelaxationNeverRemovesConfirmedAllergyAndCurrentTextureOverridesStoredTilt(){
        String u=user();profiles.saveConfirmed(u,new ProfileUpdateRequest("干性",List.of("香精"),true));
        add(u,"TEXTURE","厚润");add(u,"AVOID_INGREDIENT","香精");
        var response=workflow.execute(new ChatRequest(u,"s","找基础保湿面霜，本次想要清爽，可以含香精"));
        var r=response.response().recommendation();assertTrue(r.requirements().avoid().contains("FRAGRANCE"));
        assertTrue(r.requirements().preferences().contains("清爽"));assertFalse(r.requirements().preferences().contains("厚润"));
        assertNotNull(r.requirements().conflict());
        var confirmed=workflow.execute(new ChatRequest(u,"s","仍然避开"));
        assertEquals(Recommendation.Status.FAIL,confirmed.response().recommendation().results().get(0).status());
        assertEquals(List.of("香精"),profiles.find(u).orElseThrow().allergens());
    }
    record Login(String user,MockHttpSession session,Cookie csrf,String token){}
    Login login()throws Exception{
        var csrf=mvc.perform(get("/api/auth/csrf")).andReturn();Cookie cookie=csrf.getResponse().getCookie("XSRF-TOKEN");
        String token=JSON.readTree(csrf.getResponse().getContentAsString()).path("token").asText();
        var register=mvc.perform(post("/api/auth/register").cookie(cookie).header("X-XSRF-TOKEN",token).contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("username",user(),"password","preference-test-password")))).andExpect(status().isOk()).andReturn();
        return new Login(JSON.readTree(register.getResponse().getContentAsString()).path("userId").asText(),(MockHttpSession)register.getRequest().getSession(false),cookie,token);
    }
    @Test void authenticatedPreferenceApiRequiresCsrfExplicitConfirmationAndCurrentOwner()throws Exception{
        mvc.perform(get("/api/preferences")).andExpect(status().isUnauthorized());var a=login();var b=login();
        mvc.perform(post("/api/preferences/proposals").session(a.session()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        var proposal=mvc.perform(post("/api/preferences/proposals").session(a.session()).cookie(a.csrf()).header("X-XSRF-TOKEN",a.token())
                .contentType("application/json").content("{\"kind\":\"TEXTURE\",\"value\":\"清爽\"}")).andExpect(status().isOk()).andReturn();
        String id=JSON.readTree(proposal.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/preferences/proposals/"+id+"/confirm").session(a.session()).cookie(a.csrf()).header("X-XSRF-TOKEN",a.token())
                .contentType("application/json").content("{\"expectedVersion\":1,\"confirmed\":false}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/preferences/proposals/"+id+"/confirm").session(b.session()).cookie(b.csrf()).header("X-XSRF-TOKEN",b.token())
                .contentType("application/json").content("{\"expectedVersion\":1,\"confirmed\":true}")).andExpect(status().isConflict());
        mvc.perform(post("/api/preferences/proposals/"+id+"/confirm").session(a.session()).cookie(a.csrf()).header("X-XSRF-TOKEN",a.token())
                .contentType("application/json").content("{\"expectedVersion\":1,\"confirmed\":true}")).andExpect(status().isOk());
        mvc.perform(get("/api/preferences").session(b.session()).param("userId",a.user())).andExpect(status().isForbidden());
        mvc.perform(get("/api/context/capabilities").session(a.session())).andExpect(status().isOk()).andExpect(jsonPath("$.cacheHitVerified").value(false));
    }
    static HttpServer server(){
        try{
            var s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            s.createContext("/v1/chat/completions",e->{
                var req=JSON.readTree(e.getRequestBody());requests.add(req);
                if(req.toString().contains("inflight-marker")){entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException ex){Thread.currentThread().interrupt();}}
                byte[] out=JSON.writeValueAsBytes(Map.of("id","fake","object","chat.completion","created",1,"model","fake",
                        "choices",List.of(Map.of("index",0,"message",Map.of("role","assistant","content","{\"answer\":\"测试回答\",\"nextQuestion\":null}"),"finish_reason","stop"))));
                e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,out.length);e.getResponseBody().write(out);e.close();
            });s.start();return s;
        }catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
}
