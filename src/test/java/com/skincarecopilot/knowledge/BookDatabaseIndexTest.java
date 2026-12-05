package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;

class BookDatabaseIndexTest {
    @TempDir Path root;
    @Test void importsAndSearchesAfterSourceFilesAreRemoved() throws Exception {
        var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:books-test;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        var jdbc = new JdbcTemplate(ds);
        Path texts = root.resolve("texts"), vectors = root.resolve("vectors");
        String rel = "williams-endocrinology-14/part1/0001.txt";
        Path text = texts.resolve(rel), vector = vectors.resolve(rel + ".json");
        Files.createDirectories(text.getParent()); Files.createDirectories(vector.getParent());
        String content = "皮脂腺和雄激素相关的测试文字，用于验证书籍数据保存和重新检索。";
        Files.writeString(text, content);
        float[] embedding = new float[512]; embedding[0] = 1;
        new ObjectMapper().writeValue(vector.toFile(), new BookVectorIndex.Page(rel, BookVectorIndex.hash(content), List.of(new BookVectorIndex.Part(0, content.length(), embedding))));
        var first = new BookVectorIndex(texts, vectors, jdbc);
        assertEquals(1, first.search(embedding, 2, null, .5).size());
        Files.delete(text); Files.delete(vector);
        var restored = new BookVectorIndex(texts, vectors, jdbc);
        var hits = restored.search(embedding, 2, "williams-endocrinology-14", .5);
        assertEquals(1, hits.size());
        assertEquals(content, hits.get(0).chunk().text());
    }
}
