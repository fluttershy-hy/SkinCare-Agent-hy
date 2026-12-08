package com.skincarecopilot.chat;

import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.knowledge.KnowledgeRelevanceFilter;
import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.profile.ProfileTools;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ChatService {
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final String INSUFFICIENT = "目前资料不足，没有找到足够相关的内容。你可以在接下来的三天记录不适出现的时间、频率和近期使用的护肤品，咨询皮肤科时带上这份清单。近期若症状持续或加重，请及时就医。";
    private final String apiKey;
    private final String baseUrl;
    private final String modelName;
    private final ProfileService profiles;
    private final ChatMemoryRegistry memories;
    private final KnowledgeService knowledge;
    private final KnowledgeRelevanceFilter relevance;
    private final ChatRouter router;
    private final SkinConsultation consultation;
    private final ConcurrentHashMap<ConversationId, String> lastGroundedQuestion = new ConcurrentHashMap<>();

    record SessionState(SkinConsultation.Step consultation, String lastGroundedQuestion) { }
    SessionState snapshot(ConversationId id) { return new SessionState(consultation.snapshot(id), lastGroundedQuestion.get(id)); }
    void restore(ConversationId id, SessionState state) {
        consultation.restore(id, state == null ? null : state.consultation());
        if (state == null || state.lastGroundedQuestion() == null) lastGroundedQuestion.remove(id);
        else lastGroundedQuestion.put(id, state.lastGroundedQuestion());
    }

    @Autowired
    public ChatService(@Value("${SKINCARE_LLM_API_KEY:}") String apiKey,
                       @Value("${SKINCARE_LLM_BASE_URL:https://api.deepseek.com}") String baseUrl,
                       @Value("${SKINCARE_LLM_MODEL:deepseek-flash}") String modelName,
                       ProfileService profiles, ChatMemoryRegistry memories,
                       KnowledgeService knowledge, ChatRouter router, KnowledgeRelevanceFilter relevance) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.modelName = modelName;
        this.profiles = profiles;
        this.memories = memories;
        this.knowledge = knowledge;
        this.relevance = relevance;
        this.router = router;
        this.consultation = new SkinConsultation();
    }

    // Retains the existing package-level test entry point for Day 3 memory isolation.
    ChatService(String apiKey, String baseUrl, String modelName, ProfileService profiles,
                ChatMemoryRegistry memories) {
        this(apiKey, baseUrl, modelName, profiles, memories, null, new ChatRouter(), new KnowledgeRelevanceFilter());
    }

    /** 仅将本次的文字观察和回答放入当前会话，不保存图片。 */
    public void rememberPhotoTurn(String userId, String sessionId, String question, String observation, String answer) {
        ConversationId id = new ConversationId(userId, sessionId);
        var memory = memories.get(id);
        synchronized (memory) {
            memory.add(dev.langchain4j.data.message.UserMessage.from("用户上传了图片并询问：" + question
                    + "；图片模型初步描述（不构成确诊）：" + observation));
            memory.add(dev.langchain4j.data.message.AiMessage.from(answer));
            String searchContext = question + "。图片初步描述：" + observation;
            lastGroundedQuestion.put(id, searchContext.substring(0, Math.min(400, searchContext.length())));
        }
    }

    public String reply(String userId, String sessionId, String message) {
        return replyWithSources(userId, sessionId, message).answer();
    }

    public ChatResponse replyWithSources(String userId, String sessionId, String message) {
        ConversationId id = new ConversationId(userId, sessionId);
        var consultationResult = consultation.next(id, message,
                () -> profiles.find(userId).map(profile -> profile.skinType()).orElse(""));
        if (consultationResult != null && consultationResult.answer() != null)
            return new ChatResponse(consultationResult.answer(), ChatRoute.COMBINED, List.of(), consultationResult.quickReplies());
        if (consultationResult != null && consultationResult.retrievalQuery() != null) message = consultationResult.retrievalQuery();
        ChatRoute route = router.route(message);
        // A generic follow-up must re-retrieve with the previous question; chat memory alone
        // is not evidence and must never cause old citations to be silently reused.
        String previousQuestion = lastGroundedQuestion.get(id);
        boolean groundedFollowUp = route == ChatRoute.SMALL_TALK && previousQuestion != null
                && router.isContextualFollowUp(message);
        if (groundedFollowUp) route = ChatRoute.COMBINED;
        log.info("route={} userId={} sessionId={}", route, userId, sessionId);
        List<ChatResponse.Source> sources = List.of();
        String prompt = message;
        if (route == ChatRoute.KNOWLEDGE || route == ChatRoute.COMBINED) {
            if (knowledge == null) throw new IllegalStateException("知识检索服务未配置");
            String retrievalQuery = groundedFollowUp ? previousQuestion + "。" + message : message;
            if (retrievalQuery.length() > 500) retrievalQuery = retrievalQuery.substring(0, 500);
            var result = knowledge.search(retrievalQuery, 3);
            var relevantHits = new java.util.ArrayList<>(relevance.relevant(groundedFollowUp ? previousQuestion + "。" + message : message, result.matches()));
            if (relevantHits.isEmpty()) {
                // Do not ask the model to invent an answer or a citation.
                if (consultationResult != null) {
                    consultation.observe(id);
                    if (consultation.canInvestigate(id))
                        return new ChatResponse(INSUFFICIENT + "\n\n你想继续排查，还是先整理观察记录？", route, List.of(), List.of("继续排查", "需要记录", "暂不需要"));
                    return new ChatResponse(INSUFFICIENT + "\n\n需要我帮你整理观察记录吗？", route, List.of(), List.of("需要记录", "暂不需要"));
                }
                return new ChatResponse(INSUFFICIENT, route, List.of());
            }
            var unique = new LinkedHashMap<String, ChatResponse.Source>();
            var context = new StringBuilder("先直接回答问题，资料支持时结合内分泌机制、日常护理和产品类型作自然解释，只使用真正相关的片段，不要逐条复述检索结果。先给实用建议，再在最后简短说明资料尚未覆盖的内容，不要反复讲资料不足。AAD/NICE 可用于其适用人群内的一般知识；Book 是带章节定位的书籍解释，不等同于最新临床指南；博主文章只能作为通俗解释和观点；体外论文不能外推到人体或成品。正文直接用通俗语言说明，不要写“书里说”“资料指出”“作者认为”等来源转述；只在句末使用给定的数字编号引用，例如[1]；不要在正文中写“书里说”或另列来源清单，页面会在回答下方展示来源。无相关依据时简洁说明缺什么，不要用无关片段凑答案。\n");
            for (var hit : relevantHits) {
                var chunk = hit.chunk();
                var source = chunk.source();
                unique.putIfAbsent(source.id(), new ChatResponse.Source(source.id(), source.publisher(),
                        source.title(), source.section(), source.url(), source.verifiedOn(), source.originalExcerpt()));
                int citationNumber = new java.util.ArrayList<>(unique.keySet()).indexOf(source.id()) + 1;
                context.append('[').append(citationNumber).append("] ").append(chunk.text()).append('\n');
            }
            sources = List.copyOf(unique.values());
            prompt = context.append("用户问题：").append(message).toString();
            if (consultationResult != null) prompt += "\n请先用一句话回应用户，再用一两句话解释可能原因；把实际建议分成2至3条，以编号或短横线逐条呈现，总体简洁，不要在正文重复列出来源。只把可能性描述为可能，不要把用户在多个场景出现相同症状说成已经确认同一种机制，不要根据肤质断定屏障受损，不要根据单个症状或持续时间断定或排除过敏，不要编造具体时间阈值或发生频率；不要提问，不要提及程序、模型提示或处理步骤。近期换了产品不代表症状一定发生在更换之后。";
            if (route == ChatRoute.COMBINED || consultationResult != null) {
                // Personal context comes only from confirmed H2 data, never inferred from chat.
                String confirmed = profiles.find(userId)
                        .map(profile -> "已确认肤质：" + profile.skinType() + "；已确认过敏原："
                                + (profile.allergens().isEmpty() ? "未登记" : String.join("、", profile.allergens())))
                        .orElse("当前用户尚无已确认画像");
                prompt += "\n" + confirmed + "。只在适用范围内结合画像；不得推断新的过敏史。";
            }
        }
        if (apiKey.isBlank()) throw new ModelNotConfiguredException();
        var memory = memories.get(id);
        var model = OpenAiChatModel.builder().apiKey(apiKey).baseUrl(baseUrl).modelName(modelName).build();
        Assistant assistant = AiServices.builder(Assistant.class)
                .chatModel(model)
                .chatMemoryProvider(memoryId -> memories.get((ConversationId) memoryId))
                .tools(new ProfileTools(profiles, userId)).build();
        synchronized (memory) {
            String answer = assistant.chat(id, prompt);
            if (!sources.isEmpty()) lastGroundedQuestion.put(id, groundedFollowUp ? previousQuestion : message);
            // Citations are attached by Java from actual matches, never invented by model text.
            if (consultationResult != null) {
                consultation.observe(id);
                answer = answer.replaceAll("\\*\\*([^*]+)\\*\\*", "$1")
                        .replaceAll("【(?:共情回应|当前分析与建议|下一步排查)】", "")
                        .replaceAll("(?:程序随后会|程序会在回答后)[^。！？\\n]*[。！？]?", "").strip();
                if (consultation.canInvestigate(id)) {
                    answer += "\n\n你想继续排查可能的影响因素，还是先整理观察记录？";
                    return new ChatResponse(answer, route, sources, List.of("继续排查", "需要记录", "暂不需要"));
                }
                answer += "\n\n需要我帮你整理一下观察记录吗？";
                return new ChatResponse(answer, route, sources, List.of("需要记录", "暂不需要"));
            }
            return new ChatResponse(answer, route, sources);
        }
    }

    interface Assistant {
        @SystemMessage("你是一位专业、耐心、懂成分的护肤陪伴顾问，不提供医学诊断、处方或药物剂量。"
                + "根据参考资料和用户亲口提供的信息，用自己的话回答，不大段复制原文，不把未确认的诱因或过敏当成事实。"
                + "优先使用相关且可靠的检索资料。"
                + "对一般概念和基础原理，可以使用可靠的通用知识补充，不必因为检索资料未覆盖就拒绝整个问题。" 
                + "语气自然亲切，像日常对话一样先回应困扰，再结合已知线索给出具体建议；建议用纯文本数字或短横线分条呈现，不要使用 Markdown 粗体。不要说“书里说”“资料指出”“作者认为”，不要在正文另列来源清单，引用资料的可点击来源会显示在下方；不要输出【共情回应】等模板标签，也不要说程序或系统将要做什么。"
                + "建议记录症状和近期护肤品以备咨询"
                + "每次最多询问一个关键问题，用户已明确回答的问题不要重复询问；工具读取的是已确认画像，切勿自动保存推断的过敏史。"
                + "引用片段只作为其适用范围内的依据，培养或细胞实验不能直接证明成品或个人效果；饮食不能被描述为治疗痤疮。"
                + "餐食方案由专用 Java 校验流程处理，聊天服务不生成菜单。")
        String chat(@MemoryId ConversationId id, @UserMessage String message);
    }
}
