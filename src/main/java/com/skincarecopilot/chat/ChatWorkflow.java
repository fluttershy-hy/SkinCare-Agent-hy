package com.skincarecopilot.chat;

import com.skincarecopilot.ingredient.*;
import com.skincarecopilot.meal.MealPlanService;
import com.skincarecopilot.product.*;
import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.workflow.*;
import java.io.IOException;
import java.util.*;
import org.springframework.stereotype.Service;

/** /api/chat 的单轮图。节点只修改本次执行数据，跨轮事实仍由 ChatService 的 Step 管理。 */
@Service
public class ChatWorkflow {
    enum Branch { CHAT, PRODUCT, MEAL, SUPPLEMENT, RECOMMENDATION }
    public static final class Execution implements com.skincarecopilot.workflow.DagDiagnostics {
        com.skincarecopilot.context.ContextWork contextWork;
        final ChatRequest request;
        final String runId = UUID.randomUUID().toString();
        ConversationId id;
        com.skincarecopilot.preference.PreferenceSnapshot preferences=com.skincarecopilot.preference.PreferenceSnapshot.empty();
        Branch branch;
        String productName;
        String analysisQuestion;
        ProductIngredientStore.SavedProduct saved;
        OfficialProductCatalog.Entry catalog;
        ProductSearchService.ProductSearchResult search;
        List<ProductSearchService.ProductPage> pages = List.of();
        OfficialIngredientService.OfficialList formula;
        OfficialIngredientService.OfficialList analysisTable;
        List<String> tableMatches = List.of();
        IngredientService.Work ingredients;
        ChatService.Turn chat;
        com.skincarecopilot.recommendation.RecommendationService.Work recommendation;
        ChatResponse response;
        boolean committed;
        DagExecutor.Result trace;
        Execution(ChatRequest request) { this.request = request; }
        public String workflowVersion() { return "single-turn-dag-v3-collaboration"; }
        public String branch() { return branch == null ? "UNSELECTED" : branch.name(); }
        public com.skincarecopilot.workflow.CallMetrics.Snapshot metrics() {
            if (chat != null) return chat.metrics.snapshot();
            if (ingredients != null) return ingredients.metrics.snapshot();
            if(recommendation!=null&&recommendation.collaborationRun!=null)return recommendation.collaborationRun.metrics.snapshot();
            if (recommendation != null) return new com.skincarecopilot.workflow.CallMetrics.Snapshot(0,
                    recommendation.budget.searches + recommendation.budget.verifications, 0, 0, 0, true);
            return new com.skincarecopilot.workflow.CallMetrics().snapshot();
        }
        public boolean degraded() {
            return trace.traces().stream().anyMatch(t -> t.status() == DagExecutor.Status.FAILED || t.status() == DagExecutor.Status.TIMED_OUT)
                    || chat != null && (chat.problem != null || chat.contextRejected || chat.contextPlan != null && chat.contextPlan.summaryFailed()) || ingredients != null && ingredients.invalidOutput()
                    || recommendation != null && (!recommendation.budget.issues.isEmpty()
                        || recommendation.collaborationRun!=null&&(!recommendation.collaborationRun.issues.isEmpty()
                            || recommendation.collaborationRun.tasks.stream().anyMatch(t->t.status()==com.skincarecopilot.commerce.Collaboration.Status.FAILED)));
        }
        public String runId() { return runId; }
        public ChatResponse response() { return response; }
        public List<DagExecutor.Trace> traces() { return trace.traces(); }
    }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    com.skincarecopilot.preference.PreferenceStore preferenceStore;
    private final ChatService chat;
    private final ProductSearchService search;
    private final ProductIngredientStore products;
    private final OfficialProductCatalog catalog;
    private final OfficialIngredientService extractor;
    private final IngredientService ingredients;
    private final MealPlanService meals;
    private final ConversationStore conversations;
    private final DagGraph<Execution> graph;
    private final ConversationLocks locks;
    private final com.skincarecopilot.recommendation.RecommendationService recommendations;

    public ChatWorkflow(ChatService chat, ProductSearchService search, ProductIngredientStore products,
                        OfficialProductCatalog catalog, OfficialIngredientService extractor,
                        IngredientService ingredients, MealPlanService meals, ConversationStore conversations, ConversationLocks locks,
                        com.skincarecopilot.recommendation.RecommendationService recommendations) {
        this.recommendations = recommendations;
        this.chat = chat;
        this.search = search;
        this.products = products;
        this.catalog = catalog;
        this.extractor = extractor;
        this.ingredients = ingredients;
        this.meals = meals;
        this.conversations = conversations;
        this.locks = locks;
        graph = defineGraph();
    }

