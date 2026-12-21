package com.skincarecopilot.storage;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class BusinessDataMigratorTest {
    DriverManagerDataSource source(){return new DriverManagerDataSource("jdbc:h2:mem:m"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");}
    @Test void migrationIsRepeatableAndRejectsConflictsWithoutOverwriting() throws Exception {
        var a=source();var b=source();var from=new JdbcTemplate(a);var to=new JdbcTemplate(b);
        for(var j:List.of(from,to))j.execute("CREATE TABLE user_profile(user_id VARCHAR(40) PRIMARY KEY,skin_type VARCHAR(80))");
        from.update("INSERT INTO user_profile VALUES ('test','干皮')");var migration=new BusinessDataMigrator();
        assertEquals(1,migration.migrate(a,b).get(0).inserted());assertEquals(1,migration.migrate(a,b).get(0).unchanged());
        to.update("UPDATE user_profile SET skin_type='油皮' WHERE user_id='test'");
        from.update("INSERT INTO user_profile VALUES ('new','测试')");
        assertThrows(IllegalStateException.class,()->migration.migrate(a,b));assertEquals("油皮",to.queryForObject("SELECT skin_type FROM user_profile",String.class));
        assertEquals("干皮",from.queryForObject("SELECT skin_type FROM user_profile WHERE user_id='test'",String.class));
        assertEquals(0,to.queryForObject("SELECT COUNT(*) FROM user_profile WHERE user_id='new'",Integer.class),"本表失败必须回滚之前插入");
    }
    @Test void upsertKeepsKeysAndUpdatesOnlyDeclaredColumns() {
        var jdbc=new JdbcTemplate(source());jdbc.execute("CREATE TABLE test_data(id INT PRIMARY KEY,value_text VARCHAR(80),retained VARCHAR(80) DEFAULT 'original')");
        SqlUpsert.write(jdbc,"test_data",List.of("id","value_text"),List.of("id"),1,"a");SqlUpsert.write(jdbc,"test_data",List.of("id","value_text"),List.of("id"),1,"b");
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM test_data",Integer.class));assertEquals("original",jdbc.queryForObject("SELECT retained FROM test_data",String.class));
        assertThrows(IllegalArgumentException.class,()->SqlUpsert.write(jdbc,"x;DROP TABLE test_data",List.of("id"),List.of("id"),1));
    }
}
