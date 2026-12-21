package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class KnowledgeService {
    public static final String MODEL = "bge-small-zh-v1.5-q";
    public static final double MIN_SCORE = 0.75;
    private final EmbeddingModel model;
    private final java.util.concurrent.ConcurrentMap<String, float[]> bookVectors = new java.util.concurrent.ConcurrentHashMap<>();
    private final BookPageSearch bookPages;
    private final LocalReranker reranker;
    private final BookVectorIndex bookIndex;
    private final QdrantKnowledgeIndex remote;
    private final InMemoryEmbeddingStore<KnowledgeChunk> store = new InMemoryEmbeddingStore<>();
    private final List<KnowledgeEntry> entries;
    private final int chunkCount;
    private final List<KnowledgeChunk> curatedChunks;

    @Autowired
    public KnowledgeService(ObjectMapper json, org.springframework.jdbc.core.JdbcTemplate jdbc,
            @org.springframework.beans.factory.annotation.Value("${SKINCARE_BOOK_TEXT_DIR:data/book-text}") String bookTextDir,
            @org.springframework.beans.factory.annotation.Value("${SKINCARE_BOOK_VECTOR_DIR:data/book-vectors}") String bookVectorDir,
            @org.springframework.beans.factory.annotation.Value("${SKINCARE_RERANK_MODEL:}") String rerankModel,
            @org.springframework.beans.factory.annotation.Value("${SKINCARE_RERANK_TOKENIZER:}") String rerankTokenizer,
            @org.springframework.beans.factory.annotation.Value("${SKINCARE_RERANK_AUTO:true}") boolean rerankAuto,
            @org.springframework.beans.factory.annotation.Value("${skincare.vector.backend:qdrant}") String backend,
            @org.springframework.beans.factory.annotation.Value("${skincare.qdrant.url:http://localhost:6333}") String qdrantUrl,
            @org.springframework.beans.factory.annotation.Value("${skincare.qdrant.api-key:}") String qdrantKey,
            @org.springframework.beans.factory.annotation.Value("${skincare.qdrant.alias:skincare_knowledge}") String alias) throws IOException {
        this(loadEntries(json), new BgeSmallZhV15QuantizedEmbeddingModel(Runnable::run),
                new BookPageSearch(java.nio.file.Path.of(bookTextDir)),
                new BookVectorIndex(java.nio.file.Path.of(bookTextDir), java.nio.file.Path.of(bookVectorDir), jdbc),
                rerankModel, rerankTokenizer, rerankAuto,remote(backend,jdbc,json,qdrantUrl,qdrantKey,alias));
    }

    KnowledgeService(List<KnowledgeEntry> entries, EmbeddingModel model) {
        this(entries, model, new BookPageSearch(java.nio.file.Path.of("/nonexistent-skincare-test-data")),
                new BookVectorIndex(java.nio.file.Path.of("/nonexistent-skincare-test-data"), java.nio.file.Path.of("/nonexistent-skincare-test-vectors")), "", "", false,null);
    }

    private KnowledgeService(List<KnowledgeEntry> entries, EmbeddingModel model, BookPageSearch bookPages, BookVectorIndex bookIndex,
                             String rerankModel, String rerankTokenizer, boolean rerankAuto,QdrantKnowledgeIndex remote) {
        this.remote=remote;
        this.bookPages = bookPages;
        this.reranker = new LocalReranker(rerankModel, rerankTokenizer, rerankAuto);
        this.bookIndex = bookIndex;
        this.entries = List.copyOf(entries);
        this.model = model;
        List<KnowledgeChunk> chunks = KnowledgeImporter.split(entries);
        this.curatedChunks = List.copyOf(chunks);
        // Small curated corpus: serial embedding bounds CPU use, with no remote API or chat key.
        for (KnowledgeChunk chunk : remote==null?chunks:List.<KnowledgeChunk>of()) {
            store.add(chunk.id(), model.embed(chunk.text()).content(), chunk);
        }
        this.chunkCount = chunks.size();
    }

    private static QdrantKnowledgeIndex remote(String backend,org.springframework.jdbc.core.JdbcTemplate jdbc,ObjectMapper json,String url,String key,String alias) {
        if(backend.equals("local"))return null;
        if(!backend.equals("qdrant"))throw new IllegalArgumentException("知识索引模式须为qdrant或local");
        return new QdrantKnowledgeIndex(new QdrantClient(url,key,json),new KnowledgeIndexRepository(jdbc,alias));
    }
    public java.util.Map<String,Object> indexStatus() {return remote==null?java.util.Map.of("backend","local","ready",true):remote.status();}
    static List<KnowledgeEntry> loadEntries(ObjectMapper json) throws IOException {
        try (InputStream input = new ClassPathResource("knowledge/entries.json").getInputStream()) {
            var web = KnowledgeImporter.read(json, input);
            try (InputStream books = new ClassPathResource("knowledge/books.json").getInputStream()) {
                var combined = new java.util.ArrayList<>(web);
                combined.addAll(KnowledgeImporter.read(json, books));
                if (combined.stream().map(KnowledgeEntry::id).distinct().count() != combined.size())
                    throw new IllegalArgumentException("网页和书籍知识条目 ID 重复");
                return List.copyOf(combined);
            }
        }
    }

    public Catalog catalog() {
        return new Catalog(MODEL, 512, KnowledgeImporter.CHUNK_SIZE, KnowledgeImporter.OVERLAP,
                MIN_SCORE, entries.size(), chunkCount, entries);
    }

    public SearchResult search(String query, int topK) {
        if (query == null || query.isBlank() || query.length() > 500) {
            throw new IllegalArgumentException("检索内容需为 1～500 字符");
        }
        if (topK < 1 || topK > 5) {
            throw new IllegalArgumentException("topK 必须为 1～5");
        }
        String normalized = query.strip();
        if (chunkCount == 0 && remote==null) {
            return new SearchResult(normalized, MODEL, MIN_SCORE, List.of());
        }
        String expanded = HybridRetrieval.expand(normalized);
        var embedding = model.embed("为这个句子生成表示以用于检索相关文章：" + expanded).content();
        var semantic = new java.util.ArrayList<SearchHit>();
        var corpus = new java.util.ArrayList<KnowledgeChunk>();
        if(remote!=null) {
            var snapshot=remote.snapshot();
            semantic.addAll(remote.semantic(snapshot,embedding.vector(),25));corpus.addAll(snapshot.chunks());
        }else {
            var matches = store.search(EmbeddingSearchRequest.builder().queryEmbedding(embedding).maxResults(25).minScore(0.60).build()).matches();
            semantic.addAll(matches.stream().map(match -> new SearchHit(match.score(), match.embedded())).toList());
            semantic.addAll(bookIndex.search(embedding.vector(),25,null,0.60));corpus.addAll(curatedChunks);corpus.addAll(bookIndex.chunks());
        }
        semantic.sort(java.util.Comparator.comparingDouble(SearchHit::score).reversed());
        var lexical = HybridRetrieval.bm25(expanded, corpus, 25);
        var candidates = HybridRetrieval.fuse(lexical, semantic, 25).stream()
                .filter(hit -> !hit.chunk().text().matches("(?is).*\\d+(?:\\.\\d+)?\\s*(?:mg|毫克|微克|μg)\\b.*"))
                .toList();
        // BGE 的语义相似度作为本地重排分数；低分片段不进入模型上下文。
        var reranked = reranker.available() ? reranker.rerank(normalized, candidates, topK, 0.10)
                : rankBookPages(normalized, candidates, topK, MIN_SCORE);
        return new SearchResult(normalized, reranker.available() ? "bge-reranker-base" : MODEL, reranker.available() ? 0.10 : MIN_SCORE, reranked);
    }

    public List<SearchHit> acneCare() {
        return entries.stream().filter(e -> e.id().equals("aad-acne-gentle-skin-care"))
                .map(e -> new SearchHit(1.0, KnowledgeImporter.split(List.of(e)).get(0))).toList();
    }

    public List<SearchHit> searchEndocrinology(String query, int limit) {
        String expanded = query;
        if (query.matches(".*(痤疮|长痘|出油|月经|经期).*")) expanded = "雄激素 皮脂腺 皮脂分泌 痤疮";
        var results = new java.util.ArrayList<SearchHit>();
        if (query.matches(".*(痤疮|长痘|出油|月经|经期).*")) {
            entries.stream().filter(e -> e.id().equals("book-williams-androgen-sebum"))
                    .findFirst().ifPresent(e -> results.add(new SearchHit(1.0, KnowledgeImporter.split(List.of(e)).get(0))));
        }
        int remaining = Math.max(0, limit - results.size());
        if (remaining > 0) {
            float[] queryVector = model.embed("为这个句子生成表示以用于检索相关文章：" + expanded).content().vector();
            var vectorHits = remote==null?bookIndex.search(queryVector, remaining, "williams-endocrinology-14", 0.68):remote.books(remote.snapshot(),queryVector,remaining,"williams-endocrinology-14",0.68);
            results.addAll(vectorHits);
            if (vectorHits.isEmpty()&&remote==null) results.addAll(rankBookPages(expanded, bookPages.search(expanded, 30, "williams-endocrinology-14"), remaining, 0.68));
        }
        return results.stream().limit(limit).toList();
    }

    private List<SearchHit> rankBookPages(String query, List<SearchHit> candidates, int limit) {
        return rankBookPages(query, candidates, limit, MIN_SCORE);
    }

    private List<SearchHit> rankBookPages(String query, List<SearchHit> candidates, int limit, double minimumScore) {
        if (limit <= 0 || candidates.isEmpty()) return List.of();
        float[] q = model.embed("为这个句子生成表示以用于检索相关文章：" + query).content().vector();
        var ranked = new java.util.ArrayList<SearchHit>();
        for (var candidate : candidates) {
            var chunk = candidate.chunk();
            String key = chunk.id() + ":" + chunk.start() + ":" + chunk.text().hashCode();
            float[] vector = bookVectors.computeIfAbsent(key, unused -> model.embed(chunk.text()).content().vector());
            double dot = 0, qnorm = 0, vnorm = 0;
            for (int i = 0; i < q.length && i < vector.length; i++) {
                dot += q[i] * vector[i]; qnorm += q[i] * q[i]; vnorm += vector[i] * vector[i];
            }
            double score = qnorm == 0 || vnorm == 0 ? 0 : dot / Math.sqrt(qnorm * vnorm);
            score = (score + 1.0) / 2.0;
            if (score >= minimumScore) ranked.add(new SearchHit(score, chunk));
        }
        ranked.sort(java.util.Comparator.comparingDouble(SearchHit::score).reversed());
        return ranked.stream().limit(limit).toList();
    }

    @jakarta.annotation.PreDestroy
    public void close() { reranker.close(); }

    public record Catalog(String model, int dimensions, int chunkSize, int overlap, double minScore,
                          int entryCount, int chunkCount, List<KnowledgeEntry> entries) {
    }

    public record SearchHit(double score, KnowledgeChunk chunk) {
    }

    public record SearchResult(String query, String model, double minScore, List<SearchHit> matches) {
    }
}
