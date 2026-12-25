package com.skincarecopilot.ingredient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.product.ProductIngredientStore;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.UserMessage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class IngredientService {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    com.skincarecopilot.context.ContextPolicy contextPolicy=com.skincarecopilot.context.ContextPolicy.defaults();
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    com.skincarecopilot.context.ContextOptimizationPolicy optimizationPolicy=com.skincarecopilot.context.ContextOptimizationPolicy.defaults();
    private final ProfileService profiles;
    private final ProductAnalysisPlanner planner;
    private final ProductEvidenceSelector evidenceSelector;
    private final ProductAnswerValidator answerValidator;
    private final CreatorArticleService creatorArticles;
    private final ProductIngredientStore productStore;
    private final IngredientEvidenceService evidenceService;
    private final ObjectMapper json;
    private final String apiKey, baseUrl, modelName;
    private volatile OpenAiChatModel sharedModel;

    public IngredientService(ProfileService profiles, ProductAnalysisPlanner planner,
            ProductEvidenceSelector evidenceSelector, ProductAnswerValidator answerValidator,
            CreatorArticleService creatorArticles, ProductIngredientStore productStore,
            IngredientEvidenceService evidenceService, ObjectMapper json,
            @Value("${SKINCARE_LLM_API_KEY:}") String apiKey,
            @Value("${SKINCARE_LLM_BASE_URL:https://api.deepseek.com}") String baseUrl,
            @Value("${SKINCARE_LLM_MODEL:deepseek-flash}") String modelName) {
        this.profiles = profiles;
        this.planner = planner;
        this.evidenceSelector = evidenceSelector;
        this.answerValidator = answerValidator;
        this.creatorArticles = creatorArticles;
        this.productStore = productStore;
        this.evidenceService = evidenceService;
        this.json = json;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.modelName = modelName;
    }

    public List<String> matchListedAllergies(String userId, List<String> names, List<String> supplied, boolean confirmed) {
        var allergens = new java.util.HashSet<>(confirmedForRequest(supplied, confirmed));
        profiles.find(userId).ifPresent(profile -> allergens.addAll(profile.allergens()));
        var normalized = allergens.stream().map(IngredientNames::canonical).collect(java.util.stream.Collectors.toSet());
        return names.stream().filter(name -> normalized.contains(IngredientNames.canonical(name))).distinct().toList();
    }

    private static List<String> confirmedForRequest(List<String> supplied, boolean accepted) {
        List<String> confirmed = supplied == null ? List.of()
                : supplied;
        if (!confirmed.isEmpty() && !accepted)
            throw new IllegalArgumentException("请明确确认所填的是已确认过敏成分；怀疑项不能用于强制匹配");
        if (confirmed.size() > 20 || confirmed.stream().anyMatch(s -> s == null || s.isBlank() || s.length() > 80))
            throw new IllegalArgumentException("已确认过敏成分最多 20 项，每项 1～80 字符");
        return confirmed;
    }

    public static final class Work {
        public final com.skincarecopilot.workflow.CallMetrics metrics = new com.skincarecopilot.workflow.CallMetrics();
        public String traceId = java.util.UUID.randomUUID().toString();
        final IngredientRequest request;
        List<IngredientResponse.Product> products;
        String skinType;
        List<String> confirmed;
        List<IngredientResponse.Alert> alerts;
        ProductAnalysisPlanner.Plan plan;
        ProductEvidenceSelector.Evidence selected;
        IngredientEvidenceService.Assessment assessment;
        Map<String, IngredientResponse.Source> sources;
        StringBuilder evidence;
        List<String> limits;
        List<CreatorArticleService.Article> readingSuggestions;
        String prompt;
        String raw;
        String answer;
        String problem;
        IngredientResponse result;
        Work(IngredientRequest request) { this.request = request; }
        public boolean invalidOutput() { return problem != null; }
        public IngredientResponse result() { return result; }
    }

    public Work work(IngredientRequest request) { return new Work(request); }

    public IngredientResponse analyze(IngredientRequest request) {
        Work w = work(request);
        var graph = com.skincarecopilot.workflow.DagGraph.<Work>builder();
        defineNodes(graph, java.util.function.Function.identity());
        new com.skincarecopilot.workflow.DagExecutor().execute(graph.build("ingredient.prepare"), w, w.traceId);
        return w.result;
    }

    public <C> void defineNodes(com.skincarecopilot.workflow.DagGraph.Builder<C> graph,
                               java.util.function.Function<C, Work> work) {
        graph.node("ingredient.prepare", c -> prepare(work.apply(c)))
            .node("ingredient.match", c -> match(work.apply(c)))
            .node("ingredient.retrieve", c -> retrieve(work.apply(c)))
            .node("ingredient.generate", c -> generate(work.apply(c)))
            .node("ingredient.validate", c -> validate(work.apply(c)))
            .node("ingredient.correct", c -> correct(work.apply(c)))
            .node("ingredient.revalidate", c -> validate(work.apply(c)))
            .node("ingredient.finish", c -> finish(work.apply(c)));
        graph.edge("ingredient.prepare", "ingredient.match").edge("ingredient.match", "ingredient.retrieve")
            .when("ingredient.retrieve", "ingredient.generate", c -> canGenerate(work.apply(c)))
            .when("ingredient.retrieve", "ingredient.finish", c -> !canGenerate(work.apply(c)))
            .edge("ingredient.generate", "ingredient.validate")
            .when("ingredient.validate", "ingredient.correct", c -> work.apply(c).problem != null)
            .when("ingredient.validate", "ingredient.finish", c -> work.apply(c).problem == null)
            .edge("ingredient.correct", "ingredient.revalidate")
            .edge("ingredient.revalidate", "ingredient.finish")
            .onFailure("ingredient.generate", "ingredient.finish")
            .onFailure("ingredient.correct", "ingredient.finish");
    }

    public void prepare(Work w) {
        IngredientRequest request = w.request;
        if (request == null) throw new IllegalArgumentException("请求不能为空");
        ProfileService.validateUserId(request.userId());
        if (request.first() == null) throw new IllegalArgumentException("至少填写一款产品");
        if (request.question() == null || request.question().isBlank() || request.question().length() > 500)
            throw new IllegalArgumentException("问题需为 1～500 字符");
        if (request.concern() != null && request.concern().length() > 200)
            throw new IllegalArgumentException("关注问题不能超过 200 字符");
        if (request.bodyArea() != null && !List.of("面部", "身体", "其他", "未说明").contains(request.bodyArea()))
            throw new IllegalArgumentException("使用部位必须从预设选项中选择");
        if (request.currentState() != null && !List.of("稳定", "正在泛红或不适", "不确定").contains(request.currentState()))
            throw new IllegalArgumentException("当前状态必须从预设选项中选择");
        w.products = new ArrayList<IngredientResponse.Product>();
        w.products.add(parseProduct(request.first()));
        if (request.second() != null) w.products.add(parseProduct(request.second()));

        w.skinType = profiles.find(request.userId()).map(p -> p.skinType()).orElse("");
        if (request.skinType() != null && !request.skinType().isBlank()) w.skinType = request.skinType().strip();
        if (w.skinType.length() > 80) throw new IllegalArgumentException("肤质不能超过 80 字符");
        var confirmed = new java.util.LinkedHashSet<>(confirmedForRequest(request.confirmedIngredientAllergies(), request.allergiesConfirmed()));
        profiles.find(request.userId()).ifPresent(profile -> confirmed.addAll(profile.allergens()));
        w.confirmed = List.copyOf(confirmed);
    }

    public void match(Work w) {
        // 强制匹配在模型调用之前完成，使用小型别名表；未知名称仅允许字面完全一致。
        w.alerts = new ArrayList<IngredientResponse.Alert>();
        for (var product : w.products) for (var ingredient : product.ingredients()) for (String allergen : w.confirmed) {
            if (ingredient.normalized().equals(IngredientNames.canonical(allergen)))
                w.alerts.add(new IngredientResponse.Alert(product.name(), allergen,
                        ingredient.raw(), ingredient.position()));
        }
    }

    public void retrieve(Work w) {
        IngredientRequest request = w.request;
        w.plan = planner.plan(request, w.products);
        w.selected = evidenceSelector.select(w.plan, request, w.products);
        w.assessment = evidenceService.assess(w.products, w.alerts, w.plan, w.selected.entries().size());

        // 检索候选经过问题、成分和适用范围过滤后，才进入模型上下文。
        w.sources = new LinkedHashMap<>();
        w.evidence = new StringBuilder();
        for (var entry : w.selected.entries()) {
            w.sources.putIfAbsent(entry.id(), new IngredientResponse.Source(entry.publisher(), entry.title(), entry.url(),
                    entry.section(), entry.verifiedOn()));
            w.evidence.append("[来源 ").append(entry.id()).append(" · ").append(entry.publisher())
                    .append("] ").append(entry.text()).append('\n');
        }
        w.limits = List.of("成分表不提供准确浓度、配方工艺或实际使用效果；排序不能证明成分无效。",
                "成分表及一般刺激资料不能诊断个人过敏；未知名称和别名库外的同义词可能无法匹配。",
                "肤质、部位与状态是用户描述，不等同于医学诊断；没有对应资料时不判断面部或身体一定适用。",
                "当前知识库很小；没有对应资料的成分功效应说明资料不足。");
        w.readingSuggestions = creatorArticles.related(request.question() + " "
                + (request.concern() == null ? "" : request.concern()));
        w.prompt = "你是认真、会讲人话的护肤成分讲解员。先用一两句直接回答用户，再自然地解释为什么，最后说仍不知道什么。不要堆砌小标题、机械罗列或说教。"
                + "先依据真实成分名称和顺序回答；有直接相关的片段才引用。Book 条目来自有章节定位的书籍，只用于解释一般概念，不等同于最新临床指南。不要介绍检索失败、无关文章或内部字段名。"
                + "绝不推断准确浓度、疗效或个人致敏原因；没有证据就明确不知道。"
                + "用户填写的‘脂皮’等词不是已核实诊断；不可仅凭脂肪醇、甘油三酯或霜体判断马拉色菌风险，"
                + "不可直接下结论说面部不能用、身体适合用。部位和状态只能作为讨论条件。"
                + "用到专业资料时在对应句末标来源 ID，页面会在下方展示来源。没有资料支持的功效不能编造。"
                + "只输出 JSON 对象，字段 answer 为中文自然语言字符串，不要 Markdown 代码围栏。"
                + "Java 决策决定是否追问或暂停尝试；你只能解释已知信息，不得覆盖该决策。"
                + "不要自己提出追问，Java 会在回答末尾附上最关键的问题。"
                + "不可自行增删过敏提示，Java 会另行显示。\n问题：" + request.question()
                + "\n肤质（用户输入优先，否则已确认画像）：" + w.skinType
                + "\n使用部位：" + w.plan.bodyArea() + "；当前状态：" + w.plan.currentState()
                + "；自述敏感：" + w.plan.sensitive()
                + "\n关注问题：" + request.concern() + "\n产品成分与顺序：" + write(w.products)
                + "\n已确认过敏成分命中：" + write(w.alerts)
                + "\nJava 分层判断（UNKNOWN 表示不能判定个人适用）：" + write(w.assessment)
                + "\n相关证据片段：" + w.evidence
                + "\n固定局限：" + write(w.limits);
    }

    public boolean canGenerate(Work w) { return !apiKey.isBlank() && w.alerts.isEmpty(); }

    private OpenAiChatModel model() {
        if (sharedModel == null) synchronized (this) {
            if (sharedModel == null) sharedModel = OpenAiChatModel.builder().apiKey(apiKey).baseUrl(baseUrl).modelName(modelName)
                    .timeout(java.time.Duration.ofSeconds(25)).maxRetries(0).responseFormat("json_object")
                    .listeners(com.skincarecopilot.workflow.RequestModelMetrics.LISTENER).build();
        }
        return sharedModel;
    }

    public void generate(Work w) {
        w.raw = com.skincarecopilot.workflow.RequestModelMetrics.within(w.metrics,
                () -> AiServices.create(Analyzer.class, com.skincarecopilot.context.ContextGuard.wrap(model(),contextPolicy,optimizationPolicy)).answer(w.prompt));
    }

    public void validate(Work w) {
        w.answer = null;
        w.problem = null;
        try {
            var node = json.readTree(w.raw);
            String answer = node.path("answer").asText("").strip();
            if (!node.isObject() || !answerValidator.valid(answer, w.sources.keySet()))
                w.problem = "模型未返回有效分析或引用了未提供的来源";
            else w.answer = answer;
        } catch (Exception exception) { w.problem = "输出必须为包含有效 answer 的 JSON 对象"; }
        org.slf4j.LoggerFactory.getLogger(IngredientService.class).info("dag validation traceId={} valid={} reason={}",
                w.traceId, w.problem == null, w.problem == null ? "NONE" : w.problem);
    }

    public void correct(Work w) {
        w.metrics.corrected();
        w.prompt += "\nJava 校验未通过：" + w.problem + "。请修正本次输出。";
        generate(w);
    }

    public void finish(Work w) {
        IngredientRequest request = w.request;
        if (w.answer == null && !w.alerts.isEmpty()) {
            w.answer = "这款产品的成分表与本次已确认过敏成分发生名称匹配，"
                    + "因此不能把它当作经过校验的可用选择。即使另一款没有命中，"
                    + "也不代表它对你一定安全；仅凭成分表无法确定个人反应、"
                    + "保湿效果或面部与身体的适用性。";
        }
        if (w.answer == null) {
            w.answer = (w.sources.isEmpty() ? "当前已核实资料不足" : "当前模型不可用")
                    + "，暂时无法可靠回答“" + request.question().strip()
                    + "”。以下仅展示成分表的字面解析与已确认成分匹配；不能由此判断保湿效果、"
                    + "适用性或个人致敏原因。请核对成分表并稍后重试解读。";
        }
        // 不可信模型文本不能覆盖确定性结果；强制警示由业务代码加到回答顶部。
        if (!w.alerts.isEmpty()) {
            StringBuilder warning = new StringBuilder("已确认过敏成分命中：");
            for (var a : w.alerts) warning.append(a.product()).append("第 ").append(a.position())
                    .append(" 项 ").append(a.matchedIngredient()).append("（对应已确认：")
                    .append(a.confirmedName()).append("）；");
            w.answer = warning + "请避免把这款产品视为适合自己，向专业人员核实。\n\n" + w.answer;
        }
        if (w.assessment.decision().equals("PAUSE_DURING_DISCOMFORT")) {
            w.answer = "你提到现在正在泛红或不适，先不要仅凭成分表决定马上尝试这款新产品。"
                    + "目前无法判断不适的原因。\n\n" + w.answer;
        }
        if (w.assessment.decision().equals("EVIDENCE_GAP")) {
            w.answer = "目前没有检索到足以判断个人适用性的相关专业资料；以下只能解释成分表，"
                    + "不能给这款产品下适合或不适合你的结论。\n\n" + w.answer;
        }
        if (w.assessment.decision().equals("ASK_CURRENT_STATE")) {
            w.answer += "\n\n想进一步结合你的情况，先确认：" + w.assessment.nextQuestion();
        } else if (w.assessment.decision().equals("PAUSE_DURING_DISCOMFORT")) {
            w.answer += "\n\n" + w.assessment.nextQuestion();
        }
        String finalAnswer = w.answer;
        // 只展示模型实际引用的命中来源，避免无关检索结果冒充回答依据。
        var citedSources = w.sources.entrySet().stream()
                .filter(entry -> finalAnswer.contains(entry.getKey()))
                .map(Map.Entry::getValue).toList();
        w.result = new IngredientResponse(w.answer, List.copyOf(w.products), List.copyOf(w.alerts),
                citedSources, w.readingSuggestions, w.limits, w.assessment);
        if (request.productIngredientsConfirmed()) {
            productStore.saveUserConfirmed(request.userId(), request.first().name(), request.first().ingredients());
            if (request.second() != null) productStore.saveUserConfirmed(request.userId(),
                    request.second().name(), request.second().ingredients());
        }
    }

    private IngredientResponse.Product parseProduct(IngredientRequest.Product product) {
        if (product.name() == null || product.name().isBlank() || product.name().length() > 120)
            throw new IllegalArgumentException("产品名需为 1～120 字符");
        return new IngredientResponse.Product(product.name().strip(),
                IngredientNames.parse(product.name(), product.ingredients()));
    }

    private String write(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    interface Analyzer { String answer(@UserMessage String prompt); }
}
