package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.storage.DatabaseSettings;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KnowledgeIndexPublisherTest {
    JdbcTemplate jdbc;QdrantClient remote;KnowledgeIndexRepository repo;KnowledgeIndexPublisher publisher;
    @BeforeEach void setup(){
        var ds=new DriverManagerDataSource("jdbc:h2:mem:k"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");DatabaseSettings.initialize(ds);jdbc=new JdbcTemplate(ds);
        remote=mock(QdrantClient.class);repo=new KnowledgeIndexRepository(jdbc,"test_knowledge");publisher=new KnowledgeIndexPublisher(remote,repo,new ObjectMapper(),"test_knowledge");
    }
    KnowledgeIndexPublisher.Point point(String text) {
        var source=new KnowledgeEntry("test-source","AAD","测试","https://example.test","测试章节","2026-01-01","测试摘录",text);
        var c=new KnowledgeChunk("test-source:0","test-source",0,text.length(),text,source);float[] v=new float[512];v[0]=1;
        return new KnowledgeIndexPublisher.Point(c,v,"curated");
    }
    @Test void repeatDoesNotDuplicateAndFailedBuildKeepsOldVersion() throws Exception {
        when(remote.count(anyString())).thenReturn(1L);
        var first=publisher.publish(List.of(point("测试原文")));assertEquals("ACTIVE",first.status());
        assertEquals("UNCHANGED",publisher.publish(List.of(point("测试原文"))).status());verify(remote,times(1)).upsert(anyString(),anyList());
        doThrow(new IllegalStateException("模拟网络失败")).when(remote).upsert(anyString(),anyList());
        assertThrows(IllegalStateException.class,()->publisher.publish(List.of(point("更新后的测试原文"))));
        assertEquals(first.collection(),repo.active().collection());assertEquals("FAILED",jdbc.queryForObject("SELECT status FROM knowledge_index_job ORDER BY started_at DESC LIMIT 1",String.class));
        verify(remote,times(1)).alias(anyString(),anyString());
        doNothing().when(remote).upsert(anyString(),anyList());var updated=publisher.publish(List.of(point("更新后的测试原文")));
        assertNotEquals(first.collection(),updated.collection());assertEquals(updated.collection(),repo.active().collection());
    }
    @Test void invalidDimensionsAndDuplicateIdsNeverPublish() {
        var good=point("测试");assertThrows(IllegalArgumentException.class,()->publisher.publish(List.of(good,good)));
        assertThrows(IllegalArgumentException.class,()->publisher.publish(List.of(new KnowledgeIndexPublisher.Point(good.chunk(),new float[3],"curated"))));
        assertNull(repo.active());verifyNoInteractions(remote);
    }
    @Test void aliasesFailBeforeSqlPublicationAndRetryCanRecover() throws Exception {
        when(remote.count(anyString())).thenReturn(1L);var old=publisher.publish(List.of(point("旧资料")));
        doThrow(new IllegalStateException("模拟别名失败")).when(remote).alias(anyString(),anyString());
        assertThrows(IllegalStateException.class,()->publisher.publish(List.of(point("新资料"))));assertEquals(old.collection(),repo.active().collection());
        doNothing().when(remote).alias(anyString(),anyString());assertEquals("ACTIVE",publisher.publish(List.of(point("新资料"))).status());
    }
    @Test void unavailableOrTruncatedIndexIsNotReady() throws Exception {
        when(remote.count(anyString())).thenReturn(1L);publisher.publish(List.of(point("资料")));
        var reader=new QdrantKnowledgeIndex(remote,repo);
        when(remote.count(anyString())).thenReturn(0L);
        assertEquals(false,reader.status().get("ready"));assertEquals("POINT_COUNT_MISMATCH",reader.status().get("error"));
        when(remote.count(anyString())).thenThrow(new IllegalStateException("模拟服务离线"));
        assertEquals(false,reader.status().get("ready"));assertEquals("QDRANT_UNAVAILABLE",reader.status().get("error"));
    }
}
