package com.skincarecopilot.chat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ChatRouterTest {
    private final ChatRouter router = new ChatRouter();

    @Test
    void routesAllFourBranchesAndFactualShortQuestions() {
        assertEquals(ChatRoute.SMALL_TALK, router.route("你好，今天怎么样"));
        assertEquals(ChatRoute.PROFILE, router.route("我的肤质是什么"));
        assertEquals(ChatRoute.KNOWLEDGE, router.route("烟酰胺能祛痘吗"));
        assertEquals(ChatRoute.KNOWLEDGE, router.route("玻尿酸有用吗"));
        assertEquals(ChatRoute.KNOWLEDGE, router.route("低升糖饮食与痤疮有关系吗"));
        assertEquals(ChatRoute.COMBINED, router.route("我的肤质适合什么护肤方法"));
        assertEquals(ChatRoute.COMBINED, router.route("我有泛红，结合我的画像有什么资料"));
    }

    @Test
    void routesRecordedProfileQueriesAndPersonalSkinDescriptions() {
        for (String message : java.util.List.of("之前登记过哪些会过敏的东西", "我以前保存过什么过敏信息", "查询我记录过的过敏原"))
            assertEquals(ChatRoute.PROFILE, router.route(message), message);
        for (String message : java.util.List.of("洗完脸紧绷就能说明是干皮吗", "洁面后紧绷是什么原因", "油皮和干皮有什么区别", "我听说牛奶会长痘，是真的吗"))
            assertEquals(ChatRoute.KNOWLEDGE, router.route(message), message);
        for (String message : java.util.List.of("我是干皮，洁面怎么选", "我容易长痘，怎么选防晒", "我经常长痘，怎样选保湿霜", "我之前登记过香精过敏，现在怎么选择面霜"))
            assertEquals(ChatRoute.COMBINED, router.route(message), message);
        assertEquals(ChatRoute.SMALL_TALK, router.route("我最近在学 Java"));
    }
}