    public DagGraph<Execution> graph() { return graph; }

    public Execution execute(ChatRequest request) {
        var execution = new Execution(request);
        var key = request == null ? new ConversationId("invalid", UUID.randomUUID().toString())
                : new ConversationId(request.userId(), request.sessionId());
        return locks.within(key, () -> {
            try {execution.trace = new DagExecutor().execute(graph, execution, execution.runId);}
            catch(RuntimeException failure){
                if(execution.contextWork!=null)execution.contextWork.abort();
                if(execution.id!=null){
                    chat.invalidateSummaryPrefix(execution.id);
                    chat.restore(execution.id,conversations.state(execution.id.userId(),execution.id.sessionId()));
                }
                throw failure;
            }
            var metrics = execution.metrics();
            org.slf4j.LoggerFactory.getLogger(ChatWorkflow.class).info(
                    "dag request traceId={} workflowVersion={} branch={} modelCalls={} toolCalls={} corrections={} inputTokens={} outputTokens={} usageComplete={} degraded={}",
                    execution.runId(), execution.workflowVersion(), execution.branch(), metrics.modelCalls(), metrics.toolCalls(),
                    metrics.corrections(), metrics.inputTokens(), metrics.outputTokens(), metrics.usageComplete(), execution.degraded());
            if (execution.recommendation != null) org.slf4j.LoggerFactory.getLogger(ChatWorkflow.class).info(
                    "recommendation traceId={} revision={} searches={} verifications={} reused={} results={} issues={}",
                    execution.runId, execution.recommendation.requirements.revision(), execution.recommendation.budget.searches,
                    execution.recommendation.budget.verifications, execution.recommendation.reused,
                    execution.recommendation.assessed.stream().map(a -> a.candidate().id() + "=" + a.status()).toList(),
                    execution.recommendation.budget.issues);
            if (!execution.committed) throw new IllegalStateException("Graph did not commit a final response");
            return execution;
        });
    }

    private DagGraph<Execution> defineGraph() {
        var g = DagGraph.<Execution>builder();
        g.node("request.validate", this::validate)
         .node("session.restore", c -> chat.restore(c.id, conversations.state(c.id.userId(), c.id.sessionId())))
         .node("business.route", this::dispatch)
         .node("meal.plan", c -> c.response = meals.plan(c.id.userId(), c.request.message().strip()))
         .node("product.load", this::loadProduct)
         .node("product.search", this::searchProduct)
         .node("product.matchTable", this::matchTable)
         .node("product.prepare", this::prepareIngredients)
         .node("product.supplement", this::supplement)
         .node("response.join", this::join)
         .node("response.fallback", c -> c.response = new ChatResponse("这次检索或生成暂不可用，请稍后重试。"))
         .node("response.save", this::save);
        g.node("recommendation.prepare", this::prepareRecommendation)
         .node("recommendation.acquire", c -> recommendations.acquire(c.recommendation))
         .node("recommendation.verify", c -> recommendations.verify(c.recommendation))
         .node("recommendation.check", c -> recommendations.check(c.recommendation))
         .node("recommendation.quote", c -> recommendations.quote(c.recommendation))
         .node("recommendation.rank", c -> recommendations.rank(c.recommendation))
         .node("recommendation.generate", c -> {recommendations.summarize(c.recommendation);recommendations.render(c.recommendation);})
         .node("recommendation.validate", c -> recommendations.validate(c.recommendation));
        g.when("business.route", "recommendation.prepare", c -> c.branch == Branch.RECOMMENDATION)
         .when("recommendation.prepare", "recommendation.acquire", c -> c.recommendation.questionField == null)
         .when("recommendation.prepare", "recommendation.generate", c -> c.recommendation.questionField != null)
         .edge("recommendation.acquire", "recommendation.verify")
         .edge("recommendation.verify", "recommendation.check")
         .edge("recommendation.check", "recommendation.quote")
         .edge("recommendation.quote", "recommendation.rank")
         .edge("recommendation.rank", "recommendation.generate")
         .edge("recommendation.generate", "recommendation.validate")
         .edge("recommendation.validate", "response.join");
        for (String node : List.of("recommendation.acquire", "recommendation.verify", "recommendation.rank", "recommendation.quote", "recommendation.generate", "recommendation.validate"))
            g.onFailure(node, "response.fallback");
        chat.defineChatNodes(g, c -> c.chat);
        ingredients.defineNodes(g, c -> c.ingredients);
        for (int i = 0; i < 5; i++) {
            int index = i;
            g.node("product.verify" + i, c -> verifyPage(c, index), java.time.Duration.ofSeconds(20));
        }
        g.edge("request.validate", "session.restore").edge("session.restore", "business.route")
         .when("business.route", "chat.facts", c -> c.branch == Branch.CHAT)
         .when("business.route", "meal.plan", c -> c.branch == Branch.MEAL)
         .when("business.route", "product.load", c -> c.branch == Branch.PRODUCT)
         .when("business.route", "product.supplement", c -> c.branch == Branch.SUPPLEMENT)
         .when("product.load", "product.search", c -> c.saved == null && c.pages.isEmpty())
         .when("product.load", "product.verify0", c -> c.saved == null && !c.pages.isEmpty())
         .when("product.load", "product.prepare", c -> c.saved != null)
         .when("product.search", "product.verify0", c -> !c.pages.isEmpty())
         .when("product.search", "product.supplement", c -> c.pages.isEmpty())
         .onFailure("product.search", "product.supplement");
        for (int i = 0; i < 5; i++) {
            String node = "product.verify" + i;
            int nextIndex = i + 1;
            g.when(node, "product.prepare", c -> c.formula != null);
            if (i < 4) {
                String next = "product.verify" + nextIndex;
                g.when(node, next, c -> c.formula == null && nextIndex < c.pages.size())
                 .onFailure(node, next, c -> nextIndex < c.pages.size());
            }
            g.when(node, "product.matchTable", c -> c.formula == null && nextIndex >= c.pages.size())
             .onFailure(node, "product.matchTable", c -> nextIndex >= c.pages.size());
        }
        g.when("product.matchTable", "product.supplement", c -> c.analysisTable == null)
         .when("product.matchTable", "response.join", c -> c.analysisTable != null)
         .edge("product.prepare", "ingredient.prepare")
         .edge("ingredient.finish", "response.join")
         .edge("chat.finish", "response.join")
         .edge("meal.plan", "response.join")
         .edge("product.supplement", "response.join")
         .edge("response.fallback", "response.join")
         .edge("response.join", "response.save");
        for (String node : List.of("chat.retrieve", "chat.generate", "meal.plan",
                "ingredient.retrieve"))
            g.onFailure(node, "response.fallback");
        return g.build("request.validate");
    }

