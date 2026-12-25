package com.skincarecopilot.preference;

import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="SKINCARE_PREFERENCE_MYSQL_TEST",matches="true")
@SpringJUnitConfig(PreferenceMySqlLiveTest.Config.class)
class PreferenceMySqlLiveTest {
    @Configuration @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource()throws Exception{
            var ds=new com.mysql.cj.jdbc.MysqlDataSource();ds.setURL(System.getenv("SKINCARE_PREFERENCE_MYSQL_URL"));
            ds.setUser(System.getenv("SKINCARE_PREFERENCE_MYSQL_USER"));ds.setPassword(System.getenv("SKINCARE_PREFERENCE_MYSQL_PASSWORD"));
            new ResourceDatabasePopulator(new ClassPathResource("db/mysql/schema.sql")).execute(ds);return ds;
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds);}
        @Bean DataSourceTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean PreferenceStore preferenceStore(JdbcTemplate jdbc){return new PreferenceStore(jdbc);}
    }
    @Autowired PreferenceStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSourceTransactionManager transactions;
    @Test void actualMySqlDdlConfirmationConcurrentEditDeleteAndCommitFence()throws Exception{
        try(var connection=jdbc.getDataSource().getConnection()){assertEquals("MySQL",connection.getMetaData().getDatabaseProductName());}
        String user="live"+UUID.randomUUID().toString().substring(0,12);
        var p=store.propose(user,"AVOID_INGREDIENT","香精",null,null,null);var f=store.confirm(user,p.id(),1);
        assertEquals("FRAGRANCE",store.snapshot(user).facts().get(0).value());
        var a=store.propose(user,"TEXTURE","清爽",f.id(),1L,null);
        var b=store.propose(user,"TEXTURE","厚润",f.id(),1L,null);
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);int successes=0;
        try{
            var tasks=new ArrayList<Future<Boolean>>();
            for(var change:List.of(a,b))tasks.add(pool.submit(()->{start.await();try{store.confirm(user,change.id(),1);return true;}catch(PreferenceConflictException expected){return false;}}));
            start.countDown();for(var task:tasks)if(task.get(15,TimeUnit.SECONDS))successes++;
        }finally{pool.shutdownNow();}
        assertEquals(1,successes);long oldRevision=store.snapshot(user).revision();store.delete(user,f.id(),2);
        assertTrue(store.snapshot(user).facts().isEmpty());
        assertEquals("",jdbc.queryForObject("SELECT pref_value FROM user_preference WHERE fact_id=?",String.class,f.id()));
        assertThrows(PreferenceConflictException.class,()->new TransactionTemplate(transactions).execute(status->{
            jdbc.update("INSERT INTO conversation_turn(user_id,session_id,kind,question,response_json) VALUES (?,'s','chat','stale','{}')",user);
            store.assertRevision(user,oldRevision);return null;
        }));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM conversation_turn WHERE user_id=?",Integer.class,user));
        var dir=java.nio.file.Path.of("target/context-evaluation");java.nio.file.Files.createDirectories(dir);
        try(var connection=jdbc.getDataSource().getConnection()){
            new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(dir.resolve("phase34-mysql.json").toFile(),Map.of(
                    "database",connection.getMetaData().getDatabaseProductName(),"serverVersion",connection.getMetaData().getDatabaseProductVersion(),
                    "isolatedTestDatabase",true,"confirmationPassed",true,"concurrentEditPassed",true,"plaintextDeletionPassed",true,
                    "staleReplyRollbackPassed",true,"realModelCalls",false));
        }
    }
}
