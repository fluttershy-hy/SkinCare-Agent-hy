package com.skincarecopilot.storage;

import java.nio.file.*;
import java.util.Properties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;

/** 离线工具与Spring配置使用同名环境变量；不打印凭据。 */
public record DatabaseSettings(String url,String user,String password) {
    public static final String DEFAULT_URL="jdbc:mysql://localhost:3306/skincare?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED";
    public static String setting(String key,String fallback) {
        String value=System.getenv(key);if(value!=null)return value;
        var p=new Properties();Path file=Path.of(".env");
        if(Files.isRegularFile(file))try(var in=Files.newInputStream(file)){p.load(in);}catch(Exception e){throw new IllegalStateException("无法读取.env",e);}
        return p.getProperty(key,fallback);
    }
    public static DatabaseSettings target(){return new DatabaseSettings(setting("SKINCARE_DB_URL",DEFAULT_URL),setting("SKINCARE_DB_USERNAME","skincare"),setting("SKINCARE_DB_PASSWORD","local_skincare_change_me"));}
    public DriverManagerDataSource dataSource(){return new DriverManagerDataSource(url,user,password);}
    public static void initialize(DriverManagerDataSource ds) {
        var jdbc=new JdbcTemplate(ds);
        new ResourceDatabasePopulator(new ClassPathResource(SqlUpsert.mysql(jdbc)?"db/mysql/schema.sql":"db/h2/schema.sql")).execute(ds);
    }
}
