package com.skincarecopilot.chat;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.product.ProductSearchService;
import com.skincarecopilot.product.ProductQuestionDetector;
import com.skincarecopilot.product.ProductIngredientStore;
import com.skincarecopilot.product.OfficialIngredientService;
import com.skincarecopilot.product.OfficialProductCatalog;
import com.skincarecopilot.ingredient.IngredientRequest;
import com.skincarecopilot.ingredient.IngredientService;
import com.skincarecopilot.meal.MealPlanService;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatService chatService;
    private final ProductSearchService productSearch;
    private final ProductIngredientStore savedProducts;
    private final IngredientService ingredients;
    private final MealPlanService meals;
    private final OfficialIngredientService officialIngredients;
    private final OfficialProductCatalog officialCatalog;
    private final ConversationStore conversations;
    private final ConcurrentHashMap<ConversationId, Object> conversationLocks = new ConcurrentHashMap<>();

    public ChatController(ChatService chatService, ProductSearchService productSearch,
                          ProductIngredientStore savedProducts, IngredientService ingredients,
                          MealPlanService meals, OfficialIngredientService officialIngredients,
                          OfficialProductCatalog officialCatalog, ConversationStore conversations) {
        this.chatService = chatService;
        this.productSearch = productSearch;
        this.savedProducts = savedProducts;
        this.ingredients = ingredients;
        this.meals = meals;
        this.officialIngredients = officialIngredients;
        this.officialCatalog = officialCatalog;
        this.conversations = conversations;
    }

    @PostMapping
    public ResponseEntity<ChatResponse> chat(@RequestBody ChatRequest request) {
        if (request == null || request.userId() == null || request.sessionId() == null
                || !request.userId().matches("[A-Za-z0-9_-]{1,40}") || !request.sessionId().matches("[A-Za-z0-9_-]{1,64}")) return process(request);
        var id = new ConversationId(request.userId(), request.sessionId());
        synchronized (conversationLocks.computeIfAbsent(id, ignored -> new Object())) {
            // 每次从已提交的进度恢复；失败请求不会把未提交的中间状态带到下一轮。
            chatService.restore(id, conversations.state(id.userId(), id.sessionId()));
            ResponseEntity<ChatResponse> result = process(request);
            if (result.getStatusCode().is2xxSuccessful() && result.getBody() != null)
                conversations.saveChat(id.userId(), id.sessionId(), request.message(), result.getBody(), chatService.snapshot(id), formProduct(request));
            return result;
        }
    }

    @org.springframework.web.bind.annotation.GetMapping("/sessions")
    public List<ConversationStore.Session> sessions(@org.springframework.web.bind.annotation.RequestParam String userId) {
        return conversations.sessions(userId);
    }

    @org.springframework.web.bind.annotation.GetMapping("/history")
    public List<ConversationStore.Turn> history(@org.springframework.web.bind.annotation.RequestParam String userId,
                                                 @org.springframework.web.bind.annotation.RequestParam String sessionId) {
        return conversations.find(userId, sessionId);
    }

    private ResponseEntity<ChatResponse> process(ChatRequest request) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            return ResponseEntity.badRequest().body(new ChatResponse("消息不能为空"));
        }
        if (request.message().length() > 2000) {
            return ResponseEntity.badRequest().body(new ChatResponse("消息不能超过 2000 字符"));
        }
        try {
            ProfileService.validateUserId(request.userId());
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(new ChatResponse(exception.getMessage()));
        }
        if (request.sessionId() == null || !request.sessionId().matches("[A-Za-z0-9_-]{1,64}")) {
            return ResponseEntity.badRequest().body(new ChatResponse("会话 ID 只能由 1～64 位字母、数字、下划线或短横线组成"));
        }
        // 餐食请求先进入结构化草稿与 Java 校验，不交给普通聊天模型自由生成。
        if (UnsupportedMealRequest.matches(request.message())) {
            return ResponseEntity.ok(meals.plan(request.userId(), request.message().strip()));
        }
        if (request.productName() != null && !request.productName().isBlank()) {
            return productAnswer(request, formProduct(request));
        }
        var product = ProductQuestionDetector.reactionProduct(request.message());
        if (product.isPresent()) {
            String productName = product.get();
            if (productName.length() < 6) {
                return ResponseEntity.ok(new ChatResponse("请提供包装上的具体产品全名；仅凭品牌名无法确定配方。"
                        + "成分表也不能单独证明你对哪个成分过敏。", ChatRoute.PRODUCT_SEARCH, List.of()));
            }
            return productAnswer(request, productName);
        }
        var namedProduct = ProductQuestionDetector.exactProductName(request.message());
        if (namedProduct.isPresent()) return productAnswer(request, namedProduct.get());
        boolean followUp = ProductQuestionDetector.isFollowUp(request.message());
        if (followUp || ProductQuestionDetector.requestsLookup(request.message())) {
            // 只从当前账户、当前会话的用户输入解析指代，不把模型推荐的名称当作用户选择。
            if (followUp) {
                var recent = conversations.recentProduct(request.userId(), request.sessionId());
                if (recent.isPresent()) {
                    var productContext = recent.get();
                    String question = ProductQuestionDetector.isRetry(request.message()) ? productContext.question() : request.message();
                    return productAnswer(request, productContext.name(), question);
                }
            }
            return ResponseEntity.ok(new ChatResponse("你想查哪一款？请发包装上的品牌和产品全名，我可以帮你查成分表。",
                    ChatRoute.PRODUCT_SEARCH, List.of()));
        }
        return ResponseEntity.ok(chatService.replyWithSources(
                request.userId(), request.sessionId(), request.message().trim()));
    }

    private String formProduct(ChatRequest request) {
        if (request.productName() == null || request.productName().isBlank()) return null;
        if (ProductQuestionDetector.requestsLookup(request.message()))
            return ProductQuestionDetector.exactProductName(request.message()).orElse(request.productName().strip());
        return request.productName().strip();
    }

    private ResponseEntity<ChatResponse> productAnswer(ChatRequest request, String productName) {
        return productAnswer(request, productName, request.message());
    }

    private ResponseEntity<ChatResponse> productAnswer(ChatRequest request, String productName, String analysisQuestion) {
        if (productName == null || productName.isBlank() || productName.length() > 120
                || productName.chars().anyMatch(Character::isISOControl)) {
            return ResponseEntity.badRequest().body(new ChatResponse("请提供不超过 120 字的具体产品全名"));
        }
        var saved = savedProducts.find(request.userId(), productName);
        if (saved.isPresent() && !ProductQuestionDetector.requestsLookup(request.message())) {
            var product = saved.get();
            var analysis = ingredients.analyze(new IngredientRequest(request.userId(),
                    new IngredientRequest.Product(product.name(), product.ingredients()), null,
                    null, request.concern(), request.confirmedIngredientAllergies(),
                    request.allergiesConfirmed(), analysisQuestion, request.bodyArea(),
                    request.currentState(), request.sensitive()));
            var sources = analysis.sources().stream()
                    .map(s -> new ChatResponse.Source(s.url(), s.publisher(), s.title(), s.section(),
                            s.url(), s.verifiedOn(), "")).toList();
            String savedLabel = "用户确认的包装成分表".equals(product.sourceLabel()) ? "保存的包装成分表" : "保存的网页候选成分表";
            return ResponseEntity.ok(new ChatResponse("根据你此前" + savedLabel + "：\n"
                    + analysis.answer(), ChatRoute.PRODUCT_SEARCH, sources));
        }
        var known = officialCatalog.find(productName);
        if (known.isPresent()) {
            var entry = known.get();
            try {
                var extracted = officialIngredients.extract(entry.identity(), entry.url());
                if (extracted.isPresent()) return officialAnswer(request, extracted.get(), true, analysisQuestion);
            } catch (IOException | InterruptedException exception) {
                if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            }
            return ResponseEntity.ok(new ChatResponse("已找到这款产品的品牌官网来源，但当前页面无法核对完整成分。"
                    + "请稍后重试或粘贴包装成分表；不会用旧配方代替。官网：" + entry.url(),
                    ChatRoute.PRODUCT_SEARCH, List.of()));
        }
        try {
            var result = productSearch.search(productName);
            var identity = new OfficialIngredientService.Identity(productName,
                    request.productMarket(), request.productVersion());
            OfficialIngredientService.OfficialList analysisTable = null;
            for (var page : result.officialPageCandidates()) {
                try {
                    var extracted = officialIngredients.inspect(identity, page.url());
                    if (extracted.isEmpty()) continue;
                    if (extracted.get().analysisTable()) {
                        if (analysisTable == null) analysisTable = extracted.get();
                        continue;
                    }
                    return officialAnswer(request, extracted.get(), false, analysisQuestion);
                } catch (IOException | IllegalArgumentException ignored) {
                    // 页面无法访问或未标注完整成分，继续检查其他候选。
                }
            }
            if (analysisTable != null) {
                var source = new ChatResponse.Source("product-analysis-table", "网页候选", productName,
                        "成分分析表 · 名称列", analysisTable.sourceUrl(), analysisTable.checkedOn(), "");
                String answer = "查到了。“" + productName + "”的网页分析表列了 " + analysisTable.ingredients().size()
                        + " 项成分：\n" + String.join("、", analysisTable.ingredients())
                        + "。\n\n这张表没有标明包装顺序和配方版本，核对手中的包装时可以用它对照名称。";
                var hits = ingredients.matchListedAllergies(request.userId(), analysisTable.ingredients(),
                        request.confirmedIngredientAllergies(), request.allergiesConfirmed());
                if (!hits.isEmpty()) answer = "网页列出的成分中，有与你已确认过敏记录匹配的名称：" + String.join("、", hits) + "。\n\n" + answer;
                return ResponseEntity.ok(new ChatResponse(answer, ChatRoute.PRODUCT_SEARCH, List.of(source)));
            }
            String answer = "你问的是“" + productName + "”。" + result.note();
            var sources = result.officialPageCandidates().stream()
                    .map(page -> new ChatResponse.Source(page.url(), "搜索结果", page.title(),
                            "产品页面", page.url(), "", "")).toList();
            if (!sources.isEmpty()) answer += "\n可以打开下方产品页核对。本次未能从这些页面读出成分表。";
            return ResponseEntity.ok(new ChatResponse(answer, ChatRoute.PRODUCT_SEARCH, sources));
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new ChatResponse("联网查询暂时失败，可以稍后重试或发包装上的成分表。"));
        }
    }

    private ResponseEntity<ChatResponse> officialAnswer(ChatRequest request,
                                                          OfficialIngredientService.OfficialList official,
                                                          boolean catalogVerified, String analysisQuestion) {
        var analysis = ingredients.analyze(new IngredientRequest(request.userId(),
                new IngredientRequest.Product(official.productName(),
                        String.join("、", official.ingredients())), null,
                null, request.concern(), request.confirmedIngredientAllergies(),
                request.allergiesConfirmed(), analysisQuestion, request.bodyArea(),
                request.currentState(), request.sensitive()));
        var sources = new java.util.ArrayList<ChatResponse.Source>();
        String publisher = catalogVerified ? "品牌官网" : "网页候选（来源未核实）";
        sources.add(new ChatResponse.Source("product-page", publisher, official.productName(),
                "市场 " + (official.market() == null ? "未核对" : official.market())
                        + " · SKU/型号 " + (official.version() == null ? "未核对" : official.version()),
                official.sourceUrl(), official.checkedOn(), "页面标注的全成分区域"));
        analysis.sources().forEach(s -> sources.add(new ChatResponse.Source(s.url(), s.publisher(),
                s.title(), s.section(), s.url(), s.verifiedOn(), "")));
        return ResponseEntity.ok(new ChatResponse(analysis.answer()
                + "\n\n核对说明：本次参考了网页候选中的 " + official.ingredients().size()
                + " 项成分（查阅于 " + official.checkedOn()
                + "）；请以手中包装为准，SKU 不代表配方修订版本。",
                ChatRoute.PRODUCT_SEARCH, List.copyOf(sources), List.of(),
                new ChatResponse.ProductCandidate(official.productName(), official.ingredients(), official.sourceUrl(), official.market(), official.version())));
    }

    @ExceptionHandler(ModelNotConfiguredException.class)
    public ResponseEntity<ChatResponse> missingKey(ModelNotConfiguredException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ChatResponse(exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ChatResponse> invalidProductInput(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ChatResponse(exception.getMessage()));
    }
}
