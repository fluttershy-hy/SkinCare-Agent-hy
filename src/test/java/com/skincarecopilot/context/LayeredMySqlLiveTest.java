package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="SKINCARE_LAYERED_MYSQL_TEST",matches="true")
class LayeredMySqlLiveTest {
    @Test void additiveDdlEvidenceGrantCasAndRollbackUseRealMySql()throws Exception{
        var ds=new com.mysql.cj.jdbc.MysqlDataSource();ds.setURL(System.getenv("SKINCARE_LAYERED_MYSQL_URL"));ds.setUser("root");ds.setPassword(System.getenv("SKINCARE_LAYERED_MYSQL_PASSWORD"));
        new ResourceDatabasePopulator(new ClassPathResource("db/mysql/schema.sql")).execute(ds);
        // Additive DDL must also be idempotent on the second startup.
        new ResourceDatabasePopulator(new ClassPathResource("db/mysql/schema.sql")).execute(ds);
        var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper();var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        try(var c=ds.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}
        var scope=new ContextScope("mysql-"+UUID.randomUUID().toString().substring(0,8),"s","task","RESEARCH","1");
        var evidence=new EvidenceStore(jdbc,json);var states=new ContextStateStore(jdbc,json);
        var ref=evidence.write(scope,EvidenceStore.Kind.PRODUCT_FACT,"sku:1","{\"status\":\"UNKNOWN\",\"formula\":\"中文🙂\"}",60000);
        var quote=new ContextScope(scope.owner(),"s","task","QUOTE","1");evidence.grant(ref.id(),scope,quote,"sku:1");assertEquals(EvidenceStore.Status.AVAILABLE,evidence.read(ref.id(),quote,0,512,List.of()).status());
        var data=ContextStateStore.Data.empty("AUTOMATIC_PREFIX");var candidate=new ContextStateStore.Candidate(0,new ContextStateStore.Snapshot(scope,1,0,"prefix-v1",System.currentTimeMillis(),data));
        tx.executeWithoutResult(s->states.commit(candidate));assertEquals(1,states.load(scope).version());assertThrows(RuntimeException.class,()->tx.executeWithoutResult(s->states.commit(candidate)));
        var next=new ContextStateStore.Candidate(1,new ContextStateStore.Snapshot(scope,2,1,"prefix-v1",System.currentTimeMillis(),data));
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{states.commit(next);throw new IllegalStateException("final business save failed");}));assertEquals(1,states.load(scope).version());assertEquals(0,states.load(scope).epoch());
        var path=java.nio.file.Path.of("target/context-evaluation/layered-mysql.json");java.nio.file.Files.createDirectories(path.getParent());json.writerWithDefaultPrettyPrinter().writeValue(path.toFile(),Map.of("status","PASS","engine","MySQL","checks",List.of("additive-idempotent-DDL","unicode-evidence","role-grant","CAS","transaction-rollback")));
    }
}
