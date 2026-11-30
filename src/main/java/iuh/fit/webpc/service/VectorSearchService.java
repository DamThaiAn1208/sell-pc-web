package iuh.fit.webpc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.entity.ProductEmbedding;
import iuh.fit.webpc.repository.ProductEmbeddingRepository;
import iuh.fit.webpc.repository.ProductRepository;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Vector Database & Semantic Search engine backed by MariaDB (product_embeddings)
 * and an in-memory cosine similarity index.
 *
 * Supports Google Gemini Embedding API (text-embedding-004, free tier) with automatic
 * fallback to the built-in 256-dimensional Vietnamese/English PC domain semantic vectorizer.
 */
@Service
public class VectorSearchService {
    private static final Logger log = LoggerFactory.getLogger(VectorSearchService.class);
    public static final String LOCAL_MODEL = "local:pc-semantic-v1";
    public static final int LOCAL_DIMENSIONS = 256;
    private static final int CONCEPT_DIMENSIONS = 32;
    private static final double MIN_SEMANTIC_SCORE = 0.23;

    private final ProductEmbeddingRepository embeddings;
    private final ProductRepository products;
    private final TransactionTemplate tx;
    private final TransactionTemplate newWriteTx;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    private final String geminiApiKey;
    private final String geminiModel;

    /** In-memory vector index mirrored from database table product_embeddings. */
    private final Map<Long, CachedVector> vectorIndex = new ConcurrentHashMap<>();