    private void validate(Execution c) {
        ChatRequest r = c.request;
        if (r == null || r.message() == null || r.message().isBlank()) throw new IllegalArgumentException("消息不能为空");
        if (r.message().length() > 2000) throw new IllegalArgumentException("消息不能超过 2000 字符");
        ProfileService.validateUserId(r.userId());
        if (r.sessionId() == null || !r.sessionId().matches("[A-Za-z0-9_-]{1,64}"))
            throw new IllegalArgumentException("会话 ID 只能由 1～64 位字母、数字、下划线或短横线组成");
        c.id = new ConversationId(r.userId(), r.sessionId());
        if(preferenceStore!=null)c.preferences=preferenceStore.snapshot(r.userId());
    }

    private void dispatch(Execution c) {
        var r = c.request;
        c.analysisQuestion = r.message();
        if (UnsupportedMealRequest.matches(r.message())) {
            c.branch = Branch.MEAL;
            return;
        }
        var session = chat.snapshot(c.id);
        var progress = session.consultation();
        if (recommendations.handles(r.message(), session.recommendation(), progress == null ? null : progress.pendingField())) {
            c.branch = Branch.RECOMMENDATION;
            return;
        }
        boolean answeringPending = progress != null && (progress.pendingField() != null || progress.awaiting() != null)
                && !ProductQuestionDetector.requestsLookup(r.message())
                && !r.message().matches(".*(?:[？?]|吗|怎么|为什么|帮我).*")
                && (r.productName() == null || r.productName().isBlank());
        if (answeringPending) {
            c.branch = Branch.CHAT;
            c.chat = chat.turn(r.userId(), r.sessionId(), r.message().strip());
            c.chat.traceId = c.runId;
            c.contextWork=new com.skincarecopilot.context.ContextWork(r.userId(),r.sessionId());
            c.chat.contextWork=c.contextWork;
            c.chat.preferences=c.preferences;
            return;
        }
        if (r.productName() != null && !r.productName().isBlank())
            c.productName = ProductQuestionDetector.requestsLookup(r.message())
                    ? ProductQuestionDetector.exactProductName(r.message()).orElse(r.productName().strip()) : r.productName().strip();
        else {
            var reaction = ProductQuestionDetector.reactionProduct(r.message());
            if (reaction.isPresent() && reaction.get().length() < 6) {
                c.branch = Branch.SUPPLEMENT;
                return;
            }
            c.productName = reaction.or(() -> ProductQuestionDetector.exactProductName(r.message())).orElse(null);
        }
        boolean followUp = ProductQuestionDetector.isFollowUp(r.message());
        if (c.productName == null && followUp) {
            var recent = conversations.recentProduct(r.userId(), r.sessionId());
            if (recent.isPresent()) {
                c.productName = recent.get().name();
                if (ProductQuestionDetector.isRetry(r.message())) c.analysisQuestion = recent.get().question();
            }
        }
        if (c.productName != null) c.branch = Branch.PRODUCT;
        else if (followUp || ProductQuestionDetector.requestsLookup(r.message())) c.branch = Branch.SUPPLEMENT;
        else {
            c.branch = Branch.CHAT;
            c.chat = chat.turn(r.userId(), r.sessionId(), r.message().strip());
            c.chat.traceId = c.runId;
            c.contextWork=new com.skincarecopilot.context.ContextWork(r.userId(),r.sessionId());
            c.chat.contextWork=c.contextWork;
            c.chat.preferences=c.preferences;
        }
    }

