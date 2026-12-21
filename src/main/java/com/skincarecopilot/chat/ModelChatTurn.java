package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 模型输出协议。错误草稿不会直接进入展示与持久化历史。 */
record ModelChatTurn(String answer, Question nextQuestion) {
    record Question(String field, String text, java.util.List<String> options) {
        Question(String field, String text) { this(field, text, java.util.List.of()); }
    }
    private static final String WRITE_CLAIM = "(?:已经|已|帮你|为你).{0,8}(?:保存|登记|更新|记录).{0,12}(?:画像|过敏史|过敏原|过敏记录|档案)";
    private static final ObjectMapper JSON = new ObjectMapper().enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    static String parseFailure(Exception exception) {
        if (exception instanceof IllegalArgumentException) return exception.getMessage();
        if (exception instanceof com.fasterxml.jackson.core.io.JsonEOFException) return "JSON 未结束";
        if (exception instanceof com.fasterxml.jackson.core.JsonParseException) return "非法 JSON 语法";
        return "JSON 对象后仍有额外内容，或无法读取对象";
    }

    static ModelChatTurn parse(String raw) throws java.io.IOException {
        if (raw == null || raw.length() > 16000) throw new IllegalArgumentException("输出为空或过长");
        JsonNode root = JSON.readTree(raw);
        if (root == null || !root.isObject() || !root.path("answer").isTextual()
                || !root.has("nextQuestion")) throw new IllegalArgumentException("需输出 answer 和 nextQuestion");
        String answer = root.path("answer").asText().strip();
        if (answer.isEmpty() || answer.length() > 12000) throw new IllegalArgumentException("正文为空或过长");
        JsonNode question = root.get("nextQuestion");
        if (question.isNull()) return new ModelChatTurn(answer, null);
        if (!question.isObject() || !question.path("field").isTextual() || !question.path("text").isTextual())
            return new ModelChatTurn(answer, new Question("", ""));
        java.util.List<String> options = new java.util.ArrayList<>();
        JsonNode supplied = question.get("options");
        if (supplied != null && !supplied.isNull()) {
            if (!supplied.isArray() || supplied.size() > 3)
                return new ModelChatTurn(answer, new Question("", ""));
            for (JsonNode option : supplied) {
                if (!option.isTextual() || option.asText().isBlank() || option.asText().length() > 60)
                    return new ModelChatTurn(answer, new Question("", ""));
                options.add(option.asText().strip());
            }
        }
        return new ModelChatTurn(answer, new Question(question.path("field").asText(),
                question.path("text").asText().strip(), java.util.List.copyOf(options)));
    }

    String problem(SkinConsultation consultation, ConversationId id, boolean explanatory) {
        if (answer.matches("(?s).*" + WRITE_CLAIM + ".*"))
            return "本轮只有只读画像工具，不能声称保存或更新了画像";
        if (answer.matches("(?s).*(?:基本就能确认|就能确定).{0,35}(?:在作怪|原因|导致|造成|引起).*"))
            return "不能由产品质地或一次改善确认个人因果，只能说明可能线索";
        if (answer.contains("？") || answer.contains("?")) return "正文包含追问，请把唯一追问放在 nextQuestion";
        if (answer.contains("需要记录") || answer.contains("观察记录") || answer.contains("是否继续排查"))
            return "不要输出固定的记录或继续邀请";
        if (nextQuestion == null && answer.matches("(?s).*(?:需要更多具体细节|需要进一步了解你的情况|请补充更多信息).*"))
            return "正文宣称缺少用户细节，请提出一个影响下一步的具体 nextQuestion，或删去无用的索取信息话术";
        if (nextQuestion == null && !explanatory && consultation.needsInitialDetail(id))
            return "用户在咨询自身不适，但尚无部位或缓解情况。请先简短回应，再由你选择一个影响下一步的具体字段追问，避免直接结束";
        if (nextQuestion == null) return null;
        if (explanatory) return "本轮是解释性问题，回答后保留原进度，nextQuestion 应为 null";
        String text = nextQuestion.text();
        if (text.isBlank() || text.length() > 250 || text.lines().count() > 1
                || text.chars().filter(c -> c == '?' || c == '？').count() > 1
                || text.matches(".*(?:需要记录|观察记录|继续排查|暂不需要).*"))
            return "追问应为一个具体问题，不能是固定邀请或多个问题";
        if (nextQuestion.options().stream().anyMatch(option ->
                option.matches(".*(?:继续排查|需要记录|暂不需要|观察记录).*"))
                || nextQuestion.options().stream().distinct().count() != nextQuestion.options().size())
            return "回答选项应对应当前具体问题，不得包含固定行动按钮或重复选项";
        if (answer.contains(text)) return "正文重复了 nextQuestion";
        if (text.matches(".*(?:多久|多长时间|多长|缓解时间).*") && !text.matches(".*(?:产品|使用后|用后).*" )
                && !nextQuestion.field().equals("exerciseDuration"))
            return "问题正文询问缓解时长，field 应使用 exerciseDuration";
        if (text.matches(".*(?:凸起|风团|小疹子).*") && !nextQuestion.field().equals("exerciseReaction"))
            return "问题正文询问凸起或风团，field 应使用 exerciseReaction";
        return consultation.validateQuestion(id, nextQuestion.field());
    }

    String safeAnswer() {
        return answer.replaceAll("[^。！？\n]*" + WRITE_CLAIM + "[^。！？\n]*[。！？]?", "").replaceAll("[^。！？!?\n]*[？?]", "")
                .replaceAll("[^。！？\n]*(?:需要记录|观察记录|是否继续排查|需要更多具体细节|需要进一步了解你的情况|请补充更多信息)[^。！？\n]*[。！？]?", "").strip();
    }

    String display() {
        return nextQuestion == null ? answer : answer + "\n\n" + nextQuestion.text();
    }
}
