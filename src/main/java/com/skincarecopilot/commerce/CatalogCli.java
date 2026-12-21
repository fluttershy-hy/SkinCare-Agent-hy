package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;

/** 离线命令复用应用 schema.sql，不启动模型或 Web 服务。 */
public class CatalogCli {
    public static void main(String[] args) throws Exception {
        if(args.length<2)throw new IllegalArgumentException("import <export.csv.gz> <limit> [jdbc-url]，或 simulate <jdbc-url>");
        var settings=com.skincarecopilot.storage.DatabaseSettings.target();
        String url=args[0].equals("import")?(args.length>3?args[3]:settings.url()):args[1];
        var ds=new DriverManagerDataSource(url,url.startsWith("jdbc:h2:")?"sa":settings.user(),url.startsWith("jdbc:h2:")?"":settings.password());
        com.skincarecopilot.storage.DatabaseSettings.initialize(ds);
        var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper();
        Object report;
        if(args[0].equals("import"))report=new CatalogImporter(jdbc,json).load(Path.of(args[1]),Integer.parseInt(args[2]));
        else if(args[0].equals("simulate")) report=java.util.Map.of("offers",new DemoCommerce(jdbc,new CatalogStore(jdbc)).generate(),"simulated",true,"version",DemoCommerce.VERSION);
        else throw new IllegalArgumentException("未知命令");
        System.out.println(json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }
}
