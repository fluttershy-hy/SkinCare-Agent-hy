package com.skincarecopilot.recommendation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.product.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static com.skincarecopilot.recommendation.Recommendation.*;

@Service
public class DefaultRecommendationSource implements RecommendationCandidateSource {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.skincarecopilot.commerce.CatalogStore localCatalog;
    private final ProductIngredientStore saved;
    private final OfficialProductCatalog catalog;
    private final ProductSearchService search;
    private final ObjectMapper json;
    private final boolean beautyFacts;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build();

    public DefaultRecommendationSource(ProductIngredientStore saved, OfficialProductCatalog catalog,
            ProductSearchService search, ObjectMapper json,
            @Value("${SKINCARE_RECOMMEND_OBF_ENABLED:true}") boolean beautyFacts) {
        this.saved = saved; this.catalog = catalog; this.search = search; this.json = json; this.beautyFacts = beautyFacts;
    }

    @Override public List<Candidate> find(String user, Requirements requirements, RecommendationService.Budget budget) {
        if(localCatalog!=null&&localCatalog.count()>0)
            return localCatalog.search(requirements.productId()==null?requirements.goal():requirements.productId(),requirements.category(),budget.maxCandidates)
                    .stream().map(localCatalog::candidate).toList();
        var result = new LinkedHashMap<String, Candidate>();
        for (var item : saved.list(user)) {
            if (!matchesCategory(item.name(), requirements.category())) continue;
            boolean label = "用户确认的包装成分表".equals(item.sourceLabel());
            var list = com.skincarecopilot.ingredient.IngredientNames.parse(item.name(), item.ingredients()).stream()
                    .map(com.skincarecopilot.ingredient.IngredientNames.Parsed::raw).toList();
            var candidate = new Candidate("saved:" + item.name(), item.name(), null, category(item.name()), null,
                    null, item.sourceUrl(), Instant.now().toString(), list, label ? Status.PASS : Status.UNKNOWN,
                    label ? "USER_LABEL" : "SAVED_WEB", item.sourceLabel(), null, null, false);
            result.put(candidate.id(), candidate);
            if (result.size() >= budget.maxCandidates) break;
        }
        // 已有本用户确认的包装表时直接核验，不重复请求外部接口。
        if (result.values().stream().anyMatch(c -> c.completeness() == Status.PASS)) return List.copyOf(result.values());
        for (var item : catalog.entries()) {
            if (!matchesCategory(item.displayName(), requirements.category())) continue;
            var c = new Candidate("catalog:" + item.sku(), item.displayName(), null, category(item.displayName()),
                    item.market(), null, item.url(), Instant.now().toString(), List.of(), Status.UNKNOWN,
                    "CATALOG", "目录记录的 SKU 不等于配方修订版本", null, null, false);
            if (result.size() < budget.maxCandidates) result.putIfAbsent(c.url(), c);
        }
        if (beautyFacts && result.size() < budget.maxCandidates && budget.search()) {
            try {
                String term = "精华".equals(requirements.category()) ? "serum" : "moisturizer";
                String url = "https://world.openbeautyfacts.org/cgi/search.pl?search_simple=1&action=process&json=1&page_size="
                        + budget.maxCandidates + "&search_terms=" + URLEncoder.encode(term, StandardCharsets.UTF_8);
                var request = HttpRequest.newBuilder(URI.create(url)).timeout(budget.timeout())
                        .header("User-Agent", "SkinCareAgent/0.1 (educational product research)").GET().build();
                var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) throw new java.io.IOException("HTTP " + response.statusCode());
                if (response.body().length() > 2_000_000) throw new java.io.IOException("response too large");
                var root = json.readTree(response.body());
                for (var product : root.path("products")) {
                    if (result.size() >= Math.max(1, budget.maxCandidates - 1)) break;
                    String code = product.path("code").asText("");
                    String name = product.path("product_name").asText("");
                    String ingredients = product.path("ingredients_text").asText("");
                    if (!code.matches("[0-9]{8,14}") || name.isBlank() || name.length() > 160) continue;
                    List<String> names;
                    try {
                        names = ingredients.isBlank() ? List.of() : com.skincarecopilot.ingredient.IngredientNames
                                .parse(name, ingredients).stream().map(com.skincarecopilot.ingredient.IngredientNames.Parsed::raw).toList();
                    } catch (IllegalArgumentException malformed) { names = List.of(); }
                    String page = "https://world.openbeautyfacts.org/product/" + code;
                    var c = new Candidate("obf:" + code, name, product.path("quantity").asText(null), category(name),
                            null, null, page, Instant.now().toString(), names, Status.UNKNOWN, "OPEN_BEAUTY_FACTS",
                            "社区产品记录，成分完整性与市场配方尚未核实", null, null, false);
                    if (result.size() < Math.max(1, budget.maxCandidates - 1)) result.putIfAbsent(page, c);
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); budget.issues.add("Open Beauty Facts 请求中断"); }
            catch (Exception e) { budget.issues.add("Open Beauty Facts 查询失败：" + e.getClass().getSimpleName()); }
        }
        if (result.size() < budget.maxCandidates && budget.search()) {
            try {
                String query = requirements.goal() + " " + requirements.category() + " 产品 全成分 官网";
                var pages = search.discover(query, budget.timeout());
                if (pages.officialPageCandidates().isEmpty()) budget.issues.add(pages.note());
                for (var page : pages.officialPageCandidates()) {
                    if (result.size() >= budget.maxCandidates) break;
                    if (page.title().matches(".*(?:\\d+款|有哪些|排行榜|盘点|推荐清单|选购指南|怎么选|对比评测).*")) continue;
                    String name = page.title().substring(0, Math.min(120, page.title().length()));
                    var c = new Candidate("web:" + page.url(), name, null, category(name), null, null,
                            page.url(), Instant.now().toString(), List.of(), Status.UNKNOWN, "SEARCH_PAGE",
                            "搜索只提供待核验网页，摘要未作为成分表", null, null, false);
                    result.putIfAbsent(page.url(), c);
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); budget.issues.add("搜索中断"); }
            catch (Exception e) { budget.issues.add("搜索失败：" + e.getClass().getSimpleName()); }
        }
        return List.copyOf(result.values());
    }

    public static String category(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.matches(".*(?:洁面|洗面|cleanser|cleansing).*")) return "洁面";
        if (lower.matches(".*(?:精华|serum).*")) return "精华";
        if (lower.matches(".*(?:面霜|cream).*")) return "面霜";
        if (lower.matches(".*(?:乳液|lotion).*")) return "乳液";
        return "未知";
    }
    private static boolean matchesCategory(String name, String wanted) {
        return "保湿产品".equals(wanted) || "未知".equals(category(name)) || wanted.equals(category(name));
    }
}
