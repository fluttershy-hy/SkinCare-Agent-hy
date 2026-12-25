package com.skincarecopilot.recommendation;

import com.skincarecopilot.chat.*;
import com.skincarecopilot.ingredient.IngredientNames;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.product.OfficialIngredientService;
import com.skincarecopilot.profile.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static com.skincarecopilot.recommendation.Recommendation.*;

/** 规则先决定可推荐集合，最终文本只解释已有证据，不允许模型新增候选。 */
@Service
public class RecommendationService {
    public static final class Budget {
        public final int maxCandidates;
        private final int maxSearches;
        private final int maxVerifications;
        private final long deadline;
        public int searches;
        public int verifications;
        public final List<String> issues = new ArrayList<>();
        Budget(int candidates, int searches, int verifications, int seconds) {
            maxCandidates = candidates; maxSearches = searches; maxVerifications = verifications;
            deadline = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        }
        public boolean available() { return !Thread.currentThread().isInterrupted() && System.nanoTime() < deadline; }
        public boolean search() {
            if (!available() || searches >= maxSearches) { issues.add("已达到查询次数或总时间预算"); return false; }
            searches++; return true;
        }
        boolean verify() {
            if (!available() || verifications >= maxVerifications) return false;
            verifications++; return true;
        }
        public Duration timeout() {
            return Duration.ofNanos(Math.max(1, Math.min(Duration.ofSeconds(10).toNanos(), deadline - System.nanoTime())));
        }
    }
    public static final class Work {
        public final String user;
        public final String message;
        public final Budget budget;
        public final State previous;
        public Requirements requirements;
        public Requirements baseRequirements;
        public String effectiveConditionsKey;
        public com.skincarecopilot.preference.PreferenceSnapshot preferences=com.skincarecopilot.preference.PreferenceSnapshot.empty();
        public String questionField;
        public String questionText;
        public List<Candidate> candidates = List.of();
        public List<Assessment> assessed = List.of();
        public List<KnowledgeService.SearchHit> evidence = List.of();
        public boolean reused;
        public ChatResponse response;
        public String traceId = java.util.UUID.randomUUID().toString();
        public com.skincarecopilot.commerce.AgentCollaboration.Run collaborationRun;
        Work(String user, String message, State previous, Budget budget) {
            this.user = user; this.message = message; this.previous = previous; this.budget = budget;
        }
        public State state() {
            if (questionField != null) return new State(baseRequirements==null?requirements:baseRequirements, candidates,
                    previous == null ? null : previous.searchKey(), previous == null ? null : previous.fetchedAt(), List.of(), collaborationRun == null ? null : collaborationRun.report(),preferences.revision(),effectiveConditionsKey);
            return new State(baseRequirements==null?requirements:baseRequirements, candidates, searchKey(requirements), reused && previous != null
                    ? previous.fetchedAt() : Instant.now().toString(), assessed, collaborationRun == null ? null : collaborationRun.report(),preferences.revision(),effectiveConditionsKey);
        }
    }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    com.skincarecopilot.preference.PreferenceStore preferenceStore;
    private final RecommendationCandidateSource source;
    private final OfficialIngredientService extractor;
    private final ProfileService profiles;
    private final KnowledgeService knowledge;
    private final KnowledgeRelevanceFilter relevance;
    private final com.skincarecopilot.commerce.AgentCollaboration collaboration;
    private final com.skincarecopilot.commerce.CatalogStore catalog;
    private final int candidateLimit;
    private final int searchLimit;
    private final int verifyLimit;
    private final int seconds;
    private final int cacheSeconds;

    public RecommendationService(RecommendationCandidateSource source, OfficialIngredientService extractor,
            ProfileService profiles, KnowledgeService knowledge, KnowledgeRelevanceFilter relevance,
            @Value("${SKINCARE_RECOMMEND_MAX_CANDIDATES:5}") int candidateLimit,
            @Value("${SKINCARE_RECOMMEND_MAX_SEARCHES:2}") int searchLimit,
            @Value("${SKINCARE_RECOMMEND_MAX_VERIFICATIONS:3}") int verifyLimit,
            @Value("${SKINCARE_RECOMMEND_BUDGET_SECONDS:30}") int seconds,
            @Value("${SKINCARE_RECOMMEND_CACHE_SECONDS:1800}") int cacheSeconds,
            com.skincarecopilot.commerce.AgentCollaboration collaboration, com.skincarecopilot.commerce.CatalogStore catalog) {
        this.collaboration=collaboration; this.catalog=catalog;
        this.source = source; this.extractor = extractor; this.profiles = profiles;
        this.knowledge = knowledge; this.relevance = relevance;
        this.candidateLimit = bounded(candidateLimit, 1, 10); this.searchLimit = bounded(searchLimit, 0, 3);
        this.verifyLimit = bounded(verifyLimit, 0, 5); this.seconds = bounded(seconds, 1, 45);
        this.cacheSeconds = bounded(cacheSeconds, 1, 86400);
    }
    private static int bounded(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }

