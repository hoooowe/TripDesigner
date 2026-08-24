package com.tripdesigner.knowledge.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.knowledge.chunker.Chunker;
import com.tripdesigner.knowledge.embedding.EmbeddingService;
import com.tripdesigner.knowledge.embedding.EmbeddingServiceFactory;
import com.tripdesigner.knowledge.infrastructure.mapper.KnowledgeChunkMapper;
import com.tripdesigner.knowledge.infrastructure.po.KnowledgeChunkPO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Writes embedded knowledge chunks to the canonical kb_knowledge_chunks table. */
@Service
@RequiredArgsConstructor
public class KnowledgeVectorWriter {

    public static final String INDEX_VERSION_KEY = "kb:rag:index-version";

    private final EmbeddingServiceFactory embeddingServiceFactory;
    private final KnowledgeChunkMapper mapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final StringRedisTemplate redisTemplate;

    public int append(String entityType, Long entityId, String source,
                      List<Chunker.ChunkResult> chunks, List<Map<String, Object>> metadata) {
        PreparedChunks prepared = prepare(entityType, entityId, source, chunks, metadata);
        Integer inserted = transactionTemplate.execute(status -> insertPrepared(prepared));
        int result = inserted != null ? inserted : 0;
        if (result > 0) {
            invalidateSearchCache();
        }
        return result;
    }

    public int replaceEntity(String entityType, Long entityId, String source,
                             List<Chunker.ChunkResult> chunks, List<Map<String, Object>> metadata) {
        PreparedChunks prepared = prepare(entityType, entityId, source, chunks, metadata);
        Integer inserted = transactionTemplate.execute(status -> {
            mapper.delete(Wrappers.<KnowledgeChunkPO>lambdaQuery()
                    .eq(KnowledgeChunkPO::getEntityType, entityType)
                    .eq(KnowledgeChunkPO::getEntityId, entityId));
            return insertPrepared(prepared);
        });
        invalidateSearchCache();
        return inserted != null ? inserted : 0;
    }

    private PreparedChunks prepare(String entityType, Long entityId, String source,
                                   List<Chunker.ChunkResult> chunks,
                                   List<Map<String, Object>> metadata) {
        if (chunks.size() != metadata.size()) {
            throw new IllegalArgumentException("chunk metadata count mismatch");
        }
        EmbeddingService embeddingService = embeddingServiceFactory.getEmbeddingService();
        List<float[]> embeddings = embeddingService.embedBatch(
                chunks.stream().map(Chunker.ChunkResult::content).toList());
        if (embeddings.size() != chunks.size()) {
            throw new IllegalStateException("embedding provider returned an unexpected result count");
        }

        List<PreparedChunk> prepared = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            float[] embedding = embeddings.get(i);
            if (embedding == null || embedding.length != embeddingService.getDimensions()) {
                throw new IllegalStateException("embedding dimensions mismatch: expected "
                        + embeddingService.getDimensions() + ", got "
                        + (embedding == null ? 0 : embedding.length));
            }
            Chunker.ChunkResult chunk = chunks.get(i);
            KnowledgeChunkPO po = new KnowledgeChunkPO();
            po.setEntityType(entityType);
            po.setEntityId(entityId != null ? entityId : -1L);
            po.setChunkType(chunk.chunkType());
            po.setChunkIndex(chunk.chunkIndex());
            po.setTitle(chunk.title());
            po.setContent(chunk.content());
            po.setContentHash(sha256(chunk.content()));
            po.setMetadata(writeJson(metadata.get(i)));
            po.setLanguage(String.valueOf(metadata.get(i).getOrDefault("language", "zh")));
            po.setTokenCount(chunk.tokenCount());
            po.setSource(source != null ? source : "UNKNOWN");
            Object sourceId = metadata.get(i).get("source_id");
            po.setSourceId(sourceId != null ? sourceId.toString() : null);
            po.setVersion(0);
            prepared.add(new PreparedChunk(po, toPgVector(embedding)));
        }
        return new PreparedChunks(prepared);
    }

    private int insertPrepared(PreparedChunks prepared) {
        int inserted = 0;
        for (PreparedChunk chunk : prepared.chunks()) {
            inserted += mapper.insertWithEmbedding(chunk.po(), chunk.embedding());
        }
        return inserted;
    }

    private String writeJson(Map<String, Object> metadata) {
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("knowledge metadata is not serializable", e);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String toPgVector(float[] vector) {
        StringBuilder value = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) value.append(',');
            value.append(vector[i]);
        }
        return value.append(']').toString();
    }

    private void invalidateSearchCache() {
        try {
            redisTemplate.opsForValue().increment(INDEX_VERSION_KEY);
        } catch (Exception ignored) {
            // Retrieval remains correct once existing cache entries expire if Redis is unavailable.
        }
    }

    private record PreparedChunk(KnowledgeChunkPO po, String embedding) {}
    private record PreparedChunks(List<PreparedChunk> chunks) {}
}
