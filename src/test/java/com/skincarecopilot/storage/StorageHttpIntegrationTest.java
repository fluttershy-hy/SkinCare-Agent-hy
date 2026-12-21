package com.skincarecopilot.storage;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** 真实MySQL、Qdrant、认证与聊天HTTP；禁用付费生成，仅验证存储和确定性推荐链。 */
@EnabledIfEnvironmentVariable(named="SKINCARE_STORAGE_INTEGRATION",matches="true")
@SpringBootTest(useMainMethod=SpringBootTest.UseMainMethod.ALWAYS,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "spring.config.import=optional:file:./.env[.properties]",
 "spring.datasource.url=${SKINCARE_DB_URL:jdbc:mysql://localhost:3306/skincare?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED}",
 "spring.datasource.username=${SKINCARE_DB_USERNAME:skincare}","spring.datasource.password=${SKINCARE_DB_PASSWORD:local_skincare_change_me}",
 "spring.sql.init.schema-locations=classpath:db/mysql/schema.sql","skincare.vector.backend=qdrant",
 "skincare.qdrant.url=${SKINCARE_QDRANT_URL:http://localhost:6333}","skincare.qdrant.api-key=${SKINCARE_QDRANT_API_KEY:}",
 "SKINCARE_LLM_API_KEY=","SKINCARE_COLLAB_MODE=direct","SKINCARE_RERANK_AUTO=false"})
class StorageHttpIntegrationTest {
    @LocalServerPort int port;@Autowired ObjectMapper json;@Autowired JdbcTemplate jdbc;
    final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
    String header,token;
    HttpResponse<String> send(String path,Object body,String method) throws Exception {
        var r=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).timeout(Duration.ofSeconds(90));
        if(body==null)r.GET();else r.header("Content-Type","application/json").header(header,token).method(method,HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return http.send(r.build(),HttpResponse.BodyHandlers.ofString());
    }
    void csrf() throws Exception {var r=json.readTree(send("/api/auth/csrf",null,"GET").body());header=r.path("header").asText();token=r.path("token").asText();}
    @Test void loginKnowledgeSourcesAndMultiturnRecommendationUseNewStorage() throws Exception {
        csrf();var registration=send("/api/auth/register",Map.of("username","storage_"+UUID.randomUUID().toString().substring(0,8),"password","storage-test-only-123"),"POST");
        assertEquals(200,registration.statusCode());String user=json.readTree(registration.body()).path("userId").asText();csrf();
        try {
            assertEquals(200,send("/api/profiles/"+user,Map.of("skinType","干皮","allergens",List.of("香精"),"confirmed",true),"PUT").statusCode());
            var state=json.readTree(send("/api/knowledge/index/status",null,"GET").body());assertEquals("qdrant",state.path("backend").asText());assertTrue(state.path("ready").asBoolean());assertTrue(state.path("points").asInt()>100);
            var hits=send("/api/knowledge/search",Map.of("query","温和洁面 保湿 防晒","topK",3),"POST");assertEquals(200,hits.statusCode());var result=json.readTree(hits.body());assertFalse(result.path("matches").isEmpty());assertFalse(result.at("/matches/0/chunk/source/url").asText().isBlank());
            var rounds=new ArrayList<Object>();int revision=0;
            for(String message:List.of("找保湿面霜，收货华东","到手预算150元以内","配送地区改到偏远")) {
                var response=send("/api/chat",Map.of("userId",user,"sessionId","storage-http","message",message),"POST");assertEquals(200,response.statusCode());var body=json.readTree(response.body());
                assertEquals("RECOMMENDATION",body.path("route").asText());assertEquals("0",response.headers().firstValue("X-Model-Calls").orElse(""));
                assertTrue(body.at("/recommendation/requirements/revision").asInt()>revision);revision=body.at("/recommendation/requirements/revision").asInt();
                if(message.contains("预算")||message.contains("偏远"))assertTrue(body.at("/recommendation/reused").asBoolean());
                rounds.add(Map.of("input",message,"response",body));
            }
            assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM conversation_turn WHERE user_id=?",Integer.class,user));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM consultation_state WHERE user_id=?",Integer.class,user));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_allergen WHERE user_id=?",Integer.class,user));
            Path dir=Path.of("target/storage-evaluation");Files.createDirectories(dir);Files.writeString(dir.resolve("http-roundtrip.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("backendStatus",state,"retrieval",result,"rounds",rounds,"database","MySQL","paidModelCalls",0)));
        }finally {
            jdbc.update("DELETE FROM consultation_state WHERE user_id=?",user);jdbc.update("DELETE FROM conversation_turn WHERE user_id=?",user);
            jdbc.update("DELETE FROM user_allergen WHERE user_id=?",user);jdbc.update("DELETE FROM user_profile WHERE user_id=?",user);jdbc.update("DELETE FROM app_account WHERE user_id=?",user);
        }
    }
}
