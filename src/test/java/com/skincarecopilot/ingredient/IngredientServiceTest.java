package com.skincarecopilot.ingredient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.product.ProductIngredientStore;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class IngredientServiceTest {
    private final ProfileService profiles = mock(ProfileService.class);
    private final KnowledgeService knowledge = mock(KnowledgeService.class);
    private final CreatorArticleService articles = mock(CreatorArticleService.class);
    private final ProductIngredientStore products = mock(ProductIngredientStore.class);
    private final IngredientEvidenceService evidence = new IngredientEvidenceService();
    private final IngredientService service = new IngredientService(profiles, new ProductAnalysisPlanner(),
            new ProductEvidenceSelector(knowledge), new ProductAnswerValidator(), articles, products, evidence,
            new ObjectMapper(), "", "https://example.test", "unused");

    IngredientServiceTest() {
        when(profiles.find("demo")).thenReturn(Optional.empty());
        when(articles.related(anyString())).thenReturn(List.of());
        when(knowledge.search(anyString(), eq(5)))
                .thenReturn(new KnowledgeService.SearchResult("test", "test", 0.75, List.of()));
    }

    @Test
    void enforcesConfirmedAliasHitEvenWithoutModel() {
        var response = service.analyze(new IngredientRequest("demo",
                new IngredientRequest.Product("A", "水、Parfum、甘油"),
                new IngredientRequest.Product("B", "水、甘油"), "敏感肌", "保湿",
                List.of("香精"), true, "两款有什么区别？"));
        assertEquals(1, response.allergyAlerts().size());
        assertEquals("A", response.allergyAlerts().get(0).product());
        assertEquals(2, response.allergyAlerts().get(0).position());
        assertTrue(response.answer().startsWith("已确认过敏成分命中"));
        assertEquals(2, response.products().size());
        assertTrue(response.answer().contains("不能把它当作经过校验的可用选择"));
    }

    @Test
    void appliesConfirmedProfileAllergensWithoutReenteringThem() {
        when(profiles.find("demo")).thenReturn(Optional.of(new com.skincarecopilot.profile.Profile("demo", "干皮", List.of("香精"))));
        var result = service.analyze(new IngredientRequest("demo", new IngredientRequest.Product("A", "水、Parfum、甘油"),
                null, null, null, List.of(), false, "适合我吗"));
        assertEquals("AVOID_CONFIRMED_MATCH", result.assessment().decision());
        assertEquals(1, result.allergyAlerts().size());
        assertEquals("Parfum", result.allergyAlerts().get(0).matchedIngredient());
        assertTrue(result.answer().startsWith("已确认过敏成分命中"));
        verify(profiles, never()).saveConfirmed(anyString(), any());
    }

    @Test
    void ordinaryFoodAllergyIsNotInferredAsAFragranceAllergy() {
        when(profiles.find("demo")).thenReturn(Optional.of(
                new com.skincarecopilot.profile.Profile("demo", "干皮", List.of("海鲜"))));
        var result = service.analyze(new IngredientRequest("demo", new IngredientRequest.Product("A", "水、Parfum、甘油"),
                null, null, "保湿", List.of(), false, "适合我吗", "面部", "稳定", false));
        assertTrue(result.allergyAlerts().isEmpty());
        assertNotEquals("AVOID_CONFIRMED_MATCH", result.assessment().decision());
        verify(profiles, never()).saveConfirmed(anyString(), any());
    }

    @Test
    void combinesStoredAndExplicitCurrentAllergiesWithoutChangingTheProfile() {
        when(profiles.find("demo")).thenReturn(Optional.of(
                new com.skincarecopilot.profile.Profile("demo", "干皮", List.of("香精"))));
        var result = service.analyze(new IngredientRequest("demo", new IngredientRequest.Product("A", "水、Parfum、甘油"),
                null, null, "保湿", List.of("甘油"), true, "适合我吗", "面部", "稳定", false));
        assertEquals("AVOID_CONFIRMED_MATCH", result.assessment().decision());
        assertEquals(java.util.Set.of("Parfum", "甘油"), result.allergyAlerts().stream()
                .map(alert -> alert.matchedIngredient()).collect(java.util.stream.Collectors.toSet()));
        verify(profiles, never()).saveConfirmed(anyString(), any());
    }

    @Test
    void refusesUnconfirmedAllergyInput() {
        var request = new IngredientRequest("demo", new IngredientRequest.Product("A", "香精"),
                null, null, null, List.of("香精"), false, "能用吗？");
        assertThrows(IllegalArgumentException.class, () -> service.analyze(request));
        verify(knowledge, never()).search(anyString(), anyInt());
    }

    @Test
    void acceptsStructuredContextButRejectsInventedStates() {
        var valid = new IngredientRequest("demo", new IngredientRequest.Product("A", "水、甘油"),
                null, "油性", "保湿", List.of(), false, "可以用吗？", "面部", "稳定", true);
        var response = service.analyze(valid);
        assertTrue(response.answer().contains("资料不足"));
        var invalid = new IngredientRequest("demo", valid.first(), null, "油性", "保湿",
                List.of(), false, "可以用吗？", "T区一定不能用", "稳定", true);
        assertThrows(IllegalArgumentException.class, () -> service.analyze(invalid));
    }

    @Test
    void asksForMissingStateAndPausesWhenUserReportsCurrentDiscomfort() {
        var product = new IngredientRequest.Product("示例面膜", "水、甘油、香精");
        var unknown = service.analyze(new IngredientRequest("demo", product, null,
                "敏感肌", "保湿", List.of(), false, "这款适合敏感肌吗？"));
        assertEquals("ASK_CURRENT_STATE", unknown.assessment().decision());
        assertTrue(unknown.assessment().nextQuestion().contains("什么部位"));
        assertEquals(1, unknown.assessment().nextQuestion().chars().filter(c -> c == '？').count());

        var uncomfortable = service.analyze(new IngredientRequest("demo", product, null,
                "敏感肌", "保湿", List.of(), false, "我现在脸上泛红刺痛，这款能用吗？"));
        assertEquals("PAUSE_DURING_DISCOMFORT", uncomfortable.assessment().decision());
        assertTrue(uncomfortable.answer().startsWith("你提到现在正在泛红或不适"));
    }

    @Test
    void savesOnlyExplicitlyConfirmedCompleteProductList() {
        var product = new IngredientRequest.Product("虚构面霜", "水、甘油");
        service.analyze(new IngredientRequest("demo", product, null, null, null,
                List.of(), false, "保湿吗？"));
        verify(products, never()).saveUserConfirmed(anyString(), anyString(), anyString());
        service.analyze(new IngredientRequest("demo", product, null, null, null,
                List.of(), false, "保湿吗？", "面部", "稳定", null, true));
        verify(products).saveUserConfirmed("demo", "虚构面霜", "水、甘油");
    }
}
