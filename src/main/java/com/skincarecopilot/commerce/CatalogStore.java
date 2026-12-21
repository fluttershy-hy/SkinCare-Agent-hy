package com.skincarecopilot.commerce;

import com.skincarecopilot.recommendation.Recommendation;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class CatalogStore {
    public record Product(String id, String code, String name, String brands, String categories,
            String category, String quantity, String specificationKey, String ingredientsRaw,
            String sourceUrl, String sourceUpdatedAt, String importedAt, String countries,
            String version, String quality, String snapshot) { }
    private final JdbcTemplate jdbc;
    public CatalogStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public int count() { return jdbc.queryForObject("SELECT COUNT(*) FROM catalog_product", Integer.class); }
    public Optional<Product> find(String id) { return query("WHERE product_id=?", id).stream().findFirst(); }
    private List<Product> query(String tail, Object... values) {
        return jdbc.query("SELECT * FROM catalog_product " + tail, (r,n) -> new Product(
                r.getString("product_id"), r.getString("source_code"), r.getString("product_name"), r.getString("brands"),
                r.getString("categories"), r.getString("derived_category"), r.getString("quantity"), r.getString("specification_key"),
                r.getString("ingredients_raw"), r.getString("source_url"), r.getString("source_updated_at"), r.getString("imported_at"),
                r.getString("countries_raw"), r.getString("formula_version"), r.getString("quality"), r.getString("snapshot")), values);
    }
    public List<Product> search(String query, String category, int limit) {
        int bounded = Math.max(1, Math.min(limit, 10));
        if (query != null && (query.startsWith("obf:") || query.matches("[0-9]{8,14}")))
            return find(query.startsWith("obf:") ? query : "obf:" + query).map(List::of).orElse(List.of());
        String filter = category == null || category.equals("保湿产品") ? "" : " AND derived_category=?";
        var args = new ArrayList<Object>();
        // 目录可保留社区原始记录；推荐入口排除药品及明显不是同一使用部位的资料。
        String sql = "WHERE NOT REGEXP_LIKE(LOWER(product_name), 'tolnaftate|antifungal|hydrocortisone|medicated|antibiotic')" + filter;
        if ("面霜".equals(category))
            sql += " AND NOT REGEXP_LIKE(LOWER(CONCAT(product_name, ' ', categories)), 'eye[ -]?cream|body[ -]?cream|body[ -]?lotion|hand[ -]?cream|foot[ -]?cream')";
        if (!filter.isEmpty()) args.add(category);
        // 自由查询按产品名/品牌查询，通用保湿目标使用类别筛选，避免把中文当作英文目录全文关键词。
        if (query != null && !query.isBlank() && !query.matches(".*(?:保湿|补水|面霜|精华|乳液|产品|基础|推荐).*")) {
            sql += " AND (LOWER(product_name) LIKE ? OR LOWER(brands) LIKE ?)";
            String pattern = "%" + query.toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
            args.add(pattern); args.add(pattern);
        }
        sql += " ORDER BY CASE WHEN LOWER(ingredients_raw) LIKE '%parfum%' OR LOWER(ingredients_raw) LIKE '%fragrance%' THEN 1 ELSE 0 END,product_id LIMIT " + bounded;
        return query(sql, args.toArray());
    }
    public Recommendation.Candidate candidate(Product p) {
        List<String> ingredients = jdbc.query("SELECT raw_name FROM catalog_ingredient WHERE product_id=? AND position>0 ORDER BY position",
                (r,n) -> r.getString(1), p.id());
        return new Recommendation.Candidate(p.id(), p.name(), p.quantity(), p.category(), null, p.version(),
                p.sourceUrl(), java.time.Instant.now().toString(), ingredients, Recommendation.Status.UNKNOWN, "OBF_LOCAL",
                "OBF 社区资料；完整成分与配方版本未经核实；快照 " + p.snapshot(), null, null, false);
    }
}
