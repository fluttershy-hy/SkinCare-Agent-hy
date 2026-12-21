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

/** 显式启用付费模型小样本对照，使用同一OBF快照与模拟规则，不作为稳定效果基准。 */
@EnabledIfEnvironmentVariable(named="SKINCARE_COMMERCE_REAL",matches="true")
@SpringBootTest(useMainMethod=SpringBootTest.UseMainMethod.ALWAYS,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={ "spring.config.import=optional:file:./.env[.properties]",
 "spring.datasource.url=${SKINCARE_DB_URL:jdbc:mysql://localhost:3306/skincare?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED}",
 "spring.datasource.username=${SKINCARE_DB_USERNAME:skincare}","spring.datasource.password=${SKINCARE_DB_PASSWORD:local_skincare_change_me}",
 "spring.sql.init.schema-locations=classpath:db/mysql/schema.sql","skincare.vector.backend=qdrant",
 "skincare.qdrant.url=${SKINCARE_QDRANT_URL:http://localhost:6333}","skincare.qdrant.api-key=${SKINCARE_QDRANT_API_KEY:}",
 "SKINCARE_RERANK_AUTO=false",
        "SKINCARE_BOOK_TEXT_DIR=/tmp/commerce-eval-empty-books", "SKINCARE_BOOK_VECTOR_DIR=/tmp/commerce-eval-empty-vectors"})
class CommercialRealComparisonTest {
    @Autowired CatalogStore catalog;
    @Autowired DemoCommerce commerce;
    @Autowired KnowledgeService knowledge;
    @Autowired ProfileService profiles;
    @Autowired OfficialIngredientService extractor;
    @Autowired ObjectMapper json;
    @Value("${SKINCARE_LLM_API_KEY:}") String key;
    @Value("${SKINCARE_LLM_BASE_URL:https://api.deepseek.com}") String base;
    @Value("${SKINCARE_LLM_MODEL:deepseek-flash}") String model;
    @Test void sameSnapshotAndTaskThroughSingleAndSupervisorModes() throws Exception {
        assertTrue(catalog.count()>0,"先执行真实导入和模拟报价初始化");
        assertFalse(key.isBlank());
        String user="real-commerce-eval";
        profiles.saveConfirmed(user,new ProfileUpdateRequest("干皮",List.of("香精"),true));
        var reports=new ArrayList<Map<String,Object>>();
        for(String mode:List.of("single","supervisor")) {
            var engine=new AgentCollaboration(catalog,commerce,knowledge,json,key,base,model,true,mode,16,32,90,1);
            engine.capture=true;
            var service=new RecommendationService((u,r,b)->List.of(),extractor,profiles,knowledge,new KnowledgeRelevanceFilter(),5,2,3,45,1800,engine,catalog);
            var w=service.prepare(new ChatRequest(user,"eval","找基础保湿面霜，避开香精，到手预算150元以内，收货华东"),null,null);
            service.startCollaboration(w,"real-"+mode+"-"+UUID.randomUUID());
            assertNull(w.questionField);
            long start=System.nanoTime();String error="";
            try {service.acquire(w);service.verify(w);service.check(w);service.quote(w);service.rank(w);service.summarize(w);service.render(w);service.validate(w);}
            catch(Exception failure){error=failure.getClass().getSimpleName();}
            var data=new LinkedHashMap<String,Object>();
            data.put("mode",mode);data.put("model",model);data.put("elapsedMs",(System.nanoTime()-start)/1_000_000);
            data.put("task",w.message);data.put("catalogCount",catalog.count());data.put("error",error);
            data.put("businessPassed",error.isBlank()&&!w.assessed.isEmpty()&&w.collaborationRun.quotes.stream().anyMatch(q->q.status().equals("AVAILABLE")));
            data.put("finalConstraintViolations",error.isBlank()?0:"guard rejected; no final output");
            data.put("collaboration",w.collaborationRun.report());data.put("diagnostics",w.collaborationRun.diagnostics);data.put("response",w.response);
            reports.add(data);
            assertEquals(List.of("香精"),profiles.find(user).orElseThrow().allergens());
            Files.createDirectories(Path.of("target/commerce-evaluation"));
            Files.writeString(Path.of("target/commerce-evaluation/real-comparison.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(reports));
        }
    }
}
