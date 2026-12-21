package com.skincarecopilot.chat;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkinConsultationTest {
    @Test void retainsContextAndAssociatesAnswerWithDisplayedQuestion() {
        var flow = new SkinConsultation();
        var id = new ConversationId("u", "s");
        flow.accept(id, "运动后脸颊泛红刺痛", "干皮");
        flow.presented(id, new ModelChatTurn.Question("exerciseDuration", "多久缓解？"), false);
        flow.accept(id, "休息后缓解", "干皮");
        flow.presented(id, new ModelChatTurn.Question("exerciseReaction", "有没有凸起？"), false);
        flow.accept(id, "没有凸起", "干皮");
        flow.presented(id, new ModelChatTurn.Question("exerciseHeat", "遇热是否泛红？"), false);
        flow.accept(id, "什么叫敏感肌", "干皮");
        flow.presented(id, null, true);
        assertEquals("exerciseHeat", flow.snapshot(id).pendingField());
        flow.accept(id, "热的时候也红，但不刺痛", "干皮");
        for (String text : List.of("脸颊", "休息后缓解", "没有凸起", "热的时候也红，但不刺痛"))
            assertTrue(flow.context(id).contains(text));
        assertNotNull(flow.validateQuestion(id, "area"));
        assertNull(flow.validateQuestion(id, "productsBeforeExercise"));
        assertTrue(flow.facts(new ConversationId("other", "s")).isEmpty());
    }

    @Test void permitsClarificationForUncertaintyAndConflicts() {
        var flow = new SkinConsultation();
        var id = new ConversationId("u", "s");
        flow.accept(id, "脸颊泛红", "");
        assertNotNull(flow.validateQuestion(id, "area"));
        flow.presented(id, new ModelChatTurn.Question("exerciseDuration", "多久缓解？"), false);
        flow.accept(id, "记不清", "");
        assertNull(flow.validateQuestion(id, "exerciseDuration"));
        flow.accept(id, "更正，是额头", "");
        assertNull(flow.validateQuestion(id, "area"));
        assertNotNull(flow.validateQuestion(id, "inventedField"));
    }

    @Test void migratesOldPersistedSlotsAndFacts() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var old = json.readValue("""
                {"original":"运动后泛红","area":"脸颊","trigger":"","skinType":"干皮","associated":"刺痛",
                 "duration":"休息后缓解","reaction":"没有凸起","heat":"","awaiting":"EXERCISE_HEAT","state":"COLLECTING"}
                """, SkinConsultation.Step.class);
        var flow = new SkinConsultation();
        var id = new ConversationId("u", "s");
        flow.restore(id, old);
        flow.accept(id, "热的时候也红，但不刺痛", "");
        assertEquals("脸颊", flow.facts(id).get("area"));
        assertEquals("热的时候也红，但不刺痛", flow.facts(id).get("exerciseHeat"));
    }

    @Test void pauseDoesNotConsumeThePendingAnswer() {
        var flow = new SkinConsultation();
        var id = new ConversationId("u", "pause");
        flow.accept(id, "运动后脸颊泛红刺痛", "干皮");
        flow.presented(id, new ModelChatTurn.Question("exerciseHeat", "其他受热场景是否也泛红？"), false);
        var before = flow.snapshot(id);
        flow.accept(id, "先暂停排查", "干皮");
        flow.presented(id, null, true);
        assertEquals(before, flow.snapshot(id));
        assertTrue(SkinConsultation.explanatory("牛奶一定会导致痤疮吗"));
        assertFalse(SkinConsultation.explanatory("为什么运动后皮肤泛红刺痛"));
    }

    @Test void urgentNegationIsPreserved() {
        var flow = new SkinConsultation();
        assertTrue(flow.urgent("泛红并且呼吸困难"));
        assertFalse(flow.urgent("泛红，没有呼吸困难"));
    }
    @org.junit.jupiter.api.Test void distinguishesProductAnswersFromSymptomsUncertaintyAndRefusal() {
        var consultation = new SkinConsultation();
        var id = new ConversationId("u", "products");
        var question = new ModelChatTurn.Question("productsUsed", "用了哪些护肤品？");
        consultation.accept(id, "运动后脸颊泛红", "");
        consultation.presented(id, question, false);
        consultation.accept(id, "休息后泛红缓解", "");
        org.junit.jupiter.api.Assertions.assertEquals("productsUsed", consultation.snapshot(id).pendingField());
        org.junit.jupiter.api.Assertions.assertNull(consultation.facts(id).get("productsUsed"));
        consultation.accept(id, "想不起来", "");
        org.junit.jupiter.api.Assertions.assertNull(consultation.validateQuestion(id, "productsUsed"));
        consultation.presented(id, question, false);
        consultation.accept(id, "不方便透露", "");
        org.junit.jupiter.api.Assertions.assertTrue(consultation.validateQuestion(id, "productsUsed").contains("已拒答"));
    }
}
