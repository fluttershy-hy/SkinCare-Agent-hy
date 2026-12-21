package com.skincarecopilot.chat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** 当前咨询仍使用原有 Step，通过模型选择待回答字段，Java 保存用户原话。 */
public class SkinConsultation {
    enum State { INITIAL, COLLECTING, ADVICE, OBSERVE }
    enum Slot { AREA, TRIGGER, SKIN, ASSOCIATED, EXERCISE_DURATION, EXERCISE_REACTION, EXERCISE_HEAT, PRODUCT_TIMING }
    record Step(String original, String area, String trigger, String skinType, String associated,
                String duration, String reaction, String heat, Slot awaiting, State state,
                Map<String, String> answers, String pendingField, String pendingQuestion) {
        Step(String original, String area, String trigger, String skinType, String associated,
             String duration, String reaction, String heat, Slot awaiting, State state) {
            this(original, area, trigger, skinType, associated, duration, reaction, heat, awaiting, state,
                    Map.of(), null, null);
        }
    }
    static final Set<String> FIELDS = Set.of("area", "trigger", "skinType", "associated",
            "exerciseDuration", "exerciseReaction", "exerciseHeat", "productTiming",
            "productsBeforeExercise", "productsUsed", "recommendationGoal",
            "recommendationCurrency", "recommendationConflict", "recommendationRegion", "recommendationQuantity");
    private static final Pattern AREA = Pattern.compile("脸颊|面颊|两颊|双颊|鼻翼|鼻子|额头|下巴|眼周|嘴周|口周|全脸|脖子|颈部|身体");
    private final ConcurrentHashMap<ConversationId, Step> sessions = new ConcurrentHashMap<>();
    Step snapshot(ConversationId id) { return sessions.get(id); }
    void restore(ConversationId id, Step step) {
        if (step == null) sessions.remove(id); else sessions.put(id, step);
    }
    boolean urgent(String message) {
        var matcher = Pattern.compile("呼吸困难|喘不上气|喉咙肿|嘴唇肿|舌头肿|晕厥").matcher(message);
        while (matcher.find()) {
            String prefix = message.substring(Math.max(0, matcher.start() - 6), matcher.start());
            if (!prefix.matches(".*(?:没有出现|没有|未出现|不伴有|不存在|无)$")) return true;
        }
        return false;
    }


    static boolean explanatory(String message) {
        return message.matches(".*(?:是什么|什么意思|有什么区别|的区别|解释一下|什么叫).*")
                || !message.matches(".*(?:我|本人).*")
                && message.matches(".*(?:牛奶|饮食|烟酰胺|成分|护肤品).*(?:一定会|一定能|是不是|是否会).*" );
    }

    static boolean pauseRequested(String message) {
        return message.matches(".*(?:先暂停|暂停排查|先不排查|换个话题|先聊别的).*");
    }

    Map<String, String> facts(ConversationId id) {
        Step s = sessions.get(id);
        if (s == null) return Map.of();
        Map<String, String> facts = new LinkedHashMap<>();
        String[] fields = {"area", "trigger", "skinType", "associated", "exerciseDuration", "exerciseReaction", "exerciseHeat"};
        String[] values = {s.area(), s.trigger(), s.skinType(), s.associated(), s.duration(), s.reaction(), s.heat()};
        for (int i = 0; i < fields.length; i++)
            if (values[i] != null && !values[i].isBlank()) facts.put(fields[i], values[i]);
        if (!s.heat().isBlank() && !s.original().contains("运动") && !s.trigger().contains("运动")) {
            facts.remove("exerciseHeat");
            facts.put("productTiming", s.heat());
        }
        if (s.answers() != null) facts.putAll(s.answers());
        return facts;
    }

    private String pendingField(Step s) {
        if (s.pendingField() != null) return s.pendingField();
        if (s.awaiting() == null) return null;
        return switch (s.awaiting()) {
            case AREA -> "area";
            case TRIGGER -> "trigger";
            case SKIN -> "skinType";
            case ASSOCIATED -> "associated";
            case EXERCISE_DURATION -> "exerciseDuration";
            case EXERCISE_REACTION -> "exerciseReaction";
            case EXERCISE_HEAT -> "exerciseHeat";
            case PRODUCT_TIMING -> "productTiming";
        };
    }

    /** 先关联上轮问题。中途提出问题时不把问题本身写成字段答案。 */
    void accept(ConversationId id, String message, String skinType) {
        Step s = sessions.get(id);
        if (explanatory(message) || pauseRequested(message)) return;
        boolean interrupted = message.contains("？") || message.contains("?")
                || message.matches(".*(?:怎么|为什么|能否|可以.*吗|能.*吗).*");
        if (s != null && interrupted) return;
        Map<String, String> facts = new LinkedHashMap<>(facts(id));
        if (s == null) s = new Step(message, "", "", "", "", "", "", "", null, State.COLLECTING);
        String field = pendingField(s);
        boolean suppliedAnswer = field != null && !message.matches("^(继续排查|继续|再排查一下)$");
        // 明显在补充症状的回复不占用产品字段，保留原问题等待产品信息。
        if (suppliedAnswer && isProductField(field) && isSymptomOnly(message)) suppliedAnswer = false;
        if (suppliedAnswer) facts.put(field, message);
        var area = AREA.matcher(message);
        if (area.find()) {
            String previous = facts.get("area");
            String value = area.group();
            if (previous != null && ((!previous.equals(value) && !previous.contains(value))
                    || message.matches(".*(?:不是|不在|更正|说错).*")))
                value = previous + "；更正或补充：" + message;
            facts.put("area", value);
        }
        if (message.matches(".*(?:运动|锻炼|跑步|健身)(?:后|完|时).*")) facts.put("trigger", message);
        if (message.matches(".*(?:刺痛|瘙痒|灼热|脱屑|紧绷).*") && !"exerciseHeat".equals(field))
            facts.put("associated", message);
        if (message.matches(".*(?:没有凸起|有凸起|没有风团|有风团).*")) facts.put("exerciseReaction", message);
        if (message.matches(".*(?:休息后.*缓解|几分钟.*缓解|持续很久|超过.*分钟).*"))
            facts.put("exerciseDuration", message);
        if (skinType != null && !skinType.isBlank()) facts.putIfAbsent("skinType", skinType);
        sessions.put(id, new Step(s.original(), s.area(), s.trigger(), s.skinType(), s.associated(),
                s.duration(), s.reaction(), s.heat(), suppliedAnswer ? null : s.awaiting(),
                State.COLLECTING, Map.copyOf(facts), suppliedAnswer ? null : field,
                suppliedAnswer ? null : s.pendingQuestion()));
    }

