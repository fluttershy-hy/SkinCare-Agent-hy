package com.skincarecopilot.preference;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import static org.junit.jupiter.api.Assertions.*;

class PreferenceRestartProcessTest {
    @TempDir Path directory;
    @Test void freshJvmReadsOnlyActiveSqlFactsAndOldProposalCannotResurrectDeletedFact()throws Exception{
        for(String mode:new String[]{"write","read"}){
            Path log=directory.resolve(mode+".log");String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
            var child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",cp,
                    PreferenceRestartProcessTest.class.getName(),mode,directory.resolve("preferences").toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try{assertTrue(child.waitFor(30,TimeUnit.SECONDS));assertEquals(0,child.exitValue(),Files.readString(log));}
            finally{if(child.isAlive())child.destroyForcibly();}
        }
    }
    @Configuration @EnableTransactionManagement
    static class Config {
        @Bean JdbcDataSource dataSource(){var ds=new JdbcDataSource();ds.setURL("jdbc:h2:file:"+System.getProperty("preference.test.db"));ds.setUser("sa");new ResourceDatabasePopulator(new ClassPathResource("db/h2/schema.sql")).execute(ds);return ds;}
        @Bean JdbcTemplate jdbcTemplate(JdbcDataSource ds){return new JdbcTemplate(ds);}
        @Bean DataSourceTransactionManager transactionManager(JdbcDataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean PreferenceStore preferenceStore(JdbcTemplate jdbc){return new PreferenceStore(jdbc);}
    }
    public static void main(String[] args){
        System.setProperty("preference.test.db",args[1]);
        try(var context=new AnnotationConfigApplicationContext(Config.class)){
            var store=context.getBean(PreferenceStore.class);var jdbc=context.getBean(JdbcTemplate.class);
            if(args[0].equals("write")){
                var p=store.propose("restart","TEXTURE","清爽",null,null,null);store.confirm("restart",p.id(),1);
                var q=store.propose("restart","AVOID_INGREDIENT","香精",null,null,null);var fact=store.confirm("restart",q.id(),1);store.delete("restart",fact.id(),1);
            }else{
                var current=store.snapshot("restart");
                if(current.revision()!=3||current.facts().size()!=1||!current.facts().get(0).value().equals("清爽"))throw new IllegalStateException("Preference recovery mismatch");
                String proposal=jdbc.queryForObject("SELECT source_proposal_id FROM user_preference WHERE user_id='restart' AND status='DELETED'",String.class);
                try{store.confirm("restart",proposal,1);throw new IllegalStateException("Deleted fact revived");}catch(PreferenceConflictException expected){}
                String value=jdbc.queryForObject("SELECT pref_value FROM user_preference WHERE user_id='restart' AND status='DELETED'",String.class);
                if(!value.isEmpty())throw new IllegalStateException("Deleted plaintext was retained");
            }
        }
    }
}
