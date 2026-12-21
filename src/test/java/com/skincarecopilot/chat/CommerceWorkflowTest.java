package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.commerce.*;
import com.skincarecopilot.profile.*;
import com.skincarecopilot.knowledge.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:commerce-workflow;DB_CLOSE_DELAY=-1", "SKINCARE_COLLAB_MODE=direct", "SKINCARE_RERANK_AUTO=false"})
class CommerceWorkflowTest {
    @Autowired CatalogImporter importer;
    @Autowired DemoCommerce commerce;
    @Autowired ChatWorkflow workflow;
    @Autowired ConversationStore conversations;
    @Autowired ProfileService profiles;
    @MockitoBean KnowledgeService knowledge;
    @TempDir Path dir;
    @BeforeEach void data() throws Exception {
        String csv="code\tproduct_name\tbrands_en\tcategories_tags\tquantity\tingredients_text\tlast_modified_datetime\n"
                +"9900000000001\t测试保湿面霜A\t测试品牌\ten:facial-creams\t30ml\tWater,Glycerin\t2026-01-01\n"
                +"9900000000002\t测试保湿面霜B\t测试品牌\ten:facial-creams\t50ml\tWater,Parfum\t2026-01-01\n";
        var file=dir.resolve("fixed.csv.gz");try(var out=new GZIPOutputStream(Files.newOutputStream(file))){out.write(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        importer.load(file,250);commerce.generate();
        when(knowledge.search(anyString(),anyInt())).thenReturn(new KnowledgeService.SearchResult("test","test",.5,List.of()));
    }
    @Test void replayUpdatesBudgetRegionAndAllergyWithoutStaleResultsOrProfileWrites() throws Exception {
        String user="commerce-replay";profiles.saveConfirmed(user,new ProfileUpdateRequest("干皮",List.of(),true));
        var output=new ArrayList<Map<String,Object>>();int revision=0;
        for(String message:List.of("找保湿面霜，收货华东","避开香精","到手预算150元以内","配送地区改到偏远","查看最终推荐")) {
            var result=workflow.execute(new ChatRequest(user,"s",message));
            var report=result.response().recommendation();assertNotNull(report,message);
            assertTrue(report.requirements().revision()>=revision);revision=report.requirements().revision();
            var collaboration=report.collaboration();assertNotNull(collaboration);
            assertEquals(revision,collaboration.requirementVersion());
            assertTrue(collaboration.tasks().stream().allMatch(t->t.task().requirementVersion()==collaboration.requirementVersion()));
            assertEquals(0,result.metrics().modelCalls());
            if(message.equals("避开香精")) {
                assertTrue(report.results().stream().filter(a->a.candidate().id().equals("obf:9900000000002")).allMatch(a->a.status()==com.skincarecopilot.recommendation.Recommendation.Status.FAIL));
                assertTrue(collaboration.quotes().stream().noneMatch(q->q.productId().equals("obf:9900000000002")));
            }
            if(message.contains("偏远")||message.contains("最终")) {
                assertTrue(collaboration.quotes().stream().noneMatch(q->q.status().equals("AVAILABLE")));
                assertNull(report.requirements().market(),"配送地区不能被提取成产品销售市场");
                assertTrue(report.reused(),"仅改配送地区须复用有效目录资料");
            }
            output.add(Map.of("input",message,"response",result.response(),"traceId",result.runId()));
        }
        assertEquals(5,conversations.find(user,"s").size());assertEquals(List.of(),profiles.find(user).orElseThrow().allergens());
        assertEquals("偏远",conversations.state(user,"s").recommendation().requirements().deliveryRegion());
        assertNull(conversations.state(user,"other"));
        Files.createDirectories(Path.of("target/commerce-evaluation"));
        Files.writeString(Path.of("target/commerce-evaluation/multiturn.json"),new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(output));
    }
    @Test void regionClarificationAndSpecificBarcodeKeepSimplePath() {
        var first=workflow.execute(new ChatRequest("simple-commerce","s","查询9900000000001的成分和价格"));
        assertEquals("recommendationRegion",conversations.state("simple-commerce","s").consultation().pendingField());
        assertEquals(1,first.response().answer().chars().filter(c->c=='？').count());
        var next=workflow.execute(new ChatRequest("simple-commerce","s","华东，2件"));
        assertEquals(2,next.response().recommendation().requirements().quantity());
        assertTrue(next.response().recommendation().collaboration().tasks().stream().allMatch(t->t.task().role().startsWith("DIRECT")));
        assertTrue(next.response().recommendation().collaboration().quotes().stream().allMatch(q->q.quantity()==2));
    }
    @Test void anotherUserDoesNotInheritConstraints() {
        workflow.execute(new ChatRequest("commercial-one","s","找保湿产品，避开香精，收货华东"));
        var second=workflow.execute(new ChatRequest("commercial-two","s","找保湿产品，收货华北"));
        assertTrue(second.response().recommendation().requirements().avoid().isEmpty());
        assertEquals("华北",second.response().recommendation().requirements().deliveryRegion());
    }
}
