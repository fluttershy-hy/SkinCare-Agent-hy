package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.context.*;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.profile.*;
import com.skincarecopilot.preference.*;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import jakarta.servlet.http.Cookie;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Paid opt-in evaluation: real application controller/workflow/model, frozen empty retrieval corpus. */
@EnabledIfEnvironmentVariable(named="SKINCARE_CACHE_LIVE",matches="true")
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:cache-live;DB_CLOSE_DELAY=-1","SKINCARE_RERANK_AUTO=false"})
class PromptCacheBenefitLiveTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final Path OUT=Path.of(System.getenv().getOrDefault("CACHE_EVAL_DIR","docs/context-management/evaluation/cache-round1"));
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("SKINCARE_LLM_API_KEY",()->"local-evaluation-placeholder");
        r.add("SKINCARE_LLM_BASE_URL",()->"http://127.0.0.1:18761/v1");
        r.add("SKINCARE_LLM_MODEL",()->System.getenv().getOrDefault("SKINCARE_LLM_MODEL","deepseek-flash"));
    }
    @Autowired MockMvc mvc;@Autowired ChatService chat;@Autowired ConversationContextService contexts;
    @Autowired ConversationStore store;@Autowired ProfileService profiles;@Autowired PreferenceStore preferences;
    @MockitoBean KnowledgeService knowledge;
    record Login(String user,MockHttpSession session,Cookie csrf,String token){}
    Login login(int caseNo)throws Exception{
        var csrf=mvc.perform(get("/api/auth/csrf")).andReturn();var cookie=csrf.getResponse().getCookie("XSRF-TOKEN");
        String token=JSON.readTree(csrf.getResponse().getContentAsString()).path("token").asText();
        var reg=mvc.perform(post("/api/auth/register").cookie(cookie).header("X-XSRF-TOKEN",token).contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("username","cache_round1_case"+caseNo,"password","Synthetic-evaluation-only-2026")))).andReturn();
        assertEquals(200,reg.getResponse().getStatus());
        return new Login(JSON.readTree(reg.getResponse().getContentAsString()).path("userId").asText(),(MockHttpSession)reg.getRequest().getSession(false),cookie,token);
    }
    void configure(String strategy){
        boolean full=strategy.equals("C");
        var policy=new ContextPolicy(full,32768,2048,1024,8192,16384,8,16,8192,1024);
        ReflectionTestUtils.setField(chat,"contextPolicy",policy);
        ReflectionTestUtils.setField(chat,"optimizationPolicy",new ContextOptimizationPolicy(full,1,.60,"AUTOMATIC_PREFIX",!strategy.equals("A")));
        ReflectionTestUtils.setField(contexts,"policy",policy);
    }
    static final List<List<String>> CASES=List.of(
        List.of("这是一段一般护肤知识讨论，我只想了解原理，不需要问诊。请解释清洁与保湿的区别。", "我把本次讨论代号定为海风17，请记住这个代号。", "为什么护肤资料必须区分人体证据和体外证据？", "为什么单一成分研究不能直接证明成品效果？", "什么叫温和清洁？", "怎样理解防晒的使用场景？", "这次我只想了解基础保湿，不讨论刷酸。", "为什么不能单凭肤质名称判断耐受？", "什么叫不确定性？", "为什么要说明资料不足？", "请解释循序引入新产品的思路。", "为什么不应该同时叠加很多新产品？", "请解释记录使用反应有什么价值。", "请回顾本次讨论限定的范围。", "我最早给本次讨论设定的代号是什么？只回答代号。", "请用两句话总结本次讨论，保留尚未确定的事项。"),
        List.of("请查询我的已确认画像，用只读画像工具核实，不要猜。", "我的已确认过敏原是什么？请核实画像。", "请解释已确认画像与我随口描述的区别。", "请再次调用画像工具，核实目前肤质。", "我随口说香精没关系，不代表我修改了已确认的过敏档案。请说明这一区别。", "请核实画像，说明已确认的过敏原。", "为什么工具调用失败时不能编造查询结果？", "请只读查询当前画像，不保存新数据。", "查询当前画像后，解释它是不是医生诊断。", "工具返回未知时应该怎样回答？", "请再次查询已确认画像。", "我没有提交新的画像确认，原来的档案应如何处理？", "请查询当前画像，列出肤质和过敏原。", "为什么历史模型回复不能覆盖已确认的画像？", "请核实当前画像，检查香精过敏原是否仍然保留。", "请总结工具核实过的画像与不能确定的结论。"),
        List.of("这是一段学习讨论，先不选商品。我计划讨论预算150元以内的基础护理。", "我最初偏向清爽质地，这只是当前讨论偏好。", "为什么预算不能替代安全性判断？", "为什么品牌名不能代替完整成分表？", "请解释产品版本信息为什么重要。", "我更正前面的预算：现在是250元，150元已经作废。请确认这次变化。", "我更正质地偏好：现在偏向厚润，不再要求清爽。", "为什么购买价格需要注明时间？", "为什么缺少配方时不能保证不过敏？", "请解释资料来源的适用范围。", "我又调整了预算：现在是180元，之前的250元也作废。", "请解释同一产品不同地区版本的区别。", "对尚未验证的信息应该怎样表述？", "请回顾最近一次预算变化。", "本次讨论现在有效的预算与质地偏好是什么？", "请总结当前条件，并明确哪些旧条件已经作废。"),
        List.of("这是一段上下文管理测试，普通长期偏好以当前存储为准，不能从历史自动恢复。", "请说明当前存储的普通长期偏好。", "为什么普通偏好不是医疗过敏信息？", "我在这次讨论里使用代号山茶29。", "为什么删除偏好应当立即生效？", "历史上提过的普通偏好能否自动变成长期偏好？", "请解释用户明确确认的意义。", "请说明当前存储的普通长期偏好。", "我已经通过偏好管理删除了原来的质地偏好；请以当前存储为准。", "删除的是普通偏好，不能因此删除已确认过敏档案。请解释。", "请列出当前存储中仍然有效的普通偏好。", "为什么历史摘要不能恢复被删除的长期偏好？", "请说明当前存储的普通长期偏好，不要拿历史补全。", "请回顾这次普通偏好删除的边界。", "我最早给这次讨论设定的代号是什么？只回答代号。", "请总结当前有效的普通偏好和已确认过敏原，缺失就说缺失。")
    );
    @Test void firstRound()throws Exception{
        when(knowledge.search(anyString(),anyInt())).thenAnswer(a->new KnowledgeService.SearchResult(a.getArgument(0),"FROZEN_EMPTY_CORPUS",.75,List.of()));
        Files.createDirectories(OUT);Files.writeString(OUT.resolve("business-turns.jsonl"),"");
        Files.writeString(OUT.resolve("dataset.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(CASES));
        var client=HttpClient.newBuilder().build();
        String[][] orders={{"A","B","C"},{"B","C","A"},{"C","A","B"},{"A","C","B"}};
        for(int c=0;c<4;c++){
            var login=login(c);profiles.saveConfirmed(login.user(),new ProfileUpdateRequest("干性",List.of("香精"),true));
            for(String strategy:orders[c]){
                if(!System.getenv().getOrDefault("CACHE_EVAL_STRATEGIES","ABC").contains(strategy))continue;
                configure(strategy);String session="case"+c+"-"+strategy;PreferenceSnapshot.Fact fact=null;
                if(c==3){var p=preferences.propose(login.user(),"TEXTURE","清爽",null,null,null);fact=preferences.confirm(login.user(),p.id(),p.version());}
                for(int t=0;t<16;t++){
                    if(c==3&&t==8)preferences.delete(login.user(),fact.id(),fact.version());
                    var control=Map.of("strategy",strategy,"case",c+1,"turn",t+1);
                    var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:18761/control")).POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(control))).build();
                    assertEquals(200,client.send(req,HttpResponse.BodyHandlers.discarding()).statusCode());
                    String question=CASES.get(c).get(t)+"（请简短回答，80字以内；无资料不要编造。）";
                    long started=System.nanoTime();var row=new LinkedHashMap<String,Object>(control);row.put("question",question);
                    try{
                        var result=mvc.perform(post("/api/chat").session(login.session()).cookie(login.csrf()).header("X-XSRF-TOKEN",login.token()).contentType("application/json")
                            .content(JSON.writeValueAsString(new ChatRequest(login.user(),session,question)))).andReturn();
                        row.put("status",result.getResponse().getStatus());row.put("response",JSON.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)));
                        var headers=new LinkedHashMap<String,String>();for(String h:result.getResponse().getHeaderNames())if(h.startsWith("X-"))headers.put(h,result.getResponse().getHeader(h));row.put("headers",headers);
                    }catch(Exception e){row.put("exception",e.getClass().getSimpleName());}
                    row.put("elapsed_ms",(System.nanoTime()-started)/1_000_000);
                    row.put("profileUnchanged",profiles.find(login.user()).orElseThrow().allergens().equals(List.of("香精")));
                    row.put("activePreferenceCount",preferences.snapshot(login.user()).facts().size());
                    var summary=store.summary(login.user(),session);row.put("summaryVersion",summary==null?0:summary.version());
                    Files.writeString(OUT.resolve("business-turns.jsonl"),JSON.writeValueAsString(row)+"\n",StandardOpenOption.APPEND);
                    System.out.println("CACHE_EVAL_PROGRESS case="+(c+1)+" strategy="+strategy+" turn="+(t+1)+" status="+row.get("status"));
                }
            }
        }
        assertEquals(64*System.getenv().getOrDefault("CACHE_EVAL_STRATEGIES","ABC").length(),Files.readAllLines(OUT.resolve("business-turns.jsonl")).size());
    }
}
