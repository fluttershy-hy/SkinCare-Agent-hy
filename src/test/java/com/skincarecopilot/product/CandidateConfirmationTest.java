package com.skincarecopilot.product;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;

class CandidateConfirmationTest {
    @Test void savesOnlyAfterConfirmationAndKeepsItsWebSource() {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:candidate-test;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(db);
        var store = new ProductIngredientStore(new JdbcTemplate(db));
        var controller = new SavedProductController(store);
        var unconfirmed = new SavedProductController.Candidate("示例面霜", "水、甘油", "https://example.org/product", false);
        assertThrows(IllegalArgumentException.class, () -> controller.saveCandidate("user-a", unconfirmed));
        assertTrue(store.list("user-a").isEmpty());
        controller.saveCandidate("user-a", new SavedProductController.Candidate("示例面霜", "水、甘油", "https://example.org/product", true));
        var product = store.find("user-a", "示例面霜").orElseThrow();
        assertEquals("用户确认的网页候选", product.sourceLabel());
        assertEquals("https://example.org/product", product.sourceUrl());
        assertTrue(store.list("user-b").isEmpty());
    }
}
