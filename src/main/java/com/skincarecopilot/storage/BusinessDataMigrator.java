package com.skincarecopilot.storage;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 离线逐表迁移。已有同主键只允许完全相同；不覆盖目标用户数据，失败表回滚，可重复运行续接。 */
public final class BusinessDataMigrator {
    public static final List<String> TABLES=List.of("app_account","user_profile","user_allergen","user_product_ingredients","conversation_turn","conversation_photo","consultation_state","book_page_index","catalog_product","catalog_ingredient","catalog_import","demo_warehouse","demo_offer","demo_shipping_rule","demo_tax_rule");
    public record TableReport(String table,long sourceRows,long inserted,long unchanged,long targetRows,String sourceHash) { }
    public List<TableReport> migrate(DataSource source,DataSource target) throws Exception {
        var reports=new ArrayList<TableReport>();
        try(var from=source.getConnection();var to=target.getConnection()) {
            from.setReadOnly(true);to.setAutoCommit(false);
            for(String table:TABLES) {
                if(!exists(from,table))continue;
                try {
                    var columns=new ArrayList<String>();
                    try(var rs=from.createStatement().executeQuery("SELECT * FROM "+table+" WHERE 1=0")){var m=rs.getMetaData();for(int i=1;i<=m.getColumnCount();i++)columns.add(m.getColumnName(i).toLowerCase(Locale.ROOT));}
                    var keyOrder=new TreeMap<Short,String>();
                    try(var rs=from.getMetaData().getPrimaryKeys(null,"PUBLIC",table.toUpperCase(Locale.ROOT))){while(rs.next())keyOrder.put(rs.getShort("KEY_SEQ"),rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));}
                    if(keyOrder.isEmpty())throw new IllegalStateException("迁移表没有主键");
                    var keys=List.copyOf(keyOrder.values());columns.forEach(SqlUpsert::identifier);keys.forEach(SqlUpsert::identifier);
                    String names=String.join(",",columns),where=String.join(" AND ",keys.stream().map(k->k+"=?").toList());
                    var digest=MessageDigest.getInstance("SHA-256");var json=new ObjectMapper();long rows=0,inserted=0,unchanged=0;
                    try(var select=from.prepareStatement("SELECT "+names+" FROM "+table+" ORDER BY "+String.join(",",keys));
                        var read=to.prepareStatement("SELECT "+names+" FROM "+table+" WHERE "+where);
                        var write=to.prepareStatement("INSERT INTO "+table+" ("+names+") VALUES ("+String.join(",",Collections.nCopies(columns.size(),"?"))+")")) {
                        select.setFetchSize(128);
                        try(var rs=select.executeQuery()) {while(rs.next()) {
                            Object[] values=new Object[columns.size()];for(int i=0;i<values.length;i++)values[i]=value(rs.getObject(i+1));
                            digest.update(json.writeValueAsBytes(Arrays.stream(values).map(BusinessDataMigrator::canonical).toList()));
                            for(int i=0;i<keys.size();i++)read.setObject(i+1,values[columns.indexOf(keys.get(i))]);
                            boolean present;
                            try(var old=read.executeQuery()) {
                                present=old.next();
                                if(present)for(int i=0;i<values.length;i++)if(!Objects.equals(canonical(values[i]),canonical(value(old.getObject(i+1)))))
                                    throw new IllegalStateException("迁移冲突，已保留目标数据，表="+table+"，列="+columns.get(i));
                            }
                            if(present)unchanged++;else{for(int i=0;i<values.length;i++)write.setObject(i+1,values[i]);write.executeUpdate();inserted++;}
                            rows++;
                        }}
                    }
                    to.commit();long targetRows;
                    try(var rs=to.createStatement().executeQuery("SELECT COUNT(*) FROM "+table)){rs.next();targetRows=rs.getLong(1);}
                    reports.add(new TableReport(table,rows,inserted,unchanged,targetRows,HexFormat.of().formatHex(digest.digest())));
                    System.err.println("迁移表完成："+table+"，源记录="+rows+"，新增="+inserted+"，相同跳过="+unchanged);
                }catch(Exception e){to.rollback();throw e;}
            }
        }if(reports.isEmpty())throw new IllegalStateException("未发现可迁移的源表");return List.copyOf(reports);
    }
    static boolean exists(Connection c,String table) throws SQLException {try(var r=c.getMetaData().getTables(null,"PUBLIC",table.toUpperCase(Locale.ROOT),new String[]{"TABLE","BASE TABLE"})){return r.next();}}
    static Object value(Object v) throws SQLException {
        if(v instanceof Clob c)return c.getSubString(1,Math.toIntExact(c.length()));
        if(v instanceof Blob b)return b.getBytes(1,Math.toIntExact(b.length()));return v;
    }
    static Object canonical(Object v) {
        if(v instanceof byte[] b)return Base64.getEncoder().encodeToString(b);
        if(v instanceof Boolean b)return b?"1":"0";
        if(v instanceof Number n)return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
        if(v instanceof Timestamp t)return t.toLocalDateTime().toString();return v;
    }
}
