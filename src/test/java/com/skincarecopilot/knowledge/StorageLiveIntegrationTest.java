package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.storage.*;
import com.skincarecopilot.profile.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

/** 明确启用真实MySQL/Qdrant。测试标识使用隔离前缀，不覆盖实际迁移资料。 */
@EnabledIfEnvironmentVariable(named="SKINCARE_STORAGE_INTEGRATION",matches="true")
class StorageLiveIntegrationTest {
    @Test void realSqlMigrationAndVersionedQdrantRoundtrip() throws Exception {
        var ds=DatabaseSettings.target().dataSource();DatabaseSettings.initialize(ds);var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper();
        String suffix=UUID.randomUUID().toString().replace("-","").substring(0,12),user="storage-test-"+suffix,alias="storage_test_"+suffix;
        var source=new DriverManagerDataSource("jdbc:h2:mem:storage"+suffix+";DB_CLOSE_DELAY=-1","sa","");var from=new JdbcTemplate(source);
        from.execute("CREATE TABLE user_profile(user_id VARCHAR(40) PRIMARY KEY,skin_type VARCHAR(80) NOT NULL)");from.update("INSERT INTO user_profile VALUES (?,?)",user,"测试干皮");
        var migration=new BusinessDataMigrator();assertEquals(1,migration.migrate(source,ds).get(0).inserted());assertEquals(1,migration.migrate(source,ds).get(0).unchanged());
        var profiles=new ProfileService(jdbc);profiles.saveConfirmed(user,new ProfileUpdateRequest("测试敏感肌",List.of("香精"),true));assertEquals(List.of("香精"),profiles.find(user).orElseThrow().allergens());
        assertThrows(IllegalStateException.class,()->migration.migrate(source,ds));assertEquals("测试敏感肌",profiles.find(user).orElseThrow().skinType());
        var conversations=new com.skincarecopilot.chat.ConversationStore(jdbc,json);
        byte[] image={(byte)0x89,0x50,0x4e,0x47,1,2,3,4};
        long turn=conversations.savePhoto(user,"storage-test","图片持久化测试",new com.skincarecopilot.chat.ChatResponse("测试保存"),image);
        assertArrayEquals(image,conversations.photo(user,"storage-test",turn).orElseThrow().bytes());
        assertEquals(1,conversations.find(user,"storage-test").size());
        var remote=new QdrantClient(DatabaseSettings.setting("SKINCARE_QDRANT_URL","http://localhost:6333"),DatabaseSettings.setting("SKINCARE_QDRANT_API_KEY",""),json);var repo=new KnowledgeIndexRepository(jdbc,alias);var publisher=new KnowledgeIndexPublisher(remote,repo,json,alias);
        var entry=new KnowledgeEntry("test-"+suffix,"AAD","隔离测试资料","https://example.test/knowledge","测试章节","2026-01-01","测试摘录","测试保湿正文");var chunk=new KnowledgeChunk(entry.id()+":0",entry.id(),0,6,entry.text(),entry);
        float[] vector=new float[512];vector[0]=1;var point=new KnowledgeIndexPublisher.Point(chunk,vector,"curated");
        var first=publisher.publish(List.of(point));assertEquals("ACTIVE",first.status());assertEquals("UNCHANGED",publisher.publish(List.of(point)).status());assertEquals(1,remote.count(first.collection()));
        var hits=remote.search(first.collection(),vector,3,"curated",true,0.6);assertEquals(chunk.id(),hits.get(0).chunk().id());assertEquals(entry.url(),hits.get(0).chunk().source().url());
        assertEquals(1,remote.chunks(first.collection()).size());
        var edited=new KnowledgeChunk(chunk.id(),chunk.entryId(),0,6,"测试修改正文",entry);var second=publisher.publish(List.of(new KnowledgeIndexPublisher.Point(edited,vector,"curated")));
        assertNotEquals(first.collection(),second.collection());assertEquals(second.collection(),repo.active().collection());assertEquals(1,remote.count(second.collection()));
        try(var ignored=repo.writerLock()){assertThrows(IllegalStateException.class,repo::writerLock);}
        Files.createDirectories(Path.of("target/storage-evaluation"));Files.writeString(Path.of("target/storage-evaluation/live-roundtrip.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("database","MySQL","vectors","Qdrant","migrationIdempotent",true,"conflictsRejected",true,"profileAndAliases",true,"vectorIdempotent",true,"versionChanged",true,"sourceRoundtrip",true,"publisherLock",true)));
        // 只清理本测试创建的用户记录；隔离向量集合保留供诊断，不触碰生产alias。
        jdbc.update("DELETE FROM conversation_photo WHERE turn_id=?",turn);
        jdbc.update("DELETE FROM conversation_turn WHERE user_id=?",user);
        jdbc.update("DELETE FROM user_allergen WHERE user_id=?",user);jdbc.update("DELETE FROM user_profile WHERE user_id=?",user);
    }
}
