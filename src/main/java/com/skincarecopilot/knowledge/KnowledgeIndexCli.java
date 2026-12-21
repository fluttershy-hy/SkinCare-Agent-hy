package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.storage.DatabaseSettings;
import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import java.nio.file.Path;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** 离线构建，复用已有书籍向量，不调用付费模型；线上只读发布完成的Qdrant版本。 */
public class KnowledgeIndexCli {
    public static void main(String[] args) throws Exception {
        var settings=DatabaseSettings.target();var ds=settings.dataSource();DatabaseSettings.initialize(ds);var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper();
        String alias=DatabaseSettings.setting("SKINCARE_QDRANT_ALIAS","skincare_knowledge");
        var client=new QdrantClient(DatabaseSettings.setting("SKINCARE_QDRANT_URL","http://localhost:6333"),DatabaseSettings.setting("SKINCARE_QDRANT_API_KEY",""),json);
        var repository=new KnowledgeIndexRepository(jdbc,alias);
        if(args.length>0&&args[0].equals("status")){System.out.println(json.writerWithDefaultPrettyPrinter().writeValueAsString(repository.status()));return;}
        var model=new BgeSmallZhV15QuantizedEmbeddingModel(Runnable::run);var points=new ArrayList<KnowledgeIndexPublisher.Point>();
        for(var c:KnowledgeImporter.split(KnowledgeService.loadEntries(json)))points.add(new KnowledgeIndexPublisher.Point(c,model.embed(c.text()).content().vector(),"curated"));
        Path text=Path.of(DatabaseSettings.setting("SKINCARE_BOOK_TEXT_DIR","data/book-text")),vectors=Path.of(DatabaseSettings.setting("SKINCARE_BOOK_VECTOR_DIR","data/book-vectors"));
        int curated=points.size();var books=new BookVectorIndex(text,vectors,jdbc).indexed();
        long expected=0;int pages=0;
        for(String raw:jdbc.queryForList("SELECT vector_json FROM book_page_index",String.class)){expected+=json.readTree(raw).path("parts").size();pages++;}
        if(expected!=books.size())throw new IllegalStateException("旧书籍索引存在未读取的片段，请先核对；预期="+expected+"，实际="+books.size());
        for(var p:books)points.add(new KnowledgeIndexPublisher.Point(p.chunk(),p.vector(),p.collection()));
        var report=new KnowledgeIndexPublisher(client,repository,json,alias).publish(points);
        System.out.println(json.writerWithDefaultPrettyPrinter().writeValueAsString(java.util.Map.of("publication",report,"sourcePages",pages,"bookChunks",books.size(),"curatedChunks",curated,"coverageChecked",true)));
    }
}
