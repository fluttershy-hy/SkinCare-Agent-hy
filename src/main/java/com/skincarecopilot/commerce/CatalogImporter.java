package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.ingredient.IngredientNames;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import org.apache.commons.csv.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;

@Service
public class CatalogImporter {
    public static final String SOURCE = "https://static.openbeautyfacts.org/data/en.openbeautyfacts.org.products.csv.gz";
    public static final String LICENSE = "Open Beauty Facts / ODbL 1.0; contents DbCL 1.0";
    private static final Pattern EXCLUDE = Pattern.compile("hair|shampoo|makeup|make-up|perfume|tooth|oral|nail|deodorant|shower|soap|shaving");
    private static final Pattern CARE = Pattern.compile("facial|skin-care|skincare|face|body-cream|body-lotion|hand-cream|hand-care|sunscreen|sun-care|suncare|sun-protection|cleansers|moisturi|serum|lip-balm");
    public record Report(String snapshot, int limit, int read, int duplicate, int invalidId, int missingName,
            int missingIngredients, int unrelatedCategory, int malformedRows, int parseExceptions, int eligibleBeyondLimit, int selected, int totalInDatabase) { }
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public CatalogImporter(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }
    public Report load(Path file, int limit) throws Exception {
        if (limit < 1 || limit > 5000) throw new IllegalArgumentException("导入上限为 1–5000");
        String snapshot = sha(file);
        int read=0, duplicates=0, invalid=0, missingName=0, missingIngredients=0, unrelated=0, malformed=0, errors=0, beyond=0, selected=0;
        Set<String> seen = new HashSet<>();
        var tx = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
        try (var bytes = Files.newInputStream(file);
             var gzip = new GZIPInputStream(bytes);
             var reader = new InputStreamReader(gzip, StandardCharsets.UTF_8);
             var csv = CSVFormat.TDF.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).get().parse(reader)) {
            for (String required : List.of("code", "product_name", "ingredients_text", "categories_tags", "brands_en", "quantity", "last_modified_datetime"))
                if (!csv.getHeaderMap().containsKey(required)) throw new IllegalArgumentException("官方导出缺少字段 " + required);
            for (CSVRecord row : csv) {
                read++;
                if (row.size() <= csv.getHeaderMap().get("ingredients_text")) { malformed++; continue; }
                String code = row.get("code").strip();
                if (!code.matches("[0-9]{8,14}")) { invalid++; continue; }
                if (!seen.add(code)) { duplicates++; continue; }
                String name = row.get("product_name").strip();
                if (name.isBlank()) { missingName++; continue; }
                String ingredients = row.get("ingredients_text").strip();
                if (ingredients.isBlank()) { missingIngredients++; continue; }
                String categories = row.get("categories_tags").toLowerCase(Locale.ROOT).replace(' ', '-');
                if (EXCLUDE.matcher(categories).find() || !CARE.matcher(categories).find()) { unrelated++; continue; }
                if (selected >= limit) { beyond++; continue; }
                List<IngredientNames.Parsed> parsed;
                try { parsed = IngredientNames.parse(name, ingredients); }
                catch (IllegalArgumentException exception) { parsed = List.of(); errors++; }
                final List<IngredientNames.Parsed> parts = parsed;
                String id = "obf:" + code;
                String quantity = row.get("quantity");
                String spec = digest(code + "|" + quantity);
                String category = deriveCategory(categories, name);
                String raw = json.writeValueAsString(row.toMap());
                tx.executeWithoutResult(status -> {
                    com.skincarecopilot.storage.SqlUpsert.write(jdbc,"catalog_product",List.of("product_id","source_code","product_name","brands","categories","derived_category","quantity","specification_key","ingredients_raw","source_url","source_updated_at","imported_at","countries_raw","formula_version","quality","snapshot","raw_fields"),List.of("product_id"),
                            id, code, name, row.get("brands_en"), row.get("categories_tags"), category, quantity, spec, ingredients,
                            "https://world.openbeautyfacts.org/product/" + code, row.get("last_modified_datetime"), Instant.now().toString(),
                            row.isMapped("countries_tags") ? row.get("countries_tags") : "", null,
                            parts.isEmpty() ? "PARSE_UNKNOWN" : "COMMUNITY_UNVERIFIED", snapshot, raw);
                    jdbc.update("DELETE FROM catalog_ingredient WHERE product_id=?", id);
                    if (parts.isEmpty()) jdbc.update("INSERT INTO catalog_ingredient VALUES (?,?,?,?,?)", id, 0, ingredients, null, "UNPARSED");
                    for (var part : parts) jdbc.update("INSERT INTO catalog_ingredient VALUES (?,?,?,?,?)", id, part.position(), part.raw(), part.normalized(), part.recognized() ? "KNOWN_ALIAS" : "LITERAL_UNKNOWN");
                });
                selected++;
            }
        }
        var report = new Report(snapshot, limit, read, duplicates, invalid, missingName, missingIngredients, unrelated, malformed,
                errors, beyond, selected, jdbc.queryForObject("SELECT COUNT(*) FROM catalog_product", Integer.class));
        com.skincarecopilot.storage.SqlUpsert.write(jdbc,"catalog_import",List.of("import_id","snapshot","source_url","license","created_at","report_json"),List.of("import_id"), snapshot + "-" + limit, snapshot, SOURCE, LICENSE, Instant.now().toString(), json.writeValueAsString(report));
        return report;
    }
    static String deriveCategory(String categories, String name) {
        String text = categories + " " + name.toLowerCase(Locale.ROOT);
        if (text.matches(".*(?:serum|精华).*")) return "精华";
        if (text.matches(".*(?:cleanser|cleansing|洁面).*")) return "洁面";
        if (text.matches(".*(?:sunscreen|suncare|sun-protection|spf).*")) return "防晒";
        if (text.matches(".*(?:lotion|乳液).*")) return "乳液";
        if (text.matches(".*(?:cream|creme|crème|面霜).*")) return "面霜";
        return "其他护肤";
    }
    static String digest(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    static String sha(Path file) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(file)) { byte[] buffer = new byte[65536]; int n; while ((n=input.read(buffer))!=-1) digest.update(buffer,0,n); }
        return HexFormat.of().formatHex(digest.digest());
    }
}
