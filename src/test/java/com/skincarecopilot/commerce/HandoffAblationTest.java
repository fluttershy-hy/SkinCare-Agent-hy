package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 派发、提示词、工具回复、测试商品全部相同，仅切换父Agent的专家回传格式。 */
class HandoffAblationTest {
    @Test void compactPayloadReducesTransferredBytesWithoutChangingCallsOrQuotes() throws Exception {
        var json=new ObjectMapper();var rows=new ArrayList<Map<String,Object>>();
        for(boolean compact:List.of(false,true)) {
            var f=new AgentCollaborationTest();f.dir=Files.createTempDirectory("handoff-ablation-");f.setup();
            try {
                f.jdbc.update("UPDATE catalog_product SET ingredients_raw=ingredients_raw || ?",", UNKNOWN_LONG_TEST_FIELD".repeat(200));
                f.replies.addAll(List.of(f.tool("researchAgent",Map.of("query","保湿")),f.tool("searchCatalog",Map.of("query","保湿")),
                    f.result("productIds",List.of(AgentCollaborationTest.A,AgentCollaborationTest.B)),f.result("productIds",List.of(AgentCollaborationTest.A,AgentCollaborationTest.B)),
                    f.tool("quoteAgent",Map.of()),f.tools("offers","productId",AgentCollaborationTest.A,AgentCollaborationTest.B),
                    f.tools("calculate","offerId","test-offer-a","test-offer-b"),f.result("offerIds",List.of("test-offer-a","test-offer-b")),
                    f.result("offerIds",List.of("test-offer-a","test-offer-b")),f.summary()));
                var engine=f.engine("supervisor",16,32,30);engine.compactHandoff=compact;
                var run=engine.start("same-ablation-trace",3);run.requestText("比较保湿面霜并查依据，比较商家报价");
                var products=engine.research(run,f.needs());engine.quote(run,f.needs(),products.stream().map(CatalogStore.Product::id).toList());engine.summarize(run,List.of());
                assertTrue(run.issues.isEmpty());
                var report=run.report();long wire=f.requests.stream().mapToLong(r->r.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum();
                rows.add(Map.of("compact",compact,"modelCalls",report.modelCalls(),"toolCalls",report.toolCalls(),"requestUtf8Bytes",wire,
                    "quotes",report.quotes(),"handoffs",report.handoffs(),"tokens","fixture的token为预设计数，不作为真实用量；不由字节推断"));
            } finally {f.close();}
        }
        assertEquals(rows.get(0).get("modelCalls"),rows.get(1).get("modelCalls"));
        assertEquals(rows.get(0).get("toolCalls"),rows.get(1).get("toolCalls"));assertEquals(rows.get(0).get("quotes"),rows.get(1).get("quotes"));
        assertTrue((long)rows.get(1).get("requestUtf8Bytes")<(long)rows.get(0).get("requestUtf8Bytes"));
        Path out=Path.of("target/dispatch-evaluation/handoff-ablation.json");Files.createDirectories(out.getParent());Files.writeString(out,json.writerWithDefaultPrettyPrinter().writeValueAsString(rows));
    }
}