    public boolean handles(String message, State previous, String pendingField) {
        if (message.matches(".*(?:是什么|什么意思|有什么区别|的区别|解释一下|什么叫|有什么作用|为什么|怎么理解).*")) return false;
        if (pendingField != null && pendingField.startsWith("recommendation")) return true;
        if (collaboration.enabled() && (message.matches(".*(?:报价|价格|运费|到手|配送|库存|商家).*")
                && (previous != null || message.matches(".*[0-9]{8,14}.*")))) return true;
        if (previous != null && previous.requirements().budget() != null && currency(message.strip()) != null) return true;
        if (message.matches(".*(?:比较|对比|研究|查证).*") && message.matches(".*(?:护肤|保湿|面霜|精华|乳液).*")) return true;
        if (message.matches(".*(?:推荐|找|选|挑).*") && message.matches(".*(?:护肤|保湿|产品|面霜|精华|乳液).*")) return true;
        return previous != null && message.matches(".*(?:避开|无香|不要|不限制|可以含|预算|以内|只需要|换成|改成|市场|版本|重新搜索|再找|换一批|偏好|收货|配送|地区|华东|华北|华南|上海|偏远|数量|到手|最终推荐).*" );
    }

    public Work prepare(ChatRequest request, State previous, String pendingField) {
        return prepare(request, previous, pendingField, null);
    }

