package com.skincarecopilot.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

public class StorageMigrationCli {
    static String hash(Path p) throws Exception {
        var d=MessageDigest.getInstance("SHA-256");try(var in=new DigestInputStream(Files.newInputStream(p),d)){in.transferTo(java.io.OutputStream.nullOutputStream());}return HexFormat.of().formatHex(d.digest());
    }
    public static void main(String[] args) throws Exception {
        if(args.length<1)throw new IllegalArgumentException("用法：StorageMigrationCli <原H2文件.mv.db> [报告.json]；先停止旧应用");
        Path file=Path.of(args[0]).toAbsolutePath().normalize();if(!Files.isRegularFile(file)||!file.toString().endsWith(".mv.db"))throw new IllegalArgumentException("需提供已有H2 .mv.db文件");
        var target=DatabaseSettings.target();if(!target.url().startsWith("jdbc:mysql:"))throw new IllegalArgumentException("迁移目标必须为MySQL");
        String sourceUrl="jdbc:h2:file:"+file.toString().replaceFirst("\\.mv\\.db$","")+";ACCESS_MODE_DATA=r;IFEXISTS=TRUE";
        var from=new DriverManagerDataSource(sourceUrl,"sa",DatabaseSettings.setting("SKINCARE_H2_PASSWORD",""));var to=target.dataSource();DatabaseSettings.initialize(to);
        Path dir=Path.of("data/backups");Files.createDirectories(dir);String stamp=Instant.now().toString().replace(':','-');Path backup=dir.resolve("skincare-before-mysql-"+stamp+".mv.db");String initial;
        List<BusinessDataMigrator.TableReport> rows;
        try(var lock=from.getConnection()) {
            initial=hash(file);Files.copy(file,backup);
            if(!initial.equals(hash(backup)))throw new IllegalStateException("H2备份哈希校验失败");
            rows=new BusinessDataMigrator().migrate(from,to);
        }
        boolean unchanged=initial.equals(hash(file));if(!unchanged)throw new IllegalStateException("H2源文件发生变化，请检查源服务是否已停止");
        var report=new LinkedHashMap<String,Object>();report.put("sourceDatabase","H2只读");report.put("targetDatabase","MySQL");report.put("sourceUnchanged",unchanged);report.put("sourceSha256",initial);report.put("backup",backup.toString());report.put("tables",rows);
        Path out=Path.of(args.length>1?args[1]:"data/migration/h2-to-mysql-report.json");Files.createDirectories(out.toAbsolutePath().getParent());new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(out.toFile(),report);
        System.out.println("迁移完成，源文件未修改，报告："+out);
    }
}
