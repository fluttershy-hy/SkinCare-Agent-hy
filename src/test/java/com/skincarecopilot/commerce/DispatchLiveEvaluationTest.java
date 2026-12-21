package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.chat.ChatRequest;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.profile.*;
import com.skincarecopilot.product.OfficialIngredientService;
import com.skincarecopilot.recommendation.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

/** 两个相同真实任务在冻结源码和改造版分别运行，原始响应留给人工复核。 */
@EnabledIfEnvironmentVariable(named="SKINCARE_DISPATCH_LIVE",matches="true")
@SpringBootTest(useMainMethod=SpringBootTest.UseMainMethod.ALWAYS,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={ "spring.config.import=optional:file:./.env[.properties]",
 "spring.datasource.url=${SKINCARE_DB_URL:jdbc:mysql://localhost:3306/skincare?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED}",
 "spring.datasource.username=${SKINCARE_DB_USERNAME:skincare}","spring.datasource.password=${SKINCARE_DB_PASSWORD:local_skincare_change_me}",
 "spring.sql.init.schema-locations=classpath:db/mysql/schema.sql","skincare.vector.backend=qdrant",
 "skincare.qdrant.url=${SKINCARE_QDRANT_URL:http://localhost:6333}","skincare.qdrant.api-key=${SKINCARE_QDRANT_API_KEY:}",

 "SKINCARE_RERANK_AUTO=false","SKINCARE_BOOK_TEXT_DIR=/tmp/dispatch-empty-books","SKINCARE_BOOK_VECTOR_DIR=/tmp/dispatch-empty-vectors"})
class DispatchLiveEvaluationTest {
    @Autowired CatalogStore catalog;@Autowired DemoCommerce commerce;@Autowired KnowledgeService knowledge;
    @Autowired ProfileService profiles;@Autowired OfficialIngredientService extractor;@Autowired ObjectMapper json;
    @Value("${SKINCARE_LLM_API_KEY:}")String key;@Value("${SKINCARE_LLM_BASE_URL:https://api.deepseek.com}")String base;
    @Value("${SKINCARE_LLM_MODEL:deepseek-flash}")String model;
    @Test void twoRealTasksAcrossThreeModes() throws Exception {
        assertTrue(catalog.count()>0);assertFalse(key.isBlank());
        String user="dispatch-live-demo";profiles.saveConfirmed(user,new ProfileUpdateRequest("干皮",List.of("香精"),true));
        var reports=new ArrayList<Map<String,Object>>();
        for(String text:List.of("找基础保湿面霜，避开香精，到手预算150元以内，收货华东",
                "推荐并比较两款保湿面霜，查成分资料与证据，再比较商家报价，到手预算150元以内，收货华东"))
            for(String mode:List.of("direct","single","supervisor")) {
                if(!System.getProperty("dispatch.live.mode",mode).equals(mode))continue;
                if(System.getProperty("dispatch.live.kind","").equals("complex")&&!text.contains("推荐并"))continue;
                var engine=new AgentCollaboration(catalog,commerce,knowledge,json,key,base,model,true,mode,16,32,90,1);engine.capture=true;
                var service=new RecommendationService((u,r,b)->List.of(),extractor,profiles,knowledge,new KnowledgeRelevanceFilter(),5,2,3,45,1800,engine,catalog);
                var w=service.prepare(new ChatRequest(user,"same-task",text),null,null);service.startCollaboration(w,"dispatch-live-"+UUID.randomUUID());
                long start=System.nanoTime();String error="";
                try {service.acquire(w);service.verify(w);service.check(w);service.quote(w);service.rank(w);service.summarize(w);service.render(w);service.validate(w);}catch(Exception e){error=e.getClass().getSimpleName();}
                var row=new LinkedHashMap<String,Object>();row.put("input",text);row.put("mode",mode);row.put("model",model);row.put("catalogCount",catalog.count());row.put("elapsedMs",(System.nanoTime()-start)/1_000_000);row.put("error",error);
                row.put("businessPassed",error.isEmpty()&&!w.assessed.isEmpty()&&w.collaborationRun.quotes.stream().anyMatch(q->q.status().equals("AVAILABLE")));
                row.put("response",w.response);row.put("collaboration",w.collaborationRun.report());row.put("diagnostics",w.collaborationRun.diagnostics);reports.add(row);
                assertEquals(List.of("香精"),profiles.find(user).orElseThrow().allergens());
                Path path=Path.of(System.getProperty("dispatch.live.output","target/dispatch-evaluation/live.json"));Files.createDirectories(path.toAbsolutePath().getParent());Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(reports));
            }
    }
}