    private void prepareRecommendation(Execution c) {
        var state = chat.snapshot(c.id);
        c.recommendation = recommendations.prepare(c.request, state.recommendation(),
                state.consultation() == null ? null : state.consultation().pendingField(),
                state.consultation() == null || state.consultation().answers() == null ? null
                        : state.consultation().answers().get("recommendationCurrency"));
        recommendations.startCollaboration(c.recommendation,c.runId);
        c.contextWork=new com.skincarecopilot.context.ContextWork(c.id.userId(),c.id.sessionId());
        if(c.recommendation.collaborationRun!=null)c.recommendation.collaborationRun.contextWork=c.contextWork;
    }

    private void loadProduct(Execution c) {
        if (c.productName.isBlank() || c.productName.length() > 120 || c.productName.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("请提供不超过 120 字的具体产品全名");
        if (!ProductQuestionDetector.requestsLookup(c.request.message()))
            c.saved = products.find(c.id.userId(), c.productName).orElse(null);
        if (c.saved != null) return;
        c.catalog = catalog.find(c.productName).orElse(null);
        if (c.catalog != null) c.pages = List.of(new ProductSearchService.ProductPage(c.productName, c.catalog.url(), ""));
    }

    private void searchProduct(Execution c) throws IOException, InterruptedException {
        c.search = search.search(c.productName);
        c.pages = c.search.officialPageCandidates().stream().limit(5).toList();
    }

    private void verifyPage(Execution c, int index) throws IOException, InterruptedException {
        if (index >= c.pages.size()) return;
        var identity = c.catalog != null ? c.catalog.identity()
                : new OfficialIngredientService.Identity(c.productName, c.request.productMarket(), c.request.productVersion());
        var list = extractor.inspect(identity, c.pages.get(index).url());
        if (list.isEmpty()) return;
        if (list.get().analysisTable()) {
            if (c.analysisTable == null) c.analysisTable = list.get();
        } else c.formula = list.get();
    }

    private void matchTable(Execution c) {
        if (c.analysisTable == null) return;
        var table = c.analysisTable;
        c.tableMatches = ingredients.matchListedAllergies(c.id.userId(), table.ingredients(),
                c.request.confirmedIngredientAllergies(), c.request.allergiesConfirmed());
        String answer = "查到了。“" + c.productName + "”的网页分析表列了 " + table.ingredients().size()
                + " 项成分：\n" + String.join("、", table.ingredients())
                + "。\n\n这张表没有标明包装顺序和配方版本，核对手中的包装时可以用它对照名称。";
        if (!c.tableMatches.isEmpty()) answer = "网页列出的成分中，有与你已确认过敏记录匹配的名称："
                + String.join("、", c.tableMatches) + "。\n\n" + answer;
        c.response = new ChatResponse(answer, ChatRoute.PRODUCT_SEARCH, List.of(new ChatResponse.Source(
                "product-analysis-table", "网页候选", c.productName, "成分分析表 · 名称列", table.sourceUrl(), table.checkedOn(), "")));
    }

    private void prepareIngredients(Execution c) {
        var r = c.request;
        String names = c.saved != null ? c.saved.ingredients() : String.join("、", c.formula.ingredients());
        c.ingredients = ingredients.work(new IngredientRequest(r.userId(),
                new IngredientRequest.Product(c.productName, names), null, null, r.concern(),
                r.confirmedIngredientAllergies(), r.allergiesConfirmed(), c.analysisQuestion,
                r.bodyArea(), r.currentState(), r.sensitive()));
        c.ingredients.traceId = c.runId;
    }

    private void supplement(Execution c) {
        String answer;
        if (c.productName == null) answer = "请提供包装上的具体产品全名，我可以帮你查成分表。";
        else answer = "你问的是“" + c.productName + "”。"
                + (c.search == null ? "当前未能取得这款产品的成分表。" : c.search.note())
                + "\n可以补充完整产品名、市场版本或包装上的成分表，我再帮你核对。";
        var sources = c.pages.stream().map(page -> new ChatResponse.Source(page.url(), "搜索结果", page.title(),
                "产品页面", page.url(), "", "")).toList();
        c.response = new ChatResponse(answer, ChatRoute.PRODUCT_SEARCH, sources);
    }

    private void join(Execution c) {
        if (c.response != null) return;
        if (c.branch == Branch.RECOMMENDATION) {
            c.response = c.recommendation.response;
            chat.recommendationPresented(c.id, c.recommendation.state(), c.request.message(),
                    c.recommendation.questionField, c.recommendation.questionText);
            return;
        }
        if (c.branch == Branch.CHAT) {
            c.response = c.chat.response;
            return;
        }
        var result = c.ingredients.result();
        var sources = new ArrayList<ChatResponse.Source>();
        result.sources().forEach(s -> sources.add(new ChatResponse.Source(s.url(), s.publisher(), s.title(), s.section(), s.url(), s.verifiedOn(), "")));
        if (c.saved != null) {
            String label = "用户确认的包装成分表".equals(c.saved.sourceLabel()) ? "保存的包装成分表" : "保存的网页候选成分表";
            c.response = new ChatResponse("根据你此前" + label + "：\n" + result.answer(), ChatRoute.PRODUCT_SEARCH, sources);
        } else {
            var list = c.formula;
            sources.add(0, new ChatResponse.Source("product-page", c.catalog == null ? "网页候选（来源未核实）" : "品牌官网",
                    c.productName, "市场 " + list.market() + " · SKU/型号 " + list.version(), list.sourceUrl(), list.checkedOn(), "页面标注的全成分区域"));
            c.response = new ChatResponse(result.answer() + "\n\n核对说明：本次参考了网页候选中的 " + list.ingredients().size()
                    + " 项成分（查阅于 " + list.checkedOn() + "）；请以手中包装为准，SKU 不代表配方修订版本。",
                    ChatRoute.PRODUCT_SEARCH, List.copyOf(sources), List.of(), new ChatResponse.ProductCandidate(
                    c.productName, list.ingredients(), list.sourceUrl(), list.market(), list.version()));
        }
    }

    private void save(Execution c) {
        if (c.committed) throw new IllegalStateException("Response already committed");
        if (c.response == null) throw new IllegalStateException("Graph produced no response");
        var candidate=chat.summaryCandidate(c.chat);
        if(preferenceStore!=null)conversations.saveChatChecked(c.id.userId(),c.id.sessionId(),c.request.message(),c.response,
                chat.snapshot(c.id),c.productName,candidate,c.preferences.revision(),c.contextWork);
        else if(candidate==null)conversations.saveChat(c.id.userId(), c.id.sessionId(), c.request.message(), c.response,
                chat.snapshot(c.id), c.productName);
        else conversations.saveChatWithSummary(c.id.userId(),c.id.sessionId(),c.request.message(),c.response,
                chat.snapshot(c.id),c.productName,candidate);
        c.committed = true;
        if(c.contextWork!=null)c.contextWork.completed();
        try{
            if(c.chat!=null){
                var latest=conversations.recent(c.id.userId(),c.id.sessionId(),1);
                if(!latest.isEmpty()&&latest.get(0).question().equals(c.request.message())
                        &&latest.get(0).response().equals(c.response))chat.prefixCommitted(c.chat,latest.get(0).id());
                else chat.invalidateSummaryPrefix(c.id);
            }else chat.invalidateSummaryPrefix(c.id);
        }catch(RuntimeException optimizationFailure){
            chat.invalidateSummaryPrefix(c.id);
            org.slf4j.LoggerFactory.getLogger(ChatWorkflow.class).warn("context prefix snapshot unavailable after committed response errorType={}",optimizationFailure.getClass().getSimpleName());
        }
    }
}