    private static boolean isProductField(String field) {
        return "productsUsed".equals(field) || "productsBeforeExercise".equals(field);
    }

    private static boolean isSymptomOnly(String message) {
        return message.matches(".*(?:泛红|刺痛|瘙痒|红肿|风团|凸起|缓解|发红|紧绷).*")
                && !message.matches(".*(?:用|涂|抹|擦|霜|乳|精华|面膜|防晒|洁面|产品|护肤|没换).*")
                && answerStatus(message) == AnswerStatus.ANSWERED;
    }

    private enum AnswerStatus { MISSING, UNKNOWN, DECLINED, ANSWERED }

    private static AnswerStatus answerStatus(String value) {
        if (value == null || value.isBlank()) return AnswerStatus.MISSING;
        if (value.matches(".*(?:不想说|不愿(?:说|透露|提供)|不想(?:透露|提供)|不方便(?:说|透露|提供)|拒绝(?:回答|透露|提供)|不回答|不说了|跳过).*"))
            return AnswerStatus.DECLINED;
        if (value.matches(".*(?:不确定|不知道|记不清|不清楚|未知|未说明|也许|可能|更正|没印象|忘了|想不起来).*"))
            return AnswerStatus.UNKNOWN;
        return AnswerStatus.ANSWERED;
    }

    private static AnswerStatus fieldStatus(String field, String value) {
        if (value != null && isProductField(field) && isSymptomOnly(value)) return AnswerStatus.UNKNOWN;
        return answerStatus(value);
    }

    String context(ConversationId id) {
        Step s = sessions.get(id);
        var fieldStatuses = new LinkedHashMap<String, AnswerStatus>();
        if (s != null) facts(id).forEach((key, value) -> fieldStatuses.put(key, fieldStatus(key, value)));
        return "已知信息（用户原话，保留场景与否定）：" + facts(id)
                + "；字段状态（ANSWERED 已回答、UNKNOWN 不确定、DECLINED 拒答，未列出为未回答）：" + fieldStatuses
                + "；上轮待回答字段：" + (s == null ? null : pendingField(s))
                + "；上轮实际追问：" + (s == null ? null : s.pendingQuestion())
                + "；允许字段：" + FIELDS
                + "；字段含义：area=部位，exerciseDuration=停止活动或降温后多久缓解，exerciseReaction=有无凸起疹子或风团，"
                + "exerciseHeat=非运动的其他受热场景是否泛红，productsBeforeExercise=运动前使用哪些产品，"
                + "productsUsed=当前使用的产品，productTiming=使用产品后多久出现不适，trigger=诱因或近期变化，"
                + "associated=其他伴随感受，skinType=肤质。问题正文必须与字段含义一致。";
    }

    boolean needsInitialDetail(ConversationId id) {
        Step s = sessions.get(id);
        if (s == null || !s.original().matches(".*(?:泛红|刺痛|瘙痒|红肿|皮疹).*")) return false;
        var known = facts(id);
        // 只识别尚无线索的个人不适咨询；具体询问哪个字段仍由模型选择。
        return !known.containsKey("area") && !known.containsKey("exerciseDuration")
                && !known.containsKey("productTiming") && !known.containsKey("exerciseReaction");
    }

    String validateQuestion(ConversationId id, String field) {
        if (!FIELDS.contains(field)) return "追问 field 不在允许的稳定字段中";
        String value = facts(id).get(field);
        return switch (fieldStatus(field, value)) {
            case MISSING, UNKNOWN -> null;
            case DECLINED -> "字段 " + field + " 用户已拒答，请尊重选择并取消该追问";
            case ANSWERED -> "字段 " + field + " 已有明确答案，请使用已知信息，取消重复追问";
        };
    }

    void presented(ConversationId id, ModelChatTurn.Question question, boolean explanatory) {
        Step s = sessions.get(id);
        if (s == null) return;
        // 概念问答结束后继续保留被打断的原问题。
        if (question == null && (explanatory || pendingField(s) != null)) return;
        sessions.put(id, new Step(s.original(), s.area(), s.trigger(), s.skinType(), s.associated(),
                s.duration(), s.reaction(), s.heat(), null, question == null ? State.ADVICE : State.COLLECTING,
                s.answers(), question == null ? null : question.field(), question == null ? null : question.text()));
    }
}
