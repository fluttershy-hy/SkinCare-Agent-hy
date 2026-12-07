package com.skincarecopilot.product;

import java.util.Optional;
import java.util.regex.Pattern;

public final class ProductQuestionDetector {
    private static final Pattern POSSIBLE_REACTION = Pattern.compile(
            "(?:可能|怀疑).{0,12}对(.{2,80}?)(?:过敏|不耐受|有反应)");
    private static final String NAME = "([\\p{L}\\p{N} ·®™-]{2,100}?)";
    private static final Pattern PRODUCT_TYPE = Pattern.compile(
            ".*(?:面霜|润肤霜|保湿霜|特护霜|防晒霜|乳液|精华液|精华|洁面乳|洗面奶|面膜)$");
    private static final String LOOK_UP = "(?:请|你|能不能|能否|可以|帮我|帮忙|给我|联网|在线|再|重新)*(?:查找|搜索|查询|查|搜)(?:一下|一查|一搜|下|看)?";
    private static final String FORMULA = "(?:全?成分表?|配方|INCI)";
    private static final Pattern EXPLICIT_LOOKUP = Pattern.compile("(?:查|搜).{0,120}" + FORMULA, Pattern.CASE_INSENSITIVE);
    private static final Pattern OMITTED_NAME = Pattern.compile(
            "(?:查找|搜索|查询|查|搜)(?:一下|下)?(?:产品)?的?" + FORMULA + "[吗么？?！!。]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern[] QUESTIONS = {
            Pattern.compile("^" + LOOK_UP + NAME + "的?" + FORMULA + "(?:好吗|可以吗|吗)?$", Pattern.CASE_INSENSITIVE),
            Pattern.compile("^" + NAME + "(?:是否适合|适不适合|适合)(?:敏感肌|油皮|干皮|痘肌)(?:使用|用)?[吗么]?$"),
            Pattern.compile("^(?:我|脸上|身上)?(?:可以|能|适合)(?:用|使用|涂)" + NAME + "[吗么]?$"),
            Pattern.compile("^" + NAME + "(?:适合我|适合脂皮|能用吗|可以用吗|怎么样|好用吗)$"),
            Pattern.compile("^(?:帮我看看|看看|分析一下)" + NAME + "(?:的成分表?|适不适合|怎么样)?$"),
            Pattern.compile("^(?:我用的是|我用的产品是|产品(?:全名|名)是|叫做|叫)" + NAME + "$"),
            Pattern.compile("^" + NAME + "的" + FORMULA + "$", Pattern.CASE_INSENSITIVE),
    };
    // 单独补发产品名时只接受像商品名的短语，避免把整句咨询发给外部搜索服务。
    private static final Pattern GENERIC = Pattern.compile("这款|这个|那款|那个|该款|这瓶|它的|我|你|什么|怎么|推荐|适合|想|有没有|可以|如何|哪|帮|求|查|看看|使用|需要");
    private static final Pattern FOLLOW_UP = Pattern.compile(
            "(?:这款|这个|那款|那个|该)(?:产品|面膜|面霜|乳液|精华)|(?:这款|这个|那款|那个|这瓶|它|该产品)(?:的)?" + FORMULA,
            Pattern.CASE_INSENSITIVE);

    private static final Pattern RETRY = Pattern.compile("(?:为什么|怎么)(?:没|没有)查到|(?:再|重新)(?:查|搜)");

    private ProductQuestionDetector() {}

    public static Optional<String> reactionProduct(String message) {
        var matcher = POSSIBLE_REACTION.matcher(message);
        return matcher.find() ? Optional.of(matcher.group(1).strip()) : Optional.empty();
    }

    public static boolean isRetry(String message) {
        return RETRY.matcher(message).find();
    }

    public static boolean requestsLookup(String message) {
        return EXPLICIT_LOOKUP.matcher(message).find() || isRetry(message);
    }

    public static boolean isFollowUp(String message) {
        return FOLLOW_UP.matcher(message).find() || OMITTED_NAME.matcher(message).find() || isRetry(message);
    }

    public static Optional<String> exactProductName(String message) {
        if (message == null) return Optional.empty();
        for (String clause : message.strip().split("[，,。！？!?；;\\n]+")) {
            String input = clause.strip();
            for (var pattern : QUESTIONS) {
                var matcher = pattern.matcher(input);
                if (!matcher.matches()) continue;
                String name = matcher.group(1).strip();
                if (specificName(name)) return Optional.of(name);
            }
            if (specificName(input) && input.matches("[\\p{L}\\p{N} ·®™-]+")) return Optional.of(input);
        }
        return Optional.empty();
    }

    private static boolean specificName(String name) {
        return name.length() >= 6 && name.length() <= 100 && PRODUCT_TYPE.matcher(name).matches()
                && !GENERIC.matcher(name).find();
    }
}