    public Work prepare(ChatRequest request, State previous, String pendingField, String previousCurrencyAnswer) {
        Work w = new Work(request.userId(), request.message(), previous,
                new Budget(candidateLimit, searchLimit, verifyLimit, seconds));
        if(preferenceStore!=null)w.preferences=preferenceStore.snapshot(request.userId());
        Requirements old = previous == null ? null : previous.requirements();
        String message = request.message();
        var profile = profiles.find(request.userId());
        String skin = profile.map(Profile::skinType).orElse(old == null ? "未确认" : old.skinType());
        if (profile.isEmpty()) {
            var selfReported = Pattern.compile("我(?:是|的肤质是)(干皮|油皮|混合皮|敏感肌)").matcher(message);
            if (selfReported.find()) skin = selfReported.group(1) + "（本轮自述，未保存画像）";
        }
        String goal = old == null ? null : old.goal();
        if (message.contains("保湿") || message.contains("补水")) goal = "基础保湿";
        if (goal == null && "recommendationGoal".equals(pendingField)) goal = message.strip();
        String category = old == null ? "保湿产品" : old.category();
        // “已经有面霜，只需要精华”按实际需要的最后一个类别更新。
        var categoryMatch = Pattern.compile("面霜|乳液|精华").matcher(message);
        while (categoryMatch.find()) category = categoryMatch.group();
        var avoid = new LinkedHashSet<String>();
        if (old != null) avoid.addAll(old.avoid());
        profile.ifPresent(p -> p.allergens().forEach(a -> avoid.add(IngredientNames.canonical(a))));
        if (request.allergiesConfirmed() && request.confirmedIngredientAllergies() != null)
            request.confirmedIngredientAllergies().forEach(a -> avoid.add(IngredientNames.canonical(a)));
        boolean softOnly = message.matches(".*(?:偏好|喜欢|最好|尽量).*")
                && !message.matches(".*(?:必须|避开|不含|不能|不要).*");
        var avoidMatch = Pattern.compile("(?:避开|不含|不要含|不要|无)([^，。；,;！？?]{1,60})").matcher(message);
        while (!softOnly && avoidMatch.find()) {
            String ingredient = avoidMatch.group(1).strip().replaceAll("(?:的产品|的护肤品|配方)$", "");
            if (!ingredient.matches(".*(?:推荐|面霜|精华|乳液|预算).*"))
                for (String name : ingredient.split("和|及|、")) if (!name.isBlank()) avoid.add(IngredientNames.canonical(name));
        }
        if (!softOnly && (message.contains("无香精") || message.contains("避开香精"))) avoid.add(IngredientNames.canonical("香精"));
        String conflict = old == null ? null : old.conflict();
        boolean relax = message.matches(".*(?:不用避开|不必避开|不用管|可以含|没关系|不需要避开|不过敏|不对.*过敏|过敏记错|过敏写错).*" );
        if (relax) for (String allergy : profile.map(Profile::allergens).orElse(List.of())) {
            if (message.contains(allergy) || message.contains("过敏")) conflict = "档案确认需要避开" + allergy + "，本轮表达与此冲突";
        }
        if ("recommendationConflict".equals(pendingField) && message.matches(".*(?:仍然避开|继续避开|按档案|保留限制).*")) conflict = null;
        BigDecimal amount = old == null ? null : old.budget();
        String currency = old == null ? null : old.currency();
        var money = Pattern.compile("(?:预算\\s*)?(\\d{1,6}(?:\\.\\d{1,2})?)\\s*(元|人民币|美元|美金|欧元|CNY|USD|EUR|RMB)?\\s*(以内|以下|之内)?", Pattern.CASE_INSENSITIVE).matcher(message);
        if (message.contains("预算") || message.contains("以内") || message.contains("以下")) {
            if (money.find()) {
                amount = new BigDecimal(money.group(1));
                currency = money.group(2) == null ? null : currency(money.group(2));
            }
        }
        if ("recommendationCurrency".equals(pendingField) || amount != null && currency == null) {
            String suppliedCurrency = currency(message.strip());
            if (suppliedCurrency != null) currency = suppliedCurrency;
        }
        boolean declinedCurrency = declined(previousCurrencyAnswer)
                || "recommendationCurrency".equals(pendingField) && declined(message);
        String market = old == null ? null : old.market();
        if (request.productMarket() != null && !request.productMarket().isBlank()) market = request.productMarket().strip();
        var marketMatch = Pattern.compile("(?:产品市场|销售市场|市场)[为是：: ]*([\\p{L}]{2,10})").matcher(message);
        if (marketMatch.find()) market = marketMatch.group(1);
        if (message.matches(".*(?:中国市场|国内|国行|大陆市场).*")) market = "CN";
        if (message.matches(".*(?:美国市场|美版).*")) market = "US";
        String version = old == null ? null : old.version();
        if (request.productVersion() != null && !request.productVersion().isBlank()) version = request.productVersion().strip();
        var prefs = new LinkedHashSet<String>();
        if (old != null) prefs.addAll(old.preferences());
        if (softOnly) prefs.add(message.substring(0, Math.min(message.length(), 150)));
        for (String preference : List.of("清爽", "厚润", "不黏", "平价")) if (message.contains(preference)) prefs.add(preference);
        String destination=old==null?null:old.deliveryRegion();
        var regions=Pattern.compile("上海|华东|华北|华南|偏远|北京|天津|广州|深圳|浙江|江苏|新疆|西藏").matcher(message);
        while(regions.find()) destination=switch(regions.group()) {
            case "北京","天津" -> "华北";
            case "广州","深圳" -> "华南";
            case "浙江","江苏" -> "华东";
            case "新疆","西藏" -> "偏远";
            default -> regions.group();
        };
        int quantity=old==null||old.quantity()<1?1:old.quantity();
        var quantityMatch=Pattern.compile("(?:数量\\s*)?(\\d{1,3})\\s*(?:件|瓶|个)").matcher(message);
        if(quantityMatch.find()) quantity=Integer.parseInt(quantityMatch.group(1));
        boolean landed=old==null||old.quantity()<1||old.landedBudget();
        if(message.contains("商品预算"))landed=false;
        if(message.contains("到手")||message.contains("含运费"))landed=true;
        String productId=old==null?null:old.productId();
        if(message.matches(".*(?:只需要|换成|改成|再找|换一批).*")&&!message.matches(".*[0-9]{8,14}.*"))productId=null;
        var codeMatch=Pattern.compile("(?<![0-9])([0-9]{8,14})(?![0-9])").matcher(message);
        if(codeMatch.find()&&catalog.find("obf:"+codeMatch.group(1)).isPresent()) {
            productId="obf:"+codeMatch.group(1);
            var product=catalog.find(productId).orElseThrow();
            goal="指定产品资料与模拟报价"; category=product.category();
        }
        Requirements next = new Requirements(old == null ? 1 : old.revision(), skin, goal, category,
                List.copyOf(avoid), amount, currency, market, version, List.copyOf(prefs), conflict, destination, quantity, landed, productId);
        if (old != null && !next.equals(old)) next = new Requirements(old.revision() + 1, skin, goal, category,
                next.avoid(), amount, currency, market, version, next.preferences(), conflict, destination, quantity, landed, productId);
        if(old!=null&&!java.util.Objects.equals(previous.preferenceRevision()==null?0L:previous.preferenceRevision(),w.preferences.revision())&&next.revision()==old.revision())
            next=withPreferenceValues(next,old.revision()+1,next.avoid(),next.preferences());
        w.baseRequirements=next;
        var effectiveAvoid=new LinkedHashSet<>(next.avoid());
        var relaxed=new HashSet<String>();
        var relaxNames=Pattern.compile("(?:不必避开|不用避开|不需要避开|不限制|可以含)([^，。；!?？]{1,60})").matcher(message);
        while(relaxNames.find())relaxed.add(IngredientNames.canonical(relaxNames.group(1).strip()));
        var confirmed=new HashSet<String>();profile.ifPresent(p->p.allergens().forEach(a->confirmed.add(IngredientNames.canonical(a))));
        effectiveAvoid.removeIf(a->relaxed.contains(a)&&!confirmed.contains(a));
        boolean omitStored=message.contains("本次不使用长期偏好")||message.contains("这次不使用长期偏好");
        if(!omitStored)for(String a:w.preferences.avoidedIngredients())if(!relaxed.contains(a))effectiveAvoid.add(a);
        var effectivePrefs=new LinkedHashSet<>(next.preferences());
        if(!omitStored&&next.preferences().stream().noneMatch(p->p.matches(".*(?:清爽|厚润|不黏|平价).*")))effectivePrefs.addAll(w.preferences.textures());
        w.requirements=withPreferenceValues(next,next.revision(),List.copyOf(effectiveAvoid),List.copyOf(effectivePrefs));
        try{
            String effective=withPreferenceValues(w.requirements,0,w.requirements.avoid(),w.requirements.preferences()).toString();
            w.effectiveConditionsKey=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(effective.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        if(old!=null&&previous.effectiveConditionsKey()!=null&&!previous.effectiveConditionsKey().equals(w.effectiveConditionsKey)&&w.requirements.revision()==old.revision()){
            w.baseRequirements=withPreferenceValues(w.baseRequirements,old.revision()+1,w.baseRequirements.avoid(),w.baseRequirements.preferences());
            w.requirements=withPreferenceValues(w.requirements,old.revision()+1,w.requirements.avoid(),w.requirements.preferences());
        }
        if (conflict != null) { w.questionField = "recommendationConflict"; w.questionText = "本次是否继续按档案避开已确认的过敏成分？"; }
        else if (goal == null || goal.isBlank()) { w.questionField = "recommendationGoal"; w.questionText = "这次最希望产品解决哪一类日常护肤需求？"; }
        else if (amount != null && currency == null && !declinedCurrency) { w.questionField = "recommendationCurrency"; w.questionText = "这次预算使用人民币、美元还是其他币种？"; }
        if(w.questionField==null&&collaboration.enabled()&&destination==null) {
            w.questionField="recommendationRegion";w.questionText="模拟报价要配送到哪个区域？可选上海、华东、华北、华南或偏远。";
        }
        if(w.questionField==null&&collaboration.enabled()&&next.currency()!=null&&!next.currency().equals("CNY")) {
            w.questionField="recommendationCurrency";w.questionText="演示报价统一使用人民币，是否将预算设为人民币？";
        }
        if(w.questionField==null&&(quantity<1||quantity>99)) {
            w.questionField="recommendationQuantity";w.questionText="本次需要几件？演示支持一至九十九件，请用数字加“件”填写。";
        }
        if (w.questionField != null && previous != null) w.candidates = previous.candidates();
        return w;
    }
    private static Requirements withPreferenceValues(Requirements r,int revision,List<String> avoid,List<String> prefs){
        return new Requirements(revision,r.skinType(),r.goal(),r.category(),avoid,r.budget(),r.currency(),r.market(),r.version(),prefs,r.conflict(),r.deliveryRegion(),r.quantity(),r.landedBudget(),r.productId());
    }
    private static boolean declined(String value) {
        return value != null && value.matches(".*(?:不想说|不方便|不提供|拒绝|跳过).*" );
    }

    private static String currency(String value) {
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "元", "人民币", "CNY", "RMB" -> "CNY";
            case "美元", "美金", "USD" -> "USD";
            case "欧元", "EUR" -> "EUR";
            default -> null;
        };
    }
    static String searchKey(Requirements r) { return r.goal() + "|" + r.category() + "|" + r.market() + "|" + r.productId(); }

    public void acquire(Work w) {
        if (w.questionField != null) return;
        if (w.previous != null && searchKey(w.requirements).equals(w.previous.searchKey())
                && !w.message.matches(".*(?:重新搜索|再找|换一批).*") && fresh(w.previous)) {
            w.candidates = w.previous.candidates().stream().limit(candidateLimit).toList();
            w.reused = true;
            if(w.collaborationRun!=null)collaboration.reused(w.collaborationRun);
            return;
        }
        try {
            var fetched = new LinkedHashMap<String, Candidate>();
            List<Candidate> acquired=w.collaborationRun==null?source.find(w.user,w.requirements,w.budget)
                    :collaboration.research(w.collaborationRun,w.requirements).stream().map(catalog::candidate).toList();
            acquired.stream().limit(candidateLimit).forEach(c -> fetched.putIfAbsent(c.id(), c));
            if (w.previous != null && fresh(w.previous))
                w.previous.candidates().forEach(c -> fetched.putIfAbsent(c.id(), c));
            w.candidates = fetched.values().stream().limit(candidateLimit).toList();
        }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); w.budget.issues.add("候选获取中断"); }
        catch (Exception e) { w.budget.issues.add("候选获取失败：" + e.getClass().getSimpleName()); }
    }

    private boolean fresh(State state) {
        if (!freshTime(state.fetchedAt())) return false;
        return state.candidates().stream().allMatch(c -> freshTime(c.fetchedAt()));
    }
    private boolean freshTime(String timestamp) {
        if (timestamp == null) return false;
        try { return Instant.parse(timestamp).plusSeconds(cacheSeconds).isAfter(Instant.now()); }
        catch (RuntimeException invalid) { return false; }
    }

    public void verify(Work w) {
        if (w.collaborationRun!=null) {
            // 本轮即使复用候选或全部被排除，也保留真实来源与规格供卡片展示。
            collaboration.retainFacts(w.collaborationRun,w.candidates.stream().map(Candidate::id).toList());
            return;
        }
        if (w.reused || w.questionField != null) return;
        List<Candidate> verified = new ArrayList<>();
        for (var c : w.candidates) {
            if (c.ingredients().isEmpty() && c.url() != null && w.budget.verify()) {
                try {
                    var data = extractor.inspect(new OfficialIngredientService.Identity(c.name(), null, null), c.url(), w.budget.timeout());
                    if (data.isPresent()) {
                        var d = data.get();
                        // 现有提取器明确声明完整性仍待核对，不能升级为完整已核实。
                        c = new Candidate(c.id(), c.name(), c.quantity(), c.category(), c.market(), c.version(),
                                c.url(), Instant.now().toString(), d.ingredients(), Status.UNKNOWN, c.origin(),
                                d.sourceNote(), c.price(), c.currency(), c.priceVerified());
                    }
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); w.budget.issues.add("网页核验中断"); }
                catch (Exception e) { w.budget.issues.add("网页核验失败：" + e.getClass().getSimpleName()); }
            }
            verified.add(c);
        }
        w.candidates = List.copyOf(verified);
    }

    public void check(Work w) {
        if (w.questionField != null) return;
        List<Assessment> result = new ArrayList<>();
        for (var c : w.candidates) {
            var checks = new ArrayList<Check>();
            checks.add(new Check("完整成分表", c.completeness() == Status.PASS ? Status.PASS : Status.UNKNOWN, c.completeness() == Status.PASS
                    ? "来源记录确认是完整成分表" : "成分表缺失或完整性未核实"));
            checks.add(new Check("类别", "保湿产品".equals(w.requirements.category()) ? ("未知".equals(c.category()) ? Status.UNKNOWN
                    : Set.of("面霜", "精华", "乳液").contains(c.category()) ? Status.PASS : Status.FAIL)
                    : "未知".equals(c.category()) ? Status.UNKNOWN
                    : c.category().equals(w.requirements.category()) ? Status.PASS : Status.FAIL, "名称/资料标识类别：" + c.category()));
            boolean labelSupportsGoal = "基础保湿".equals(w.requirements.goal())
                    && c.name().toLowerCase(Locale.ROOT).matches(".*(?:保湿|补水|moisturi|hydrat).*" );
            checks.add(new Check("目标相关性", labelSupportsGoal ? Status.PASS : Status.UNKNOWN,
                    labelSupportsGoal ? "名称资料标注保湿用途，仅作为选购线索，未验证成品效果" : "缺少支持该目标的产品说明"));
            Set<String> ingredients = new HashSet<>();
            c.ingredients().forEach(i -> ingredients.add(IngredientNames.canonical(i)));
            for (String excluded : w.requirements.avoid()) {
                boolean hit = ingredients.contains(IngredientNames.canonical(excluded));
                checks.add(new Check("避开 " + ("FRAGRANCE".equals(excluded) ? "香精" : excluded), hit ? Status.FAIL : c.completeness() == Status.PASS ? Status.PASS : Status.UNKNOWN,
                        hit ? "成分表命中 " + ("FRAGRANCE".equals(excluded) ? "香精（含 Parfum / Fragrance 别名）" : excluded) : c.completeness() == Status.PASS
                        ? "当前完整表中未匹配到已建模名称或别名" : "资料不完整，未命中也无法排除"));
            }
            if (w.requirements.market() != null) checks.add(identityCheck("市场", w.requirements.market(), c.market()));
            if (w.requirements.version() != null) checks.add(identityCheck("配方版本", w.requirements.version(), c.version()));
            if (w.requirements.budget() != null) {
                Status status = !c.priceVerified() || c.price() == null || !Objects.equals(w.requirements.currency(), c.currency())
                        ? Status.UNKNOWN : c.price().compareTo(w.requirements.budget()) <= 0 ? Status.PASS : Status.FAIL;
                checks.add(new Check("预算", status, status == Status.UNKNOWN ? "缺少可靠同币种价格，价格待核实" : "按来源提供的同币种已核实价格比较，不代表实时价格"));
            }
            Status status = checks.stream().anyMatch(x -> x.status() == Status.FAIL) ? Status.FAIL
                    : checks.stream().anyMatch(x -> x.status() == Status.UNKNOWN) ? Status.UNKNOWN : Status.PASS;
            var reasons = new ArrayList<String>();
            reasons.add("明确约束先检查，" + checks.stream().filter(x -> x.status() == Status.PASS).count() + " 项通过");
            if ("USER_LABEL".equals(c.origin())) reasons.add("优先已有用户确认包装资料");
            reasons.add("类别按产品名称/资料匹配，功效仍需成品证据，未保证效果");
            result.add(new Assessment(c, List.copyOf(checks), status, List.copyOf(reasons), w.requirements.version() == null
                    ? Status.UNKNOWN : identityCheck("配方版本", w.requirements.version(), c.version()).status()));
        }
        w.assessed = List.copyOf(result);
    }
    private static Check identityCheck(String field, String wanted, String actual) {
        Status status = actual == null || actual.isBlank() ? Status.UNKNOWN : wanted.equalsIgnoreCase(actual) ? Status.PASS : Status.FAIL;
        return new Check(field, status, "要求 " + wanted + "，资料为 " + (actual == null ? "未知" : actual));
    }

    public void startCollaboration(Work w,String traceId) {
        w.traceId=traceId;
        if(collaboration.enabled()) {
            w.collaborationRun=collaboration.start(traceId,w.requirements.revision());
            w.collaborationRun.requestText(w.message);
            if(w.questionField!=null)collaboration.needsInput(w.collaborationRun,w.questionField);
        }
    }

    public void quote(Work w) {
        if(w.questionField!=null||w.collaborationRun==null)return;
        var allowed=w.assessed.stream().filter(a->a.status()!=Status.FAIL).map(a->a.candidate().id())
                .filter(id->catalog.find(id).isPresent()).limit(2).toList();
        collaboration.quote(w.collaborationRun,w.requirements,allowed);
        var adjusted=new ArrayList<Assessment>();
        for(var a:w.assessed) {
            if(!allowed.contains(a.candidate().id())){adjusted.add(a);continue;}
            var quotes=w.collaborationRun.quotes.stream().filter(q->q.productId().equals(a.candidate().id())).toList();
            var checks=new ArrayList<>(a.checks().stream().filter(c->!c.constraint().equals("预算")).toList());
            boolean available=quotes.stream().anyMatch(q->q.status().equals("AVAILABLE")||q.status().equals("OVER_BUDGET"));
            boolean noOffers=!collaboration.hasOffers(a.candidate().id());
            Status shippingStatus=quotes.isEmpty()?(noOffers?Status.FAIL:Status.UNKNOWN):available?Status.PASS:Status.FAIL;
            checks.add(new Check("模拟库存与配送",shippingStatus,quotes.isEmpty()?(noOffers?"模拟目录暂无商家报价":"未取得有效模拟报价"):available?"存在可供货配送的模拟方案":"模拟方案缺货、不可配送、超预算或规格已变化"));
            if(w.requirements.budget()!=null)checks.add(new Check("预算",quotes.isEmpty()?Status.UNKNOWN:quotes.stream().anyMatch(q->
                    (w.requirements.landedBudget()?q.total():q.subtotal().subtract(q.discount())).compareTo(w.requirements.budget())<=0)?Status.PASS:Status.FAIL,
                    w.requirements.landedBudget()?"按Java计算的模拟含运税总价检查":"按模拟优惠后商品金额检查"));
            Status status=checks.stream().anyMatch(c->c.status()==Status.FAIL)?Status.FAIL:checks.stream().anyMatch(c->c.status()==Status.UNKNOWN)?Status.UNKNOWN:Status.PASS;
            adjusted.add(new Assessment(a.candidate(),List.copyOf(checks),status,a.rankingReasons(),a.versionMatch()));
        }
        w.assessed=List.copyOf(adjusted);
    }

    public void rank(Work w) {
        if (w.questionField != null) return;
        w.assessed = w.assessed.stream().sorted(Comparator.comparingInt((Assessment a) -> a.status() == Status.PASS ? 0 : a.status() == Status.UNKNOWN ? 1 : 2)
                .thenComparingInt(a -> "USER_LABEL".equals(a.candidate().origin()) ? 0 : 1)
                .thenComparing(a -> a.candidate().id())).toList();
        // 只取相关知识片段作为附加依据，不把片段功效外推为成品保证。
        try {
            if (w.budget.available()) {
                String query = w.requirements.goal() + " " + w.requirements.category();
                var found = knowledge.search(query, 2);
                w.evidence = relevance.relevant(query, found.matches());
            }
        } catch (RuntimeException e) { w.budget.issues.add("知识资料暂不可用"); }
    }

    public void summarize(Work w) {
        if(w.questionField==null&&w.collaborationRun!=null)collaboration.summarize(w.collaborationRun,w.assessed);
    }

    public void render(Work w) {
        var text = new StringBuilder();
        var sources = new ArrayList<ChatResponse.Source>();
        if (w.questionField != null) {
            if (w.requirements.conflict() != null) text.append(w.requirements.conflict()).append("。已保留原有过敏限制。\n\n");
            text.append(w.questionText);
        } else {
            if(w.collaborationRun!=null) {
                text.append(com.skincarecopilot.commerce.DemoCommerce.NOTICE).append("\n");
                if(!w.collaborationRun.narrative.isBlank())text.append(w.collaborationRun.narrative).append("\n");
            }
            text.append("肤质记录为").append(w.requirements.skinType()).append("，按这次的").append(w.requirements.goal()).append("需求整理了候选，类别为").append(w.requirements.category()).append("。");
            if (w.previous != null && w.requirements.revision() != w.previous.requirements().revision())
                text.append("条件已更新，已重新检查全部候选。");
            if (w.reused) text.append("本轮复用了有效资料，没有重复搜索。");
            int shown = 0;
            for (Status group : List.of(Status.PASS, Status.UNKNOWN)) {
                var list = w.assessed.stream().filter(a -> a.status() == group).toList();
                if (list.isEmpty()) continue;
                text.append(group == Status.PASS ? "\n\n当前资料支持符合已检查条件的候选" : "\n\n仍待核实的候选，暂不能确认符合全部条件");
                for (var a : list) {
                    if (shown >= 3) break;
                    shown++;
                    var c = a.candidate();
                    text.append("\n- ").append(c.name()).append("：").append(String.join("；", a.rankingReasons()));
                    var passed = a.checks().stream().filter(x -> x.status() == Status.PASS).map(Check::constraint).toList();
                    if (!passed.isEmpty()) text.append("。已检查 ").append(String.join("、", passed));
                    for (var check : a.checks()) if (check.status() == Status.UNKNOWN) text.append("。待核实 ").append(check.constraint()).append("（").append(check.reason()).append("）");
                    text.append("。来源 ").append(sourceLabel(c.origin()));
                    text.append("。市场 ").append(c.market() == null ? "未知" : c.market());
                    if (c.quantity() != null && !c.quantity().isBlank()) text.append("。规格 ").append(c.quantity());
                    if (a.versionMatch() == Status.UNKNOWN) text.append("。配方版本尚未确认");
                    sources.add(new ChatResponse.Source(c.id(), sourceLabel(c.origin()), c.name(), "产品资料，配方版本 "
                            + (c.version() == null ? "未知" : c.version()), c.url(), c.fetchedAt(), c.evidence()));
                }
            }
            var failed = w.assessed.stream().filter(a -> a.status() == Status.FAIL).toList();
            if (!failed.isEmpty()) {
                text.append("\n\n已排除");
                for (var a : failed) text.append("\n- ").append(a.candidate().name()).append("：")
                        .append(String.join("；", a.checks().stream().filter(x -> x.status() == Status.FAIL).map(Check::reason).toList()));
            }
            if (shown == 0) text.append("\n目前没有能作为符合条件推荐的候选。");
            if (w.candidates.isEmpty()) text.append("可以提供具体产品名称或完整包装成分表，用于进一步核对。");
            for (var hit : w.evidence) {
                var e = hit.chunk().source();
                // 给出可核查的资料定位，不生成未经依据支持的使用频率或功效。
                sources.add(new ChatResponse.Source(e.id(), e.publisher(), e.title(), e.section(), e.url(), e.verifiedOn(), hit.chunk().text()));
            }
            if (!w.requirements.preferences().isEmpty()) text.append("\n偏好已保留：").append(String.join("、", w.requirements.preferences())).append("；缺少质地等资料时未据此断定产品符合。");
            text.append("\n成分未命中仅指当前资料与别名表检查结果，不代表绝对安全或不会过敏。完整表仍不能保证成品效果或对特定肤质的适用性。");
            if (w.requirements.budget() != null) text.append(w.collaborationRun==null?"价格待核实，本轮未使用实时价格服务。":"本轮报价均为模拟数据，不代表实时价格。");
            if(w.collaborationRun!=null&&!w.collaborationRun.issues.isEmpty())text.append("\n本轮部分专家未完成，已保留可核实结果；未取得的报价不作为通过依据。");
            if (!w.budget.issues.isEmpty()) text.append("\n资料获取说明：").append(String.join("；", w.budget.issues));
        }
        w.response = new ChatResponse(text.toString(), ChatRoute.RECOMMENDATION, List.copyOf(sources), List.of(), null,
                new Report(w.requirements, w.assessed, w.budget.searches, w.budget.verifications, w.reused, List.copyOf(w.budget.issues),w.collaborationRun==null?null:w.collaborationRun.report()));
    }

    private static String sourceLabel(String origin) {
        return switch (origin) {
            case "USER_LABEL" -> "用户确认的包装资料";
            case "SAVED_WEB" -> "用户保存的网页资料";
            case "CATALOG" -> "已收录品牌产品页";
            case "OBF_LOCAL" -> "Open Beauty Facts 本地真实产品目录";
            case "OPEN_BEAUTY_FACTS" -> "Open Beauty Facts 社区数据库";
            default -> "待核验的搜索网页";
        };
    }

    public void validate(Work w) {
        if (w.response == null) throw new IllegalStateException("推荐响应为空");
        if(w.collaborationRun!=null)collaboration.validate(w.collaborationRun,w.requirements,w.assessed);
        var supplied = w.response;
        render(w);
        boolean matchesRules = supplied.equals(w.response);
        w.response = supplied;
        if (!matchesRules) throw new IllegalStateException("推荐文本或来源超出已检查的结果");
        var report = w.response.recommendation();
        if (report == null || !report.results().equals(w.assessed)) throw new IllegalStateException("推荐结果与规则检查不一致");
        // 文本完全由已检查记录构建，模型或外部网页没有权限改写候选与规则结果。
        for (var assessment : w.assessed) {
            Status expected = assessment.checks().stream().anyMatch(c -> c.status() == Status.FAIL) ? Status.FAIL
                    : assessment.checks().stream().anyMatch(c -> c.status() == Status.UNKNOWN) ? Status.UNKNOWN : Status.PASS;
            if (assessment.status() != expected) throw new IllegalStateException("约束状态不一致");
        }
    }
}
