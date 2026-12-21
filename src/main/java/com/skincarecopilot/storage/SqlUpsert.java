package com.skincarecopilot.storage;

import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/** MySQL为业务默认，H2只供旧数据读取、回退和隔离测试；所有标识符只能来自代码常量。 */
public final class SqlUpsert {
    private static final Map<DataSource,Boolean> MYSQL=Collections.synchronizedMap(new WeakHashMap<>());
    private SqlUpsert() { }
    public static boolean mysql(JdbcTemplate jdbc) {
        return MYSQL.computeIfAbsent(Objects.requireNonNull(jdbc.getDataSource()),ds->{
            try(var c=ds.getConnection()) {
                String name=c.getMetaData().getDatabaseProductName();
                if(!name.equals("MySQL")&&!name.equals("H2"))throw new IllegalArgumentException("当前只支持MySQL或H2");
                return name.equals("MySQL");
            }catch(java.sql.SQLException e){throw new IllegalStateException("无法识别数据库类型",e);}
        });
    }
    public static String identifier(String name) {
        if(name==null||!name.matches("[a-z][a-z0-9_]*"))throw new IllegalArgumentException("非法SQL标识符");
        return name;
    }
    public static void write(JdbcTemplate jdbc,String table,List<String> columns,List<String> keys,Object...values) {
        identifier(table);columns.forEach(SqlUpsert::identifier);keys.forEach(SqlUpsert::identifier);
        if(columns.size()!=values.length||keys.isEmpty()||!columns.containsAll(keys))throw new IllegalArgumentException("Upsert列与参数不符");
        String fields=String.join(",",columns),parameters=String.join(",",Collections.nCopies(values.length,"?"));
        String sql;
        if(mysql(jdbc)) {
            var updates=columns.stream().filter(c->!keys.contains(c)).map(c->c+"=incoming."+c).toList();
            if(updates.isEmpty())updates=List.of(keys.get(0)+"=incoming."+keys.get(0));
            sql="INSERT INTO "+table+" ("+fields+") VALUES ("+parameters+") AS incoming ON DUPLICATE KEY UPDATE "+String.join(",",updates);
        }else sql="MERGE INTO "+table+" ("+fields+") KEY("+String.join(",",keys)+") VALUES ("+parameters+")";
        jdbc.update(sql,values);
    }
}