    /** Bounded LRU cache for query vectors to avoid redundant API calls. */
    private final Map<String, float[]> queryCache = Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
                    return size() > 200;
                }
            });

    public record CachedVector(Long productId, String modelName, String contentHash, float[] vector) {}
    public record ScoredProduct(Product product, double score, int matchPercent) {}
    public record VectorStats(String activeModel, boolean geminiConfigured, long indexedCount, long totalProducts, int dimensions) {}

    public VectorSearchService(ProductEmbeddingRepository embeddings,
                               ProductRepository products,
                               PlatformTransactionManager transactionManager,
                               @Value("${app.ai.gemini.api-key:}") String geminiApiKey,
                               @Value("${app.ai.gemini.embedding-model:text-embedding-004}") String geminiModel) {
        this.embeddings = embeddings;
        this.products = products;
        this.tx = new TransactionTemplate(transactionManager);
        this.newWriteTx = new TransactionTemplate(transactionManager);
        this.newWriteTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.geminiApiKey = geminiApiKey == null ? "" : geminiApiKey.trim();
        this.geminiModel = (geminiModel == null || geminiModel.isBlank()) ? "text-embedding-004" : geminiModel.trim();
    }

    private void runWrite(Runnable action) {
        TransactionTemplate template = TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? newWriteTx : tx;
        template.executeWithoutResult(status -> action.run());
    }

    public boolean isGeminiConfigured() {
        return !geminiApiKey.isBlank();
    }

    public String activeModelName() {
        return isGeminiConfigured() ? "gemini:" + geminiModel : LOCAL_MODEL;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initializeIndexOnStartup() {
        try {
            loadFromDatabase();
            List<Product> all = tx.execute(status -> products.findAll());
            if (all != null && !all.isEmpty()) {
                ensureIndexed(all);
            }
            log.info("PCSPACE Vector DB initialized: {} vectors in index (model: {}).",
                    vectorIndex.size(), activeModelName());
        } catch (Exception ex) {
            log.warn("Could not pre-warm vector index at startup: {}", ex.getMessage());
        }
    }

    private void loadFromDatabase() {
        List<ProductEmbedding> stored = tx.execute(status -> embeddings.findAll());
        if (stored == null) return;
        for (ProductEmbedding row : stored) {
            float[] vec = parseVectorJson(row.getEmbeddingJson());
            if (vec.length > 0) {
                vectorIndex.put(row.getProductId(),
                        new CachedVector(row.getProductId(), row.getModelName(), row.getContentHash(), vec));
            }
        }
    }

    /** Rebuilds all product embeddings in the database and refreshes the in-memory index. */
    public int reindexAll() {
        List<Product> all = tx.execute(status -> products.findAll());
        if (all == null) return 0;
        vectorIndex.clear();
        queryCache.clear();
        runWrite(embeddings::deleteAllInBatch);
        ensureIndexed(all);
        return vectorIndex.size();
    }

    /** Indexes or updates a single product in MariaDB and the in-memory vector store. */
    public void indexProduct(Product product) {
        if (product == null || product.getId() == null) return;
        ensureIndexed(List.of(product));
    }

    /** Removes a deleted product's vector from the in-memory index and database. */
    public void removeProduct(Long productId) {
        if (productId == null) return;
        vectorIndex.remove(productId);
        runWrite(() -> embeddings.findById(productId).ifPresent(embeddings::delete));
    }

    /** Ensures all given products have up-to-date vectors in both MariaDB and memory. */
    public void ensureIndexed(Collection<Product> candidates) {
        if (candidates == null || candidates.isEmpty()) return;
        String targetModel = activeModelName();
        List<Product> toUpdate = new ArrayList<>();
        for (Product p : candidates) {
            if (p == null || p.getId() == null) continue;
            String hash = sha256(buildProductSemanticDocument(p));
            CachedVector cached = vectorIndex.get(p.getId());
            if (cached == null || !Objects.equals(cached.contentHash(), hash)
                    || (!Objects.equals(cached.modelName(), targetModel) && !(isGeminiConfigured() && cached.modelName().equals(LOCAL_MODEL)))) {
                toUpdate.add(p);
            }
        }
        if (toUpdate.isEmpty()) return;

        // Load any existing DB records first if memory was empty
        if (vectorIndex.isEmpty()) {
            loadFromDatabase();
        }

        List<ProductEmbedding> rowsToSave = new ArrayList<>();
        for (Product p : toUpdate) {
            String doc = buildProductSemanticDocument(p);
            String hash = sha256(doc);
            CachedVector cached = vectorIndex.get(p.getId());
            if (cached != null && Objects.equals(cached.contentHash(), hash)) {
                continue;
            }
            EmbeddingResult computed = computeEmbedding(doc, true);
            CachedVector cv = new CachedVector(p.getId(), computed.modelName(), hash, computed.vector());
            vectorIndex.put(p.getId(), cv);

            ProductEmbedding entity = new ProductEmbedding();
            entity.setProductId(p.getId());
            entity.setModelName(computed.modelName());
            entity.setDimensions(computed.vector().length);
            entity.setContentHash(hash);
            entity.setEmbeddingJson(formatVectorJson(computed.vector()));
            entity.setUpdatedAt(LocalDateTime.now());
            rowsToSave.add(entity);
        }

        if (!rowsToSave.isEmpty()) {
            try {
                runWrite(() -> embeddings.saveAllAndFlush(rowsToSave));
            } catch (Exception ex) {
                log.debug("Could not persist product embeddings batch: {}", ex.getMessage());
            }
        }
    }

    /**
     * Performs hybrid semantic vector search over the candidate products.
     * Combines vector cosine similarity with lexical & concept matching so both
     * natural language queries ("máy chơi game mượt", "ổ cứng tốc độ cao làm đồ họa")
     * and exact model searches ("7800X3D", "Samsung 990") return accurate results.
     */
    public List<ScoredProduct> search(String rawQuery, Collection<Product> candidates) {
        if (rawQuery == null || rawQuery.isBlank() || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        ensureIndexed(candidates);

        String query = rawQuery.trim();
        EmbeddingResult queryEmb = computeQueryEmbedding(query);
        float[] localQueryVec = null;

        Set<Integer> queryHardwareTypes = detectExplicitHardwareTypes(query);
        List<ScoredProduct> results = new ArrayList<>();

        for (Product product : candidates) {
            CachedVector cached = vectorIndex.get(product.getId());
            float[] prodVec = cached != null ? cached.vector() : null;

            // Ensure vector dimension compatibility (e.g. if fallback triggered mid-flight)
            float[] qVec = queryEmb.vector();
            if (prodVec == null || prodVec.length != qVec.length) {
                if (localQueryVec == null) {
                    localQueryVec = computeLocalEmbedding(query, false);
                }
                qVec = localQueryVec;
                prodVec = computeLocalEmbedding(buildProductSemanticDocument(product), true);
            }

            double cosine = Math.max(0.0, cosineSimilarity(qVec, prodVec));
            double lexical = lexicalMatchScore(query, product);

            // If user explicitly asked for a specific hardware type (e.g. "ổ cứng", "ram", "card màn hình", "cpu"),
            // penalize products belonging to a completely different hardware category.
            double categoryAlignment = 1.0;
            if (!queryHardwareTypes.isEmpty()) {
                int prodType = detectProductHardwareType(product);
                if (prodType >= 0 && !queryHardwareTypes.contains(prodType)) {
                    categoryAlignment = 0.42;
                } else if (prodType >= 0 && queryHardwareTypes.contains(prodType)) {
                    cosine = Math.min(1.0, cosine + 0.12);
                }
            }

            double combined = (cosine * 0.82 + lexical * 0.18) * categoryAlignment;
            if (lexical >= 0.65) {
                combined = Math.max(combined, 0.78 + lexical * 0.20);
            }

            if (combined >= MIN_SEMANTIC_SCORE) {
                int percent = (int) Math.round(Math.min(99.0, Math.max(25.0, combined * 100.0)));
                results.add(new ScoredProduct(product, combined, percent));
            }
        }

        results.sort(Comparator.comparingDouble(ScoredProduct::score).reversed()
                .thenComparing(sp -> sp.product().getId(), Comparator.reverseOrder()));
        return results;
    }

    /** Finds products most semantically similar to the given product using vector cosine similarity. */
    public List<ScoredProduct> findSimilarProducts(Product source, Collection<Product> candidates, int limit) {
        if (source == null || source.getId() == null || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<Product> all = new ArrayList<>(candidates.size() + 1);
        all.add(source);
        all.addAll(candidates);
        ensureIndexed(all);

        CachedVector sourceVec = vectorIndex.get(source.getId());
        if (sourceVec == null) return List.of();

        List<ScoredProduct> scored = new ArrayList<>();
        for (Product candidate : candidates) {
            if (candidate == null || Objects.equals(candidate.getId(), source.getId())) continue;
            CachedVector targetVec = vectorIndex.get(candidate.getId());
            if (targetVec == null) continue;
            float[] u = sourceVec.vector();
            float[] v = targetVec.vector();
            if (u.length != v.length) {
                u = computeLocalEmbedding(buildProductSemanticDocument(source), true);
                v = computeLocalEmbedding(buildProductSemanticDocument(candidate), true);
            }
            double sim = Math.max(0.0, cosineSimilarity(u, v));
            if (source.getCategory() != null && candidate.getCategory() != null
                    && Objects.equals(source.getCategory().getId(), candidate.getCategory().getId())) {
                sim = Math.min(0.99, sim + 0.08);
            }
            int percent = (int) Math.round(Math.min(99.0, Math.max(20.0, sim * 100.0)));
            scored.add(new ScoredProduct(candidate, sim, percent));
        }
        scored.sort(Comparator.comparingDouble(ScoredProduct::score).reversed());
        return scored.stream().limit(Math.max(1, limit)).toList();
    }

    public VectorStats stats() {
        long total = Optional.ofNullable(tx.execute(status -> products.count())).orElse(0L);
        int dims = vectorIndex.values().stream().findFirst().map(v -> v.vector().length).orElse(LOCAL_DIMENSIONS);
        return new VectorStats(activeModelName(), isGeminiConfigured(), vectorIndex.size(), total, dims);
    }

    private record EmbeddingResult(String modelName, float[] vector) {}

    private EmbeddingResult computeQueryEmbedding(String query) {
        String cacheKey = activeModelName() + "::" + normalizeText(query);
        float[] cached = queryCache.get(cacheKey);
        if (cached != null) {
            return new EmbeddingResult(activeModelName(), cached);
        }
        EmbeddingResult result = computeEmbedding(query, false);
        queryCache.put(cacheKey, result.vector());
        return result;
    }

    private EmbeddingResult computeEmbedding(String text, boolean isDocument) {
        if (isGeminiConfigured()) {
            try {
                float[] geminiVec = callGeminiEmbeddingApi(text, isDocument);
                if (geminiVec != null && geminiVec.length > 0) {
                    return new EmbeddingResult("gemini:" + geminiModel, geminiVec);
                }
            } catch (Exception ex) {
                log.warn("Gemini Embedding API call failed ({}), falling back to local semantic vector engine.", ex.getMessage());
            }
        }
        return new EmbeddingResult(LOCAL_MODEL, computeLocalEmbedding(text, isDocument));
    }

    private float[] callGeminiEmbeddingApi(String text, boolean isDocument) throws Exception {
        try {
            return callGeminiModel(geminiModel, text, isDocument);
        } catch (IllegalStateException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("404") && !"gemini-embedding-001".equals(geminiModel)) {
                return callGeminiModel("gemini-embedding-001", text, isDocument);
            }
            throw ex;
        }
    }

    private float[] callGeminiModel(String modelToUse, String text, boolean isDocument) throws Exception {
        String modelPath = modelToUse.startsWith("models/") ? modelToUse : "models/" + modelToUse;
        String url = "https://generativelanguage.googleapis.com/v1beta/" + modelPath
                + ":embedContent?key=" + URLEncoder.encode(geminiApiKey, StandardCharsets.UTF_8);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", modelPath);
        payload.put("content", Map.of("parts", List.of(Map.of("text", text))));
        payload.put("taskType", isDocument ? "RETRIEVAL_DOCUMENT" : "RETRIEVAL_QUERY");

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        JsonNode root = mapper.readTree(response.body());
        JsonNode values = root.path("embedding").path("values");
        if (!values.isArray() || values.isEmpty()) {
            throw new IllegalStateException("Empty embedding values in response");
        }
        float[] vector = new float[values.size()];
        for (int i = 0; i < values.size(); i++) {
            vector[i] = (float) values.get(i).asDouble();
        }
        return l2Normalize(vector);
    }

    /**
     * Builds a rich semantic text representation of a Product, stripping demo boilerplate
     * and enriching hardware category context for accurate semantic retrieval.
     */
    public String buildProductSemanticDocument(Product p) {
        StringBuilder sb = new StringBuilder(512);
        appendField(sb, p.getName());
        appendField(sb, p.getCode());
        if (p.getCategory() != null) {
            appendField(sb, p.getCategory().getName());
        }
        appendField(sb, p.getBrand());
        appendField(sb, p.getCpu());
        appendField(sb, p.getRam());
        appendField(sb, p.getGpu());
        appendField(sb, p.getStorage());
        appendField(sb, p.getConfigSummary());

        if (p.getDescription() != null && !p.getDescription().isBlank()) {
            String cleaned = p.getDescription()
                    .replace("Giá bán là giá tham khảo dùng cho bản demo, chưa được đối chiếu với giá thị trường hiện tại.", "")
                    .replace("Thông số theo trang sản phẩm của nhà sản xuất; xem docs/CATALOG_SOURCES.md.", "")
                    .replace("Thông số theo trang sản phẩm của nhà sản xuất.", "")
                    .trim();
            appendField(sb, cleaned);
        }

        // Enrich with domain usage semantics based on product specs and category
        int hwType = detectProductHardwareType(p);
        String rawLower = normalizeText(sb.toString());
        if (hwType == 0) { // CPU
            sb.append(" | linh kiện bộ vi xử lý chip máy tính cpu nâng cấp cấu hình");
            if (rawLower.contains("7800x3d") || rawLower.contains("3d v-cache") || rawLower.contains("96mb")) {
                sb.append(" chuyên chơi game đỉnh cao chiến game aaa mượt fps cao esports");
            }
            if (rawLower.contains("8 nhân") || rawLower.contains("16 luồng") || rawLower.contains("ryzen 7")) {
                sb.append(" đa nhiệm làm đồ họa dựng phim render video lập trình chơi game mượt");
            }
            if (rawLower.contains("65w")) {
                sb.append(" tiết kiệm điện năng mát mẻ hoạt động êm");
            }
            if (rawLower.contains("7600x") || rawLower.contains("ryzen 5")) {
                sb.append(" tầm trung giá hợp lý chơi game học tập làm việc đồ họa tích hợp");
            }
        } else if (hwType == 1) { // VGA / GPU
            sb.append(" | card màn hình rời card đồ họa vga gpu chiến game aaa mượt fps cao làm đồ họa 3d dựng phim thiết kế render");
        } else if (hwType == 2) { // RAM
            sb.append(" | bộ nhớ trong ram nâng cấp đa nhiệm mở nhiều tab trình duyệt chạy nhiều ứng dụng mượt mà chơi game làm việc");
        } else if (hwType == 3) { // SSD / Storage
            sb.append(" | ổ cứng ssd lưu trữ dữ liệu tốc độ cao khởi động máy nhanh load game nhanh chép file làm đồ họa dựng phim");
        }
        return sb.toString().trim();
    }

    private static void appendField(StringBuilder sb, String value) {
        if (value != null && !value.isBlank()) {
            if (!sb.isEmpty()) sb.append(" · ");
            sb.append(value.trim());
        }
    }

    // =========================================================================
    // Local 256-Dimensional Semantic Vectorizer (Vietnamese + English PC Domain)
    // =========================================================================

    private record ConceptRule(int axis, float weight, String[] triggers) {}

    private static final List<ConceptRule> CONCEPT_RULES = List.of(
            // Axis 0: CPU / Processor
            new ConceptRule(0, 3.0f, new String[]{
                    "cpu", "vi xu ly", "bo xu ly", "chip", "processor", "ryzen", "core i", "socket am5", "nhan", "luong", "xung nhip"
            }),
            // Axis 1: VGA / GPU / Graphics Card
            new ConceptRule(1, 3.0f, new String[]{
                    "vga", "gpu", "card do hoa", "card man hinh", "card roi", "radeon", "rx 7600", "rtx", "geforce", "gddr6", "vram", "stream processor"
            }),
            // Axis 2: RAM / Memory
            new ConceptRule(2, 3.0f, new String[]{
                    "ram", "bo nho trong", "bo nho ram", "memory", "ddr5", "ddr4", "vengeance", "corsair", "2x16gb", "5600mt", "cl36", "nang cap ram"
            }),
            // Axis 3: SSD / Storage
            new ConceptRule(3, 3.0f, new String[]{
                    "ssd", "o cung", "luu tru", "storage", "nvme", "m.2", "pcie 4.0", "pcie 5.0", "990 evo", "990 pro", "1tb", "2tb", "dung luong"
            }),
            // Axis 4: Gaming / FPS / Smooth Gameplay
            new ConceptRule(4, 2.6f, new String[]{
                    "choi game", "chien game", "game", "gaming", "fps", "muot", "aaa", "esports", "3d v-cache", "7800x3d", "rx 7600", "radeon", "card do hoa", "16gb gddr6"
            }),
            // Axis 5: Graphics Design / Video Editing / 3D Rendering
            new ConceptRule(5, 2.5f, new String[]{
                    "do hoa", "thiet ke", "dung phim", "render", "edit video", "3d", "photoshop", "premiere", "blender", "autocad", "sang tao", "16gb gddr6", "990 pro", "8 nhan", "16 luong", "32gb"
            }),
            // Axis 6: Multitasking / Programming / Heavy Workload
            new ConceptRule(6, 2.4f, new String[]{
                    "da nhiem", "mo nhieu tab", "nhieu ung dung", "lap trinh", "code", "may ao", "docker", "32gb", "2x16gb", "8 nhan", "16 luong", "ddr5"
            }),
            // Axis 7: Power Efficient / Cool / Office / Study
            new ConceptRule(7, 2.4f, new String[]{
                    "tiet kiem dien", "mat me", "it ton dien", "65w", "tdp 65w", "hoc tap", "van phong", "sinh vien", "do hoa tich hop", "9700x", "7600x"
            }),
            // Axis 8: High Speed / Fast Boot / High Bandwidth
            new ConceptRule(8, 2.4f, new String[]{
                    "toc do cao", "sieu nhanh", "nhanh", "khoi dong nhanh", "load game", "chep file", "copy", "bang thong", "nvme", "pcie", "990 pro", "990 evo", "5600mt"
            }),
            // Axis 9: High-End / Flagship / Best Performance
            new ConceptRule(9, 2.2f, new String[]{
                    "cao cap", "manh nhat", "dinh cao", "flagship", "hi-end", "pro", "7800x3d", "9700x", "990 pro", "3d v-cache", "96mb", "dong 9000"
            }),
            // Axis 10: Budget / Value / Mainstream
            new ConceptRule(10, 2.2f, new String[]{
                    "gia re", "tam trung", "tiet kiem", "hop ly", "ngan sach", "pho thong", "7600x", "ryzen 5", "990 evo"
            }),
            // Axis 11: High Capacity / Large Memory
            new ConceptRule(11, 2.0f, new String[]{
                    "dung luong lon", "luu tru nhieu", "bo nho lon", "1tb", "32gb", "16gb", "96mb"
            }),
            // Axis 12: AM5 / DDR5 Next-Gen Platform
            new ConceptRule(12, 1.8f, new String[]{
                    "am5", "socket am5", "ddr5", "pcie 5.0", "the he moi", "nang cap"
            }),
            // Axis 13: Brand AMD
            new ConceptRule(13, 2.2f, new String[]{"amd", "ryzen", "radeon", "7600x", "7800x3d", "9700x", "rx 7600"}),
            // Axis 14: Brand Samsung
            new ConceptRule(14, 2.2f, new String[]{"samsung", "990 evo", "990 pro", "mz-v9"}),
            // Axis 15: Brand Corsair
            new ConceptRule(15, 2.2f, new String[]{"corsair", "vengeance", "cmk32"}),
            // Axis 16: 6-Core CPU
            new ConceptRule(16, 2.0f, new String[]{"6 nhan", "12 luong", "ryzen 5", "7600x", "105w"}),
            // Axis 17: 8-Core CPU
            new ConceptRule(17, 2.0f, new String[]{"8 nhan", "16 luong", "ryzen 7", "7800x3d", "9700x"}),
            // Axis 18: 16GB VRAM GPU
            new ConceptRule(18, 2.2f, new String[]{"16gb gddr6", "rx 7600 xt", "2048 stream", "32 compute", "128-bit"}),
            // Axis 19: 3D V-Cache / Large L3 Cache
            new ConceptRule(19, 2.4f, new String[]{"3d v-cache", "v-cache", "96mb", "l3 96mb", "7800x3d"}),
            // Axis 20: NVMe Pro Tier
            new ConceptRule(20, 2.2f, new String[]{"990 pro", "mz-v9p1t0bw", "pro nvme"}),
            // Axis 21: NVMe Evo Tier
            new ConceptRule(21, 2.2f, new String[]{"990 evo", "mz-v9e1t0bw", "evo nvme", "pcie 5.0 x2"})
    );

    private static final Set<String> STOP_WORDS = Set.of(
            "la", "cua", "va", "cho", "voi", "nhung", "cac", "mot", "co", "duoc", "trong", "den", "khi",
            "theo", "tren", "duoi", "nay", "do", "rat", "can", "muon", "tim", "mua", "ban", "loai", "nao",
            "tot", "nhat", "may", "tinh", "linh", "kien", "pc", "san", "pham", "hang", "chinh", "gia",
            "tham", "khao", "demo", "chua", "doi", "chieu", "thi", "truong", "hien", "tai", "thong", "so",
            "trang", "nha", "xuat", "xem", "docs", "anh", "minh", "hoa", "mau"
    );

    public float[] computeLocalEmbedding(String rawText, boolean isDocument) {
        float[] vec = new float[LOCAL_DIMENSIONS];
        if (rawText == null || rawText.isBlank()) return vec;

        String lower = normalizeText(rawText);
        String folded = foldDiacritics(lower);

        // 1. Activate semantic concept dimensions (0..31)
        for (ConceptRule rule : CONCEPT_RULES) {
            int matches = 0;
            for (String trigger : rule.triggers()) {
                if (folded.contains(trigger) || lower.contains(trigger)) {
                    matches++;
                }
            }
            if (matches > 0) {
                float boost = (float) (rule.weight() * (1.0 + 0.35 * Math.min(3, matches - 1)));
                vec[rule.axis()] += boost;
            }
        }

        // 2. Tokenize and project unigrams, bigrams, and character trigrams into dimensions 32..255
        List<String> foldedTokens = tokenize(folded);
        List<String> accentedTokens = tokenize(lower);

        int hashSpace = LOCAL_DIMENSIONS - CONCEPT_DIMENSIONS; // 224 dimensions
        for (int i = 0; i < foldedTokens.size(); i++) {
            String tok = foldedTokens.get(i);
            if (STOP_WORDS.contains(tok) || tok.length() < 2) continue;

            // Unigram (folded)
            projectHash(vec, "u:" + tok, 1.35f, hashSpace);

            // Bigram (folded)
            if (i + 1 < foldedTokens.size()) {
                String next = foldedTokens.get(i + 1);
                if (!STOP_WORDS.contains(next)) {
                    projectHash(vec, "b:" + tok + "_" + next, 1.15f, hashSpace);
                }
            }

            // Character 3-grams for model codes and typo resilience
            if (tok.length() >= 3) {
                for (int c = 0; c <= tok.length() - 3; c++) {
                    projectHash(vec, "g:" + tok.substring(c, c + 3), 0.30f, hashSpace);
                }
            }
        }

        for (String tok : accentedTokens) {
            if (tok.length() >= 2 && !STOP_WORDS.contains(foldDiacritics(tok))) {
                projectHash(vec, "a:" + tok, 0.85f, hashSpace);
            }
        }

        return l2Normalize(vec);
    }

    private static void projectHash(float[] vec, String feature, float weight, int hashSpace) {
        int h = murmurHash3(feature);
        int dim = CONCEPT_DIMENSIONS + (Math.abs(h) % hashSpace);
        float sign = (h & 1) == 0 ? 1.0f : -1.0f;
        vec[dim] += sign * weight;
    }

    public static double cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return 0.0;
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA <= 1e-12 || normB <= 1e-12) return 0.0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private double lexicalMatchScore(String rawQuery, Product p) {
        String qFolded = foldDiacritics(normalizeText(rawQuery));
        String nameFolded = foldDiacritics(normalizeText(p.getName()));
        String codeFolded = foldDiacritics(normalizeText(p.getCode()));
        String summaryFolded = foldDiacritics(normalizeText(p.getConfigSummary()));
        String catFolded = p.getCategory() != null ? foldDiacritics(normalizeText(p.getCategory().getName())) : "";

        if (nameFolded.contains(qFolded) || codeFolded.contains(qFolded)) {
            return 1.0;
        }
        if (summaryFolded.contains(qFolded)) {
            return 0.85;
        }
        List<String> qTokens = tokenize(qFolded).stream()
                .filter(t -> t.length() >= 2 && !STOP_WORDS.contains(t))
                .toList();
        if (qTokens.isEmpty()) return 0.0;

        String combined = nameFolded + " " + codeFolded + " " + summaryFolded + " " + catFolded;
        long matched = qTokens.stream().filter(combined::contains).count();
        return (double) matched / qTokens.size();
    }

    /**
     * Returns explicit hardware type indices mentioned in a query:
     * 0 = CPU, 1 = VGA/GPU, 2 = RAM, 3 = SSD/Storage.
     */
    private Set<Integer> detectExplicitHardwareTypes(String query) {
        String f = " " + foldDiacritics(normalizeText(query)) + " ";
        Set<Integer> types = new HashSet<>();
        if (containsAny(f, " cpu ", " vi xu ly ", " bo xu ly ", " chip ", " ryzen ", " core i ")) types.add(0);
        if (containsAny(f, " vga ", " gpu ", " card man hinh ", " card do hoa ", " card roi ", " radeon ", " rtx ", " rx ")) types.add(1);
        if (containsAny(f, " ram ", " bo nho trong ", " bo nho da nhiem ", " ddr5 ", " ddr4 ", " vengeance ")) types.add(2);
        if (containsAny(f, " ssd ", " o cung ", " nvme ", " luu tru ")) types.add(3);
        return types;
    }

    private int detectProductHardwareType(Product p) {
        String cat = p.getCategory() != null ? foldDiacritics(normalizeText(p.getCategory().getName())) : "";
        String code = foldDiacritics(normalizeText(p.getCode()));
        String summary = foldDiacritics(normalizeText(p.getConfigSummary()));
        if (cat.contains("cpu") || code.startsWith("cpu") || summary.startsWith("cpu")) return 0;
        if (cat.contains("vga") || cat.contains("gpu") || code.startsWith("vga") || summary.startsWith("vga")) return 1;
        if (cat.contains("ram") || code.startsWith("ram") || summary.startsWith("ram")) return 2;
        if (cat.contains("ssd") || cat.contains("o cung") || code.startsWith("ssd") || summary.startsWith("ssd")) return 3;
        return -1;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private static float[] l2Normalize(float[] v) {
        double sumSq = 0.0;
        for (float x : v) sumSq += (double) x * x;
        if (sumSq <= 1e-12) return v;
        float inv = (float) (1.0 / Math.sqrt(sumSq));
        for (int i = 0; i < v.length; i++) v[i] *= inv;
        return v;
    }

    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}.+-]+");

    private static String normalizeText(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).trim();
    }

    public static String foldDiacritics(String s) {
        if (s == null || s.isEmpty()) return "";
        String decomposed = Normalizer.normalize(s, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D');
    }

    private static List<String> tokenize(String text) {
        if (text == null || text.isBlank()) return List.of();
        String[] parts = NON_ALNUM.split(text);
        List<String> out = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (!p.isBlank()) out.add(p);
        }
        return out;
    }

    private static int murmurHash3(String key) {
        byte[] data = key.getBytes(StandardCharsets.UTF_8);
        int h = 0x9747b28c;
        for (byte b : data) {
            h ^= (b & 0xff);
            h *= 0x5bd1e995;
            h ^= h >>> 15;
        }
        h ^= data.length;
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static String formatVectorJson(float[] vec) {
        StringBuilder sb = new StringBuilder(vec.length * 8);
        sb.append('[');
        for (int i = 0; i < vec.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "%.5f", vec[i]));
        }
        sb.append(']');
        return sb.toString();
    }

    private static float[] parseVectorJson(String json) {
        if (json == null || json.isBlank()) return new float[0];
        String trimmed = json.trim();
        if (trimmed.startsWith("[")) trimmed = trimmed.substring(1);
        if (trimmed.endsWith("]")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        if (trimmed.isBlank()) return new float[0];
        String[] parts = trimmed.split(",");
        float[] vec = new float[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                vec[i] = Float.parseFloat(parts[i].trim());
            }
            return vec;
        } catch (NumberFormatException ex) {
            return new float[0];
        }
    }
}
