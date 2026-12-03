package iuh.fit.webpc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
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
import java.util.regex.Matcher;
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
 * Supports Google Gemini Embedding API (text-embedding-004 / gemini-embedding-001) with
 * batch indexing, circuit-breaker cooldown, and automatic fallback to a generalized
 * 256-dimensional Vietnamese/English PC & Gaming Gear semantic vectorizer.
 */
@Service
public class VectorSearchService {
    private static final Logger log = LoggerFactory.getLogger(VectorSearchService.class);
    public static final String LOCAL_MODEL = "local:pc-semantic-v1";
    public static final int LOCAL_DIMENSIONS = 256;
    private static final int CONCEPT_DIMENSIONS = 32;
    private static final int GEMINI_BATCH_SIZE = 80;
    private static final long TRANSIENT_COOLDOWN_MS = 60_000L;
    private static final double MIN_SEMANTIC_SCORE = 0.22;
    private static final Pattern MODEL_TOKEN = Pattern.compile("(?=.*[0-9])[a-z0-9]{3,}");
    private static final Pattern GRAPHICS_MODEL = Pattern.compile(
            "\\b(rtx|gtx|rx|arc) *([a-z]?[0-9]{3,4})(?: *(ti(?: *super)?|super|xtx|xt|gre))?\\b");
    private static final Pattern MODEL_ALTERNATIVES = Pattern.compile("\\b(?:hay|hoac|or|vs|so voi)\\b");
    private static final String SPEC_UNITS = "gb|tb|mb|mhz|ghz|hz|w|mm|cm|dpi|rpm|fps|ms|bit|mt|inch|tr|trieu|nghin|ngan|dong|vnd";
    private static final Pattern SPEC_UNIT = Pattern.compile(SPEC_UNITS);
    private static final Pattern SPEC_TOKEN = Pattern.compile(
            "(?:ddr|gddr|pcie|usb|wifi|atx|cl)[0-9]+[a-z]*|"
                    + "[0-9]+(?:" + SPEC_UNITS + ")|[12458]k|3d|[0-9]{3,4}p|[1-9]x[0-9]+(?:gb|tb)?");

    public enum HardwareCategory {
        CPU, VGA, MAINBOARD, RAM, SSD, HDD, FLASH_STORAGE,
        PSU, CASE, COOLING, MONITOR, LAPTOP, PC_BUILD,
        KEYBOARD, MOUSE, MOUSEPAD, HEADSET, SPEAKER, WEBCAM
    }

    private final ProductEmbeddingRepository embeddings;
    private final ProductRepository products;
    private final TransactionTemplate tx;
    private final TransactionTemplate newWriteTx;
    private final ObjectMapper mapper = new ObjectMapper();
    private volatile HttpClient httpClient;

    private HttpClient httpClient() {
        HttpClient client = this.httpClient;
        if (client == null) {
            synchronized (this) {
                client = this.httpClient;
                if (client == null) {
                    client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
                    this.httpClient = client;
                }
            }
        }
        return client;
    }

    private final String geminiApiKey;
    private final String geminiModel;
    private volatile long geminiCooldownUntilMs = 0L;

    /** In-memory vector index mirrored from database table product_embeddings. */
    private final Map<Long, CachedVector> vectorIndex = new ConcurrentHashMap<>();

    /** Lightweight local 256-dim cache for fast live autocomplete or fallback. */
    private final Map<Long, float[]> localVectorCache = new ConcurrentHashMap<>();

    /** Bounded LRU cache for query vectors to avoid redundant API calls. */
    private final Map<String, float[]> queryCache = Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
                    return size() > 200;
                }
            });

    public record CachedVector(Long productId, String modelName, String contentHash, float[] vector) {
    }

    public record ScoredProduct(Product product, double score, int matchPercent) {
    }

    public record VectorStats(String activeModel, boolean geminiConfigured, long indexedCount, long totalProducts, int dimensions) {
    }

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

    private boolean isGeminiAvailable() {
        return isGeminiConfigured() && System.currentTimeMillis() >= geminiCooldownUntilMs;
    }

    public String activeModelName() {
        return isGeminiAvailable() ? "gemini:" + geminiModel : LOCAL_MODEL;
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
        if (stored == null)
            return;
        for (ProductEmbedding row : stored) {
            float[] vec = parseVectorJson(row.getEmbeddingJson());
            if (vec.length > 0) {
                vectorIndex.put(row.getProductId(),
                        new CachedVector(row.getProductId(), row.getModelName(), row.getContentHash(), vec));
                if (LOCAL_MODEL.equals(row.getModelName()) && vec.length == LOCAL_DIMENSIONS) {
                    localVectorCache.put(row.getProductId(), vec);
                }
            }
        }
    }

    /** Rebuilds all product embeddings in the database and refreshes the in-memory index. */
    public int reindexAll() {
        List<Product> all = tx.execute(status -> products.findAll());
        if (all == null)
            return 0;
        geminiCooldownUntilMs = 0L;
        vectorIndex.clear();
        localVectorCache.clear();
        queryCache.clear();
        runWrite(embeddings::deleteAllInBatch);
        ensureIndexed(all);
        return vectorIndex.size();
    }

    /** Indexes or updates a single product in MariaDB and the in-memory vector store. */
    public void indexProduct(Product product) {
        if (product == null || product.getId() == null)
            return;
        localVectorCache.remove(product.getId());
        ensureIndexed(List.of(product));
    }

    /** Removes a deleted product's vector from the in-memory index and database. */
    public void removeProduct(Long productId) {
        if (productId == null)
            return;
        vectorIndex.remove(productId);
        localVectorCache.remove(productId);
        runWrite(() -> embeddings.findById(productId).ifPresent(embeddings::delete));
    }

    /** Ensures all given products have up-to-date vectors in both MariaDB and memory. */
    public void ensureIndexed(Collection<Product> candidates) {
        if (candidates == null || candidates.isEmpty())
            return;

        if (vectorIndex.isEmpty()) {
            loadFromDatabase();
        }

        String targetModel = activeModelName();
        List<Product> toUpdate = new ArrayList<>();
        Map<Long, String> docByProductId = new LinkedHashMap<>();
        Map<Long, String> hashByProductId = new LinkedHashMap<>();

        for (Product p : candidates) {
            if (p == null || p.getId() == null)
                continue;
            String doc = buildProductSemanticDocument(p);
            String hash = sha256(doc);
            CachedVector cached = vectorIndex.get(p.getId());
            boolean needsModelUpgrade = isGeminiAvailable() && cached != null && LOCAL_MODEL.equals(cached.modelName());
            if (cached == null || !Objects.equals(cached.contentHash(), hash)
 || (!Objects.equals(cached.modelName(), targetModel) && needsModelUpgrade)) {
                toUpdate.add(p);
                docByProductId.put(p.getId(), doc);
                hashByProductId.put(p.getId(), hash);
            }
        }
        if (toUpdate.isEmpty())
            return;

        Map<Long, EmbeddingResult> computedResults = new LinkedHashMap<>();
        if (isGeminiAvailable() && toUpdate.size() > 1) {
            for (int start = 0; start < toUpdate.size(); start += GEMINI_BATCH_SIZE) {
                if (!isGeminiAvailable())
                    break;
                int end = Math.min(toUpdate.size(), start + GEMINI_BATCH_SIZE);
                List<Product> chunk = toUpdate.subList(start, end);
                List<String> chunkDocs = chunk.stream().map(p -> docByProductId.get(p.getId())).toList();
                List<float[]> batchVectors = tryGeminiBatchEmbedding(chunkDocs, true);
                if (batchVectors != null && batchVectors.size() == chunk.size()) {
                    for (int i = 0; i < chunk.size(); i++) {
                        float[] vec = batchVectors.get(i);
                        if (vec != null && vec.length > 0) {
                            computedResults.put(chunk.get(i).getId(), new EmbeddingResult("gemini:" + geminiModel, vec));
                        }
                    }
                }
            }
        }

        List<ProductEmbedding> rowsToSave = new ArrayList<>(toUpdate.size());
        for (Product p : toUpdate) {
            String doc = docByProductId.get(p.getId());
            String hash = hashByProductId.get(p.getId());
            EmbeddingResult computed = computedResults.get(p.getId());
            if (computed == null) {
                computed = computeEmbedding(doc, true);
            }
            CachedVector cv = new CachedVector(p.getId(), computed.modelName(), hash, computed.vector());
            vectorIndex.put(p.getId(), cv);
            if (LOCAL_MODEL.equals(computed.modelName()) && computed.vector().length == LOCAL_DIMENSIONS) {
                localVectorCache.put(p.getId(), computed.vector());
            }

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
     */
    public List<ScoredProduct> search(String rawQuery, Collection<Product> candidates) {
        return search(rawQuery, candidates, false);
    }

    /**
     * Performs hybrid semantic vector search over the candidate products.
     * When {@code preferLocalQuery} is true (used by live header autocomplete), already-cached
     * query vectors are reused, or fast local 256-dim embeddings are computed with zero network latency.
     */
    public List<ScoredProduct> search(String rawQuery, Collection<Product> candidates, boolean preferLocalQuery) {
        if (rawQuery == null || rawQuery.isBlank() || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        String query = rawQuery.trim();
        String normalized = normalizeForMatch(query);
        if (normalized.isEmpty())
            return List.of();

        List<Product> focused = exactIdentifierMatches(normalized, candidates);
        if (!focused.isEmpty())
            return focusedResults(focused);

        // Model sau "cho/hợp với" mô tả linh kiện đi kèm, không phải sản phẩm khách muốn mua.
        String modelQuery = normalized;
        Matcher purpose = PURPOSE.matcher(" " + normalized + " ");
        if (purpose.find()) {
            String wanted = (" " + normalized + " ").substring(0, purpose.start() + 1);
            if (!categoriesIn(wanted).isEmpty())
                modelQuery = wanted.trim();
        }
        Set<String> requiredModels = modelTerms(modelQuery);
        if (!requiredModels.isEmpty()) {
            boolean alternatives = requiredModels.size() > 1 && MODEL_ALTERNATIVES.matcher(normalized).find();
            candidates = candidates.stream().filter(product -> matchesModels(product, requiredModels, alternatives)).toList();
            if (candidates.isEmpty())
                return List.of();
            Set<String> queryTerms = Set.copyOf(List.of(withGraphicsModelTokens(normalized).split(" ")));
            focused = candidates.stream().filter(product -> 
                    containsAllTerms(withGraphicsModelTokens(product.getName()), queryTerms)).toList();
        }
        if (!focused.isEmpty()) {
            return focusedResults(focused);
        }
        if (preferLocalQuery) {
            List<Product> missing = candidates.stream()
                    .filter(p -> p != null && p.getId() != null && !vectorIndex.containsKey(p.getId()))
                    .toList();
            if (!missing.isEmpty()) {
                ensureIndexed(missing);
            }
        } else {
            ensureIndexed(candidates);
        }

        EmbeddingResult queryEmb = preferLocalQuery
                ? computeFastQueryEmbedding(query)
                : computeQueryEmbedding(query);
        float[] localQueryVec = LOCAL_MODEL.equals(queryEmb.modelName()) ? queryEmb.vector() : null;

        Set<HardwareCategory> detected = detectQueryCategories(query);
        // "máy chơi game", "máy tính" là cách nói chung: không có máy bộ nào để chọn thì vẫn gợi ý linh kiện.
        Set<HardwareCategory> queryCategories = isGenericMachine(query)
 && candidates.stream().noneMatch(p -> detected.contains(detectProductCategory(p)))
                ? Set.of() : detected;
        // Vector tại máy chỉ hiểu các chủ đề đã khai báo. Câu không nêu loại hàng, không chạm chủ đề nào
        // thì chỉ khớp ngẫu nhiên theo mặt chữ, nên phải trùng phần lớn các từ mới được tính.
        boolean needsWordMatch = queryCategories.isEmpty() && LOCAL_MODEL.equals(queryEmb.modelName())
 && !touchesConcept(queryEmb.vector());
        boolean requireLexicalMatch = normalized.indexOf(' ') == -1 && requiredModels.isEmpty()
 && !hasSearchConcept(normalized);
        List<ScoredProduct> results = new ArrayList<>();

        for (Product product : candidates) {
            CachedVector cached = vectorIndex.get(product.getId());
            float[] prodVec = cached != null ? cached.vector() : null;
            float[] qVec = queryEmb.vector();

            if (prodVec == null || prodVec.length != qVec.length) {
                if (localQueryVec == null) {
                    localQueryVec = computeLocalEmbedding(query, false);
                }
                qVec = localQueryVec;
                prodVec = getOrComputeLocalVector(product);
            }

            double cosine = Math.max(0.0, cosineSimilarity(qVec, prodVec));
            double lexical = lexicalMatchScore(query, product, requireLexicalMatch ? normalized : "");
            if (needsWordMatch && lexical < 0.65)
                continue;
            if (requireLexicalMatch && lexical == 0.0)
                continue;

            double categoryAlignment = 1.0;
            if (!queryCategories.isEmpty()) {
                HardwareCategory prodCat = detectProductCategory(product);
                if (prodCat != null && !queryCategories.contains(prodCat)) {
                    categoryAlignment = 0.42;
                } else if (prodCat != null && queryCategories.contains(prodCat)) {
                    cosine = Math.min(1.0, cosine + 0.12);
                }
            }

            double combined = (cosine * 0.78 + lexical * 0.22) * categoryAlignment;
            if (lexical >= 0.65) {
                combined = Math.max(combined, (0.76 + lexical * 0.22) * (categoryAlignment < 1.0 ? 0.78 : 1.0));
            }
            if (!requiredModels.isEmpty())
                combined = Math.max(combined, MIN_SEMANTIC_SCORE);

            if (combined >= MIN_SEMANTIC_SCORE) {
                int percent = (int) Math.round(Math.min(99.0, Math.max(25.0, combined * 100.0)));
                results.add(new ScoredProduct(product, combined, percent));
            }
        }

        results.sort(Comparator.comparingDouble(ScoredProduct::score).reversed()
                .thenComparing(sp -> sp.product().getId(), Comparator.reverseOrder()));
        return results;
    }

    private static List<ScoredProduct> focusedResults(List<Product> focused) {
        return focused.stream().sorted(Comparator.comparing(Product::getId).reversed())
                .map(product -> new ScoredProduct(product, 1.0, 99)).toList();
    }

    private static List<Product> exactIdentifierMatches(String query, Collection<Product> candidates) {
        List<Product> exactCodes = candidates.stream().filter(p -> query.equals(normalizeForMatch(p.getCode()))).toList();
        if (!exactCodes.isEmpty())
            return exactCodes;

        return candidates.stream()
                .filter(p -> p.getAttributes().entrySet().stream()
                        .anyMatch(spec -> "model_number".equals(spec.getKey().getCode())
 && query.equals(normalizeForMatch(spec.getValue()))))
                .toList();
    }

    private static Set<String> modelTerms(String query) {
        Set<String> required = new LinkedHashSet<>();
        Matcher graphics = GRAPHICS_MODEL.matcher(query);
        while (graphics.find()) {
            String model = graphics.group(1) + graphics.group(2);
            String variant = graphics.group(3);
            required.add(variant == null ? model : model + variant.replace(" ", ""));
        }

        String[] terms = graphics.replaceAll(" ").trim().split(" +");
        for (int index = 0; index < terms.length; index++) {
            String term = terms[index];
            boolean hasUnit = index + 1 < terms.length && SPEC_UNIT.matcher(terms[index + 1]).matches();
            boolean bareModelNumber = terms.length <= 3 && term.length() <= 5 && !hasUnit;
            if (MODEL_TOKEN.matcher(term).matches() && !SPEC_TOKEN.matcher(term).matches()
 && (term.chars().anyMatch(Character::isLetter) || bareModelNumber)) {
                required.add(term);
            }
        }
        return required;
    }

    private static boolean matchesModels(Product product, Set<String> required, boolean alternatives) {
        StringJoiner terms = new StringJoiner(" ");
        terms.add(withGraphicsModelTokens(product.getName()));
        terms.add(withGraphicsModelTokens(product.getCode()));
        terms.add(withGraphicsModelTokens(product.getConfigSummary()));
        product.getSpecs().forEach(spec -> terms.add(withGraphicsModelTokens(spec.getValue())));
        String padded = " " + terms + " ";
        return alternatives ? required.stream().anyMatch(term -> matchesModelTerm(padded, term))
                : required.stream().allMatch(term -> matchesModelTerm(padded, term));
    }

    private static boolean matchesModelTerm(String padded, String term) {
        if (padded.contains(" " + term + " "))
            return true;
        // Cho phép gõ dở chipset (b76 -> b760m); mã GPU và số model thuần vẫn phải khớp nguyên vẹn.
        return term.chars().anyMatch(Character::isLetter) && term.chars().anyMatch(Character::isDigit)
 && !GRAPHICS_MODEL.matcher(term).matches() && padded.contains(" " + term);
    }

    private static String withGraphicsModelTokens(String text) {
        return GRAPHICS_MODEL.matcher(normalizeForMatch(text)).replaceAll(match -> {
            String model = match.group(1) + match.group(2);
            String variant = match.group(3);
            return match.group(2) + " " + model
                    + (variant == null ? "" : " " + model + variant.replace(" ", ""));
        });
    }

    private static boolean containsAllTerms(String text, Set<String> required) {
        String padded = " " + text + " ";
        return required.stream().allMatch(term -> padded.contains(" " + term + " "));
    }

    private static boolean hasSearchConcept(String normalized) {
        String padded = " " + normalized + " ";
        return CONCEPT_RULES.stream().anyMatch(rule -> 
                Arrays.stream(rule.triggers()).anyMatch(trigger -> matchesTrigger(padded, padded, trigger)));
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
        if (sourceVec == null)
            return List.of();

        List<ScoredProduct> scored = new ArrayList<>();
        for (Product candidate : candidates) {
            if (candidate == null || Objects.equals(candidate.getId(), source.getId()))
                continue;
            CachedVector targetVec = vectorIndex.get(candidate.getId());
            if (targetVec == null)
                continue;
            float[] u = sourceVec.vector();
            float[] v = targetVec.vector();
            if (u.length != v.length) {
                u = getOrComputeLocalVector(source);
                v = getOrComputeLocalVector(candidate);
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

    private float[] getOrComputeLocalVector(Product product) {
        if (product.getId() == null) {
            return computeLocalEmbedding(buildProductSemanticDocument(product), true);
        }
        return localVectorCache.computeIfAbsent(product.getId(),
                id -> computeLocalEmbedding(buildProductSemanticDocument(product), true));
    }

    private record EmbeddingResult(String modelName, float[] vector) {
    }

    private EmbeddingResult computeFastQueryEmbedding(String query) {
        String norm = normalizeText(query);
        if (isGeminiAvailable()) {
            String geminiKey = "gemini:" + geminiModel + "::" + norm;
            float[] cached = queryCache.get(geminiKey);
            if (cached != null) {
                return new EmbeddingResult("gemini:" + geminiModel, cached);
            }
        }
        String localKey = LOCAL_MODEL + "::" + norm;
        float[] cachedLocal = queryCache.get(localKey);
        if (cachedLocal != null) {
            return new EmbeddingResult(LOCAL_MODEL, cachedLocal);
        }
        float[] vec = computeLocalEmbedding(query, false);
        queryCache.put(localKey, vec);
        return new EmbeddingResult(LOCAL_MODEL, vec);
    }

    private EmbeddingResult computeQueryEmbedding(String query) {
        String model = activeModelName();
        String cacheKey = model + "::" + normalizeText(query);
        float[] cached = queryCache.get(cacheKey);
        if (cached != null) {
            return new EmbeddingResult(model, cached);
        }
        EmbeddingResult result = computeEmbedding(query, false);
        queryCache.put(result.modelName() + "::" + normalizeText(query), result.vector());
        return result;
    }

    private EmbeddingResult computeEmbedding(String text, boolean isDocument) {
        if (isGeminiAvailable()) {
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
        } catch (GeminiApiException ex) {
            if (ex.statusCode == 404 && !"gemini-embedding-001".equals(geminiModel)) {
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

        HttpResponse<String> response;
        try {
            response = httpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception netEx) {
            recordGeminiFailure(0, netEx.getMessage());
            throw netEx;
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            recordGeminiFailure(response.statusCode(), "HTTP " + response.statusCode());
            throw new GeminiApiException(response.statusCode(), "HTTP " + response.statusCode());
        }
        JsonNode root = mapper.readTree(response.body());
        JsonNode values = root.path("embedding").path("values");
        if (!values.isArray() || values.isEmpty()) {
            throw new IllegalStateException("Empty embedding values in response");
        }
        return l2Normalize(readFloatArray(values));
    }

    private List<float[]> tryGeminiBatchEmbedding(List<String> texts, boolean isDocument) {
        if (texts.isEmpty() || !isGeminiAvailable())
            return null;
        try {
            try {
                return callGeminiBatchModel(geminiModel, texts, isDocument);
            } catch (GeminiApiException ex) {
                if (ex.statusCode == 404 && !"gemini-embedding-001".equals(geminiModel)) {
                    return callGeminiBatchModel("gemini-embedding-001", texts, isDocument);
                }
                throw ex;
            }
        } catch (Exception ex) {
            log.warn("Gemini batch embedding failed ({}), falling back to local semantic vector engine.", ex.getMessage());
            return null;
        }
    }

    private List<float[]> callGeminiBatchModel(String modelToUse, List<String> texts, boolean isDocument) throws Exception {
        String modelPath = modelToUse.startsWith("models/") ? modelToUse : "models/" + modelToUse;
        String url = "https://generativelanguage.googleapis.com/v1beta/" + modelPath
                + ":batchEmbedContents?key=" + URLEncoder.encode(geminiApiKey, StandardCharsets.UTF_8);

        List<Map<String, Object>> requests = new ArrayList<>(texts.size());
        for (String text : texts) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("model", modelPath);
            item.put("content", Map.of("parts", List.of(Map.of("text", text))));
            item.put("taskType", isDocument ? "RETRIEVAL_DOCUMENT" : "RETRIEVAL_QUERY");
            requests.add(item);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(Map.of("requests", requests)), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception netEx) {
            recordGeminiFailure(0, netEx.getMessage());
            throw netEx;
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            recordGeminiFailure(response.statusCode(), "HTTP " + response.statusCode());
            throw new GeminiApiException(response.statusCode(), "HTTP " + response.statusCode());
        }
        JsonNode root = mapper.readTree(response.body());
        JsonNode embeddingsNode = root.path("embeddings");
        if (!embeddingsNode.isArray() || embeddingsNode.size() != texts.size()) {
            throw new IllegalStateException("Unexpected batch embeddings size");
        }
        List<float[]> result = new ArrayList<>(texts.size());
        for (JsonNode embNode : embeddingsNode) {
            JsonNode values = embNode.path("values");
            if (!values.isArray() || values.isEmpty()) {
                throw new IllegalStateException("Empty embedding values in batch response");
            }
            result.add(l2Normalize(readFloatArray(values)));
        }
        return result;
    }

    private void recordGeminiFailure(int statusCode, String detail) {
        if (statusCode == 400 || statusCode == 401 || statusCode == 403) {
            geminiCooldownUntilMs = Long.MAX_VALUE;
            log.warn("Gemini Embedding API disabled due to auth/key error ({}). Using local semantic vector engine until reindex.", detail);
        } else {
            geminiCooldownUntilMs = System.currentTimeMillis() + TRANSIENT_COOLDOWN_MS;
        }
    }

    private static float[] readFloatArray(JsonNode values) {
        float[] vector = new float[values.size()];
        for (int i = 0; i < values.size(); i++) {
            vector[i] = (float) values.get(i).asDouble();
        }
        return vector;
    }

    private static final class GeminiApiException extends Exception {
        final int statusCode;
        GeminiApiException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    /**
     * Builds a rich semantic text representation of a Product across all categories and
     * dynamic CategoryAttribute specs, without hardcoding specific demo product SKUs.
     */
    public String buildProductSemanticDocument(Product p) {
        StringBuilder sb = new StringBuilder(512);
        appendField(sb, p.getName());
        appendField(sb, p.getCode());
        if (p.getCategory() != null) {
            appendField(sb, p.getCategory().getName());
            if (p.getCategory().getParent() != null) {
                appendField(sb, p.getCategory().getParent().getName());
            }
        }
        appendField(sb, p.getBrand());
        for (Map.Entry<CategoryAttribute, String> spec : p.getSpecs()) {
            if (spec.getValue() != null && !spec.getValue().isBlank()) {
                appendField(sb, spec.getKey().getLabel() + " " + spec.getValue());
            }
        }
        appendField(sb, p.getConfigSummary());

        if (p.getDescription() != null && !p.getDescription().isBlank()) {
            String cleaned = p.getDescription()
                    .replace("Giá bán là giá tham khảo dùng cho bản demo, chưa được đối chiếu với giá thị trường hiện tại.", "")
                    .replace("Thông số theo trang sản phẩm của nhà sản xuất; xem docs/CATALOG_SOURCES.md.", "")
                    .replace("Thông số theo trang sản phẩm của nhà sản xuất.", "")
                    .trim();
            String cleanedNoDot = cleaned.endsWith(".") ? cleaned.substring(0, cleaned.length() - 1).trim() : cleaned;
            String nameTrim = p.getName() == null ? "" : p.getName().trim();
            if (!cleanedNoDot.isEmpty() && !cleanedNoDot.equalsIgnoreCase(nameTrim)) {
                appendField(sb, cleaned);
            }
        }

        HardwareCategory hw = detectProductCategory(p);
        String rawFolded = " " + normalizeForMatch(sb.toString()) + " ";
        if (hw != null) {
            appendDomainEnrichment(sb, hw, rawFolded);
        }
        return sb.toString().trim();
    }

    private static void appendDomainEnrichment(StringBuilder sb, HardwareCategory hw, String rawFolded) {
        switch (hw) {
            case CPU -> {
                sb.append(" | linh kiện bộ vi xử lý chip máy tính cpu nâng cấp cấu hình");
                if (rawFolded.contains("x3d") || rawFolded.contains("v cache") || rawFolded.contains(" 96mb ") || rawFolded.contains(" 104mb ")) {
                    sb.append(" chuyên chơi game đỉnh cao chiến game aaa mượt fps cao esports");
                }
                if (hasHighCoreOrTierCpu(rawFolded)) {
                    sb.append(" đa nhiệm làm đồ họa dựng phim render video lập trình chơi game mượt");
                }
                if (rawFolded.contains(" 35w ") || rawFolded.contains(" 45w ") || rawFolded.contains(" 65w ")) {
                    sb.append(" tiết kiệm điện năng mát mẻ êm ái");
                }
                if (rawFolded.contains(" ryzen 5 ") || rawFolded.contains(" core i5 ") || rawFolded.contains(" ultra 5 ")) {
                    sb.append(" tầm trung giá hợp lý chơi game học tập làm việc văn phòng");
                }
            }
            case VGA -> {
                sb.append(" | card màn hình rời card đồ họa vga gpu chiến game mượt fps cao làm đồ họa thiết kế dựng phim 3d render");
                if (containsAny(rawFolded, " 12gb ", " 16gb ", " 24gb ", " 32gb ")) {
                    sb.append(" game aaa 2k 4k vram lớn đồ họa nặng");
                } else {
                    sb.append(" chơi game full hd esports thiết kế cơ bản");
                }
            }
            case MAINBOARD -> {
                sb.append(" | bo mạch chủ mainboard nền tảng lắp ráp build pc kết nối linh kiện");
                if (rawFolded.contains(" wifi ")) {
                    sb.append(" tích hợp wifi không dây bluetooth");
                }
            }
            case RAM -> {
                sb.append(" | bộ nhớ trong ram nâng cấp đa nhiệm mở nhiều tab trình duyệt chạy nhiều ứng dụng mượt mà chơi game làm việc");
                if (containsAny(rawFolded, " 32gb ", " 64gb ", " 2x16gb ", " 2x32gb ", " 2 x 16gb ", " 2 x 32gb ")) {
                    sb.append(" đa nhiệm nặng máy ảo lập trình render dựng phim");
                }
                if (rawFolded.contains(" ddr5 ")) {
                    sb.append(" tốc độ cao băng thông lớn thế hệ mới");
                }
            }
            case SSD -> {
                sb.append(" | ổ cứng ssd lưu trữ dữ liệu tốc độ cao khởi động máy nhanh load game nhanh chép file làm đồ họa dựng phim");
                if (containsAny(rawFolded, " nvme ", " pcie ")) {
                    sb.append(" đọc ghi siêu nhanh");
                }
            }
            case HDD -> {
                sb.append(" | ổ cứng hdd lưu trữ dung lượng lớn sao lưu dữ liệu bền bỉ");
                if (containsAny(rawFolded, " di dong ", " portable ", " usb ")) {
                    sb.append(" ổ cứng di động gắn ngoài tiện lợi mang đi");
                }
            }
            case FLASH_STORAGE -> sb.append(" | thẻ nhớ usb lưu trữ nhỏ gọn di động chép dữ liệu điện thoại máy ảnh");
            case PSU -> {
                sb.append(" | bộ nguồn máy tính psu cấp điện ổn định an toàn cho hệ thống pc");
                if (containsAny(rawFolded, " 750w ", " 850w ", " 1000w ", " 1200w ", " gold ", " platinum ")) {
                    sb.append(" nguồn công suất lớn hiệu suất cao cho pc gaming đồ họa");
                }
            }
            case CASE -> {
                sb.append(" | vỏ case thùng máy tính lắp đặt bảo vệ linh kiện tối ưu luồng gió");
                if (containsAny(rawFolded, " kinh ", " tempered glass ", " trang ", " white ", " den ", " black ")) {
                    sb.append(" thẩm mỹ góc máy đẹp trưng bày");
                }
            }
            case COOLING -> sb.append(" | tản nhiệt quạt máy tính làm mát cpu case hạ nhiệt độ máy chạy êm ái mát mẻ");
            case MONITOR -> {
                sb.append(" | màn hình máy tính hiển thị sắc nét làm việc học tập giải trí");
                if (containsAny(rawFolded, " 120hz ", " 144hz ", " 165hz ", " 180hz ", " 200hz ", " 240hz ", " 280hz ", " 300hz ", " 360hz ")) {
                    sb.append(" màn hình chơi game mượt tần số quét cao phản hồi nhanh esports");
                }
                if (containsAny(rawFolded, " 2k ", " 4k ", " uhd ", " oled ", " qd oled ", " proart ", " ips ")) {
                    sb.append(" màu sắc chuẩn xác thiết kế đồ họa chỉnh ảnh dựng phim xem phim đẹp");
                }
            }
            case LAPTOP -> {
                sb.append(" | laptop máy tính xách tay nhỏ gọn di động sinh viên học tập văn phòng làm việc từ xa");
                if (containsAny(rawFolded, " rtx ", " gtx ", " radeon rx ", " gaming ")) {
                    sb.append(" laptop gaming chơi game mượt làm đồ họa kỹ thuật dựng phim");
                } else {
                    sb.append(" mỏng nhẹ tiết kiệm pin mang đi học đi làm");
                }
            }
            case PC_BUILD -> sb.append(" | máy tính để bàn bộ pc lắp sẵn chơi game mượt livestream làm đồ họa học tập làm việc");
            case KEYBOARD -> {
                sb.append(" | bàn phím gõ phím nhập liệu chơi game làm việc văn phòng");
                if (containsAny(rawFolded, " co ", " switch ", " mechanical ")) {
                    sb.append(" bàn phím cơ gõ êm phản hồi tốt độ bền cao");
                }
                if (containsAny(rawFolded, " khong day ", " wireless ", " bluetooth ")) {
                    sb.append(" bàn phím không dây gọn gàng mang đi tiện lợi");
                }
            }
            case MOUSE -> {
                sb.append(" | chuột máy tính điều khiển chính xác làm việc chơi game");
                if (containsAny(rawFolded, " khong day ", " wireless ", " bluetooth ")) {
                    sb.append(" chuột không dây gọn nhẹ tiện lợi");
                }
                if (containsAny(rawFolded, " gaming ", " dpi ")) {
                    sb.append(" chuột gaming nhạy mượt");
                }
            }
            case MOUSEPAD -> sb.append(" | lót chuột bàn di chuột bề mặt mịn di chuột mượt mà chính xác");
            case HEADSET -> sb.append(" | tai nghe âm thanh rõ nét nghe nhạc chơi game học online họp trực tuyến micro đàm thoại");
            case SPEAKER -> sb.append(" | loa máy tính soundbar nghe nhạc xem phim giải trí âm thanh sống động");
            case WEBCAM -> sb.append(" | webcam camera gọi video học online họp trực tuyến zoom teams livestream hình ảnh rõ nét");
        }
    }

    private static boolean hasHighCoreOrTierCpu(String rawFolded) {
        if (containsAny(rawFolded, " ryzen 7 ", " ryzen 9 ", " core i7 ", " core i9 ", " ultra 7 ", " ultra 9 ", " 16 luong ", " 20 ", " 24 ", " 28 ")) {
            return true;
        }
        Matcher m = Pattern.compile("\\b(\\d{1,2})\\s+nhan\\b").matcher(rawFolded);
        while (m.find()) {
            try {
                if (Integer.parseInt(m.group(1)) >= 8)
                    return true;
            } catch (NumberFormatException ignored) {
            }
        }
        return false;
    }

    private static void appendField(StringBuilder sb, String value) {
        if (value != null && !value.isBlank()) {
            if (!sb.isEmpty())
                sb.append(" · ");
            sb.append(value.trim());
        }
    }

    // =========================================================================
    // Local 256-Dimensional Semantic Vectorizer (Vietnamese + English PC Domain)
    // =========================================================================

    private record ConceptRule(int axis, float weight, String[] triggers) {
    }

    private static final List<ConceptRule> CONCEPT_RULES = List.of(
            new ConceptRule(0, 3.0f, new String[]{"cpu", "vi xu ly", "bo xu ly", "chip", "processor", "ryzen", "core i", "core ultra", "socket am4", "socket am5", "socket 1700", "socket 1851", "tdp", "x3d", "v cache"}),
            new ConceptRule(1, 3.0f, new String[]{"vga", "gpu", "card do hoa", "card man hinh", "card roi", "geforce", "radeon", "rtx", "gtx", "gddr6", "gddr7", "vram", "stream processor"}),
            new ConceptRule(2, 3.0f, new String[]{"mainboard", "bo mach chu", "micro atx", "atx", "itx", "khe ram", "b650", "b760", "z790", "z890", "h610", "x870"}),
            new ConceptRule(3, 3.0f, new String[]{"ram", "bo nho trong", "bo nho ram", "memory", "ddr5", "ddr4", "cl36", "cl30", "nang cap ram", "bo nho da nhiem"}),
            new ConceptRule(4, 3.0f, new String[]{"ssd", "nvme", "m.2", "pcie 4.0", "pcie 5.0", "toc do doc", "toc do ghi", "sata iii"}),
            new ConceptRule(5, 3.0f, new String[]{"hdd", "o cung co", "o cung di dong", "sao luu"}),
            new ConceptRule(6, 2.8f, new String[]{"the nho", "microsd", "sdxc", "flash", "usb"}),
            new ConceptRule(7, 3.0f, new String[]{"nguon may tinh", "bo nguon", "psu", "80 plus", "cybenetics", "modular", "cong suat"}),
            new ConceptRule(8, 3.0f, new String[]{"vo case", "case may tinh", "thung may", "mid tower", "airflow", "tempered glass"}),
            new ConceptRule(9, 3.0f, new String[]{"tan nhiet", "quat may tinh", "fan case", "lam mat", "tan nhiet khi", "tan nhiet nuoc", "aio", "do on"}),
            new ConceptRule(10, 3.0f, new String[]{"man hinh", "monitor", "inch", "tan so quet", "tam nen", "ips", "oled", "full hd", "2k", "4k", "uhd", "144hz", "180hz", "240hz", "300hz"}),
            new ConceptRule(11, 3.0f, new String[]{"laptop", "may tinh xach tay", "notebook", "ultrabook", "win 11", "he dieu hanh", "mong nhe"}),
            new ConceptRule(12, 3.0f, new String[]{"pc gaming", "may bo", "may tinh de ban", "may tinh ban", "thung pc", "bo pc"}),
            new ConceptRule(13, 3.0f, new String[]{"ban phim", "keyboard", "phim co", "switch", "keycap", "tkl"}),
            new ConceptRule(14, 3.0f, new String[]{"chuot", "mouse", "dpi"}),
            new ConceptRule(15, 3.0f, new String[]{"lot chuot", "ban di chuot", "pad chuot", "mousepad"}),
            new ConceptRule(16, 3.0f, new String[]{"tai nghe", "headset", "headphone", "earphone", "microphone", "mic"}),
            new ConceptRule(17, 3.0f, new String[]{"loa", "soundbar", "speaker", "am thanh"}),
            new ConceptRule(18, 3.0f, new String[]{"webcam", "khung hinh", "livestream", "camera"}),
            new ConceptRule(19, 2.6f, new String[]{"choi game", "chien game", "game", "gaming", "fps", "muot", "aaa", "esports", "v cache", "x3d", "tan so quet cao", "144hz", "180hz", "240hz", "300hz", "rtx", "radeon"}),
            new ConceptRule(20, 2.5f, new String[]{"do hoa", "thiet ke", "dung phim", "render", "edit video", "3d", "photoshop", "premiere", "blender", "autocad", "sang tao", "proart", "2k", "4k", "oled", "ips", "16gb", "32gb"}),
            new ConceptRule(21, 2.4f, new String[]{"da nhiem", "mo nhieu tab", "nhieu ung dung", "lap trinh", "code", "may ao", "docker", "32gb", "64gb", "16 luong"}),
            new ConceptRule(22, 2.4f, new String[]{"tiet kiem dien", "mat me", "it ton dien", "em ai", "65w", "45w", "35w", "hoc tap", "van phong", "sinh vien", "mong nhe", "do hoa tich hop"}),
            new ConceptRule(23, 2.4f, new String[]{"toc do cao", "sieu nhanh", "nhanh", "khoi dong nhanh", "load game", "chep file", "copy", "bang thong", "nvme", "pcie", "ddr5", "6000mhz", "5600mt"}),
            new ConceptRule(24, 2.4f, new String[]{"khong day", "wireless", "bluetooth", "di dong", "portable", "mang di", "gon nhe"}),
            new ConceptRule(25, 2.1f, new String[]{"dung luong lon", "luu tru nhieu", "bo nho lon", "1tb", "2tb", "4tb", "32gb", "64gb", "96mb", "104mb"}),
            new ConceptRule(26, 2.2f, new String[]{"cao cap", "manh nhat", "dinh cao", "flagship", "hi end", "pro", "ultra 9", "ryzen 9", "x3d", "rtx 50", "850w", "1000w", "platinum", "gold", "x870", "z890", "cong suat lon"}),
            new ConceptRule(27, 2.1f, new String[]{"gia re", "tam trung", "tiet kiem", "hop ly", "ngan sach", "pho thong", "ryzen 5", "core i5", "ultra 5", "evo", "bronze", "550w"}),
            new ConceptRule(28, 2.4f, new String[]{"hoc online", "hop truc tuyen", "goi video", "zoom", "meet", "teams", "livestream", "stream", "microphone", "webcam"}),
            new ConceptRule(29, 2.2f, new String[]{"phim co", "go em", "switch", "dpi", "cam bien", "phan hoi", "chinh xac", "0.3 ms", "0.5 ms", "1 ms"}),
            new ConceptRule(30, 1.9f, new String[]{"rgb", "led", "kinh cuong luc", "tempered glass", "trang", "den", "bac", "dep", "decor"}),
            new ConceptRule(31, 1.9f, new String[]{"am5", "1851", "ddr5", "pcie 5.0", "atx 3.1", "wifi 7", "wifi 6", "gddr7", "the he moi", "nang cap"})
    );

    private static final Set<String> STOP_WORDS = Set.of(
            "la", "cua", "va", "voi", "nhung", "cac", "mot", "duoc", "khi", "theo", "nay",
            "rat", "can", "muon", "tim", "mua", "nao", "chua", "xem", "docs"
    );

    private static final Pattern VIETNAMESE_TO = Pattern.compile("(?<!\\p{L})đến(?!\\p{L})");

    public float[] computeLocalEmbedding(String rawText, boolean isDocument) {
        float[] vec = new float[LOCAL_DIMENSIONS];
        if (rawText == null || rawText.isBlank())
            return vec;

        // Bỏ chữ "đến" trước khi bỏ dấu, kẻo nó thành "den" và bị tính là màu đen.
        String lower = VIETNAMESE_TO.matcher(normalizeText(rawText)).replaceAll(" ");
        String folded = foldDiacritics(lower);
        String paddedFolded = " " + normalizeForMatch(folded) + " ";
        String paddedLower = " " + normalizeForMatch(lower) + " ";

        // 1. Activate semantic concept dimensions (0..31) with boundary-safe matching
        for (ConceptRule rule : CONCEPT_RULES) {
            int matches = 0;
            for (String trigger : rule.triggers()) {
                if (matchesTrigger(paddedFolded, paddedLower, trigger)) {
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
            if (STOP_WORDS.contains(tok) || tok.length() < 2)
                continue;

            projectHash(vec, "u:" + tok, 1.35f, hashSpace);

            if (i + 1 < foldedTokens.size()) {
                String next = foldedTokens.get(i + 1);
                if (!STOP_WORDS.contains(next)) {
                    projectHash(vec, "b:" + tok + "_" + next, 1.15f, hashSpace);
                }
            }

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

    private static boolean matchesTrigger(String paddedFolded, String paddedLower, String trigger) {
        if ("x3d".equals(trigger) || "v cache".equals(trigger)) {
            return paddedFolded.contains(trigger);
        }
        String spaced = " " + trigger + " ";
        return paddedFolded.contains(spaced) || paddedLower.contains(spaced);
    }

    private static String normalizeForMatch(String text) {
        if (text == null || text.isBlank())
            return "";
        String folded = foldDiacritics(text.toLowerCase(Locale.ROOT));
        return folded.replaceAll("[^\\p{L}\\p{N}.]+", " ").replaceAll("\\s+", " ").trim();
    }

    private static void projectHash(float[] vec, String feature, float weight, int hashSpace) {
        int h = murmurHash3(feature);
        int dim = CONCEPT_DIMENSIONS + (Math.abs(h) % hashSpace);
        float sign = (h & 1) == 0 ? 1.0f : -1.0f;
        vec[dim] += sign * weight;
    }

    public static double cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length)
            return 0.0;
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA <= 1e-12 || normB <= 1e-12)
            return 0.0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * Khớp theo từ nguyên vẹn: "in" không được tính là có trong "gaming", "ghế" không có trong "nghe".
     * Chỉ từ đang gõ dở (câu một từ, hoặc từ cuối từ 3 ký tự) mới được khớp phần đầu.
     */
    private double lexicalMatchScore(String rawQuery, Product p, String singleTerm) {
        List<String> queryWords = words(rawQuery);
        if (queryWords.isEmpty())
            return 0.0;
        String phrase = String.join(" ", queryWords);
        boolean singleWord = queryWords.size() == 1;
        boolean lastMayBePartial = singleWord || queryWords.get(queryWords.size() - 1).length() >= 3;

        String name = String.join(" ", words(p.getName()));
        String code = String.join(" ", words(p.getCode()));
        if (containsPhrase(name, phrase, lastMayBePartial) || containsPhrase(code, phrase, lastMayBePartial)) {
            return 1.0;
        }
        String brand = String.join(" ", words(p.getBrand()));
        String summary = String.join(" ", words(p.getConfigSummary()));
        if (containsPhrase(summary, phrase, lastMayBePartial) || brand.equals(phrase)) {
            return 0.85;
        }
        List<String> qTokens = queryWords.stream()
                .filter(t -> !STOP_WORDS.contains(t) && (t.length() >= 2 || singleWord))
                .toList();
        if (qTokens.isEmpty())
            return 0.0;

        Set<String> targetWords = new HashSet<>(words(p.getName() + " " + p.getCode() + " " + brand + " " + summary));
        if (p.getCategory() != null)
            targetWords.addAll(words(p.getCategory().getName()));
        for (Map.Entry<CategoryAttribute, String> spec : p.getSpecs()) {
            targetWords.addAll(words(spec.getValue()));
        }

        double matchedScore = 0.0;
        for (String qt : qTokens) {
            if (targetWords.contains(qt)) {
                matchedScore += 1.0;
            } else if ((qt.length() >= 3 || singleWord) && targetWords.stream().anyMatch(w -> w.startsWith(qt))) {
                matchedScore += 0.85;
            }
        }
        if (matchedScore == 0.0 && singleTerm.length() >= 5 && singleTerm.chars().allMatch(Character::isLetter)
 && targetWords.stream().anyMatch(word -> oneTypoApart(singleTerm, word))) {
            return 0.67;
        }
        return matchedScore / qTokens.size();
    }

    /** Các từ đã bỏ dấu; dấu chấm chỉ giữ khi nằm giữa hai chữ số ("24.5"); "rtx5060" tách như "rtx 5060". */
    private static List<String> words(String text) {
        String normalized = normalizeForMatch(text).replaceAll("(?<!\\d)\\.|\\.(?!\\d)", " ")
                .replaceAll("(?<=[a-z]{3})(?=\\d{3})", " ").trim();
        return normalized.isEmpty() ? List.of() : Arrays.asList(normalized.split("\\s+"));
    }

    private static boolean containsPhrase(String text, String phrase, boolean lastMayBePartial) {
        return (" " + text + " ").contains(" " + phrase + (lastMayBePartial ? "" : " "));
    }

    private static boolean touchesConcept(float[] queryVector) {
        for (int i = 0; i < Math.min(CONCEPT_DIMENSIONS, queryVector.length); i++) {
            if (queryVector[i] != 0f)
                return true;
        }
        return false;
    }

    /** Từ nối đứng giữa thứ cần mua và thứ nó đi kèm: "nguồn <cho> rtx 5060", "main <hợp với> ryzen 7". */
    private static final Pattern PURPOSE = Pattern.compile(" (?:cho|hop voi|di voi|lap voi|dung voi|tuong thich voi) ");

    private static boolean oneTypoApart(String query, String word) {
        if (Math.abs(query.length() - word.length()) > 1)
            return false;
        String shorter = query.length() <= word.length() ? query : word;
        String longer = query.length() <= word.length() ? word : query;
        int mismatch = 0;
        while (mismatch < shorter.length() && shorter.charAt(mismatch) == longer.charAt(mismatch))
            mismatch++;
        if (shorter.length() != longer.length()) {
            return longer.regionMatches(mismatch + 1, shorter, mismatch, shorter.length() - mismatch);
        }
        int remaining = shorter.length() - mismatch - 1;
        return remaining >= 0 && (longer.regionMatches(mismatch + 1, shorter, mismatch + 1, remaining)
 || (remaining >= 1 && shorter.charAt(mismatch) == longer.charAt(mismatch + 1)
 && shorter.charAt(mismatch + 1) == longer.charAt(mismatch)
 && longer.regionMatches(mismatch + 2, shorter, mismatch + 2, remaining - 1)));
    }

    /**
     * Detects explicit hardware/product categories requested in a user query,
     * masking multi-word phrases first so composite terms (e.g. "card màn hình", "lót chuột")
     * are never confused with "màn hình" or "chuột".
     */
    public Set<HardwareCategory> detectQueryCategories(String query) {
        String text = " " + normalizeForMatch(query) + " ";
        Matcher purpose = PURPOSE.matcher(text);
        if (purpose.find()) {
            // Chỉ phần đứng trước từ nối là thứ khách cần; nếu phần đó không nêu loại nào thì xét cả câu.
            Set<HardwareCategory> wanted = categoriesIn(text.substring(0, purpose.start() + 1));
            if (!wanted.isEmpty())
                return wanted;
        }
        return categoriesIn(text);
    }

    private static final String[] GAMING_MACHINE = {
            " may choi game ", " may chien game ", " may gaming ", " dan may ", " cau hinh choi game "
    };

    private static boolean isGenericMachine(String query) {
        String text = " " + normalizeForMatch(query) + " ";
        return maskIfPresent(text, GAMING_MACHINE) || text.contains(" may tinh ");
    }

    /** {@code text} đã chuẩn hóa và có dấu cách ở hai đầu. */
    private Set<HardwareCategory> categoriesIn(String text) {
        String masked = text;
        EnumSet<HardwareCategory> types = EnumSet.noneOf(HardwareCategory.class);

        if (maskIfPresent(masked, " card man hinh ", " card do hoa ", " card roi ", " vga ", " gpu ", " geforce ", " radeon ")) {
            types.add(HardwareCategory.VGA);
            masked = maskReplace(masked, " card man hinh ", " card do hoa ", " card roi ", " vga ", " gpu ", " geforce ", " radeon ");
        }
        if (maskIfPresent(masked, " lot chuot ", " ban di chuot ", " pad chuot ", " mousepad ")) {
            types.add(HardwareCategory.MOUSEPAD);
            masked = maskReplace(masked, " lot chuot ", " ban di chuot ", " pad chuot ", " mousepad ");
        }
        if (maskIfPresent(masked, " ban phim ", " keyboard ", " keycap ")) {
            types.add(HardwareCategory.KEYBOARD);
            masked = maskReplace(masked, " ban phim ", " keyboard ", " keycap ");
        }
        if (maskIfPresent(masked, " chuot ", " mouse ")) {
            types.add(HardwareCategory.MOUSE);
            masked = maskReplace(masked, " chuot ", " mouse ");
        }
        if (maskIfPresent(masked, " tai nghe ", " headset ", " headphone ", " earphone ")) {
            types.add(HardwareCategory.HEADSET);
            masked = maskReplace(masked, " tai nghe ", " headset ", " headphone ", " earphone ");
        }
        if (maskIfPresent(masked, " loa ", " soundbar ", " speaker ")) {
            types.add(HardwareCategory.SPEAKER);
            masked = maskReplace(masked, " loa ", " soundbar ", " speaker ");
        }
        if (maskIfPresent(masked, " webcam ")) {
            types.add(HardwareCategory.WEBCAM);
            masked = maskReplace(masked, " webcam ");
        }
        if (maskIfPresent(masked, " man hinh ", " monitor ")) {
            types.add(HardwareCategory.MONITOR);
            masked = maskReplace(masked, " man hinh ", " monitor ");
        }
        if (maskIfPresent(masked, " laptop ", " may tinh xach tay ", " notebook ", " ultrabook ", " macbook ")) {
            types.add(HardwareCategory.LAPTOP);
            masked = maskReplace(masked, " laptop ", " may tinh xach tay ", " notebook ", " ultrabook ", " macbook ");
        }
        if (maskIfPresent(masked, " pc gaming ", " may bo ", " may tinh de ban ", " may tinh ban ", " thung pc ", " bo pc ")) {
            types.add(HardwareCategory.PC_BUILD);
            masked = maskReplace(masked, " pc gaming ", " may bo ", " may tinh de ban ", " may tinh ban ", " thung pc ", " bo pc ");
        }
        if (maskIfPresent(masked, " mainboard ", " bo mach chu ", " main may tinh ", " main ")) {
            types.add(HardwareCategory.MAINBOARD);
            masked = maskReplace(masked, " mainboard ", " bo mach chu ", " main may tinh ", " main ");
        }
        if (maskIfPresent(masked, " nguon may tinh ", " bo nguon ", " psu ", " nguon ")) {
            types.add(HardwareCategory.PSU);
            masked = maskReplace(masked, " nguon may tinh ", " bo nguon ", " psu ", " nguon ");
        }
        if (maskIfPresent(masked, " tan nhiet ", " quat may tinh ", " quat case ", " fan case ", " aio ")) {
            types.add(HardwareCategory.COOLING);
            masked = maskReplace(masked, " tan nhiet ", " quat may tinh ", " quat case ", " fan case ", " aio ");
        }
        if (maskIfPresent(masked, " vo case ", " case may tinh ", " thung may ", " case ")) {
            types.add(HardwareCategory.CASE);
            masked = maskReplace(masked, " vo case ", " case may tinh ", " thung may ", " case ");
        }
        if (maskIfPresent(masked, " o cung di dong ", " o cung co ", " hdd ")) {
            types.add(HardwareCategory.HDD);
            masked = maskReplace(masked, " o cung di dong ", " o cung co ", " hdd ");
        }
        if (maskIfPresent(masked, " ssd ", " nvme ", " m.2 ")) {
            types.add(HardwareCategory.SSD);
            masked = maskReplace(masked, " ssd ", " nvme ", " m.2 ");
        }
        if (!types.contains(HardwareCategory.SSD) && !types.contains(HardwareCategory.HDD)
 && maskIfPresent(masked, " o cung ", " luu tru ")) {
            types.add(HardwareCategory.SSD);
            types.add(HardwareCategory.HDD);
        }
        boolean hasOtherUsbContext = masked.contains(" o cung ") || !types.isEmpty();
        if (maskIfPresent(masked, " the nho ", " microsd ", " sdxc ") || (!hasOtherUsbContext && masked.contains(" usb "))) {
            types.add(HardwareCategory.FLASH_STORAGE);
        }
        if (maskIfPresent(masked, " ram ", " bo nho trong ", " bo nho da nhiem ", " ddr4 ", " ddr5 ")) {
            types.add(HardwareCategory.RAM);
        }
        if (maskIfPresent(masked, " cpu ", " vi xu ly ", " bo xu ly ", " chip ", " ryzen ", " core i ", " core ultra ")) {
            types.add(HardwareCategory.CPU);
        }

        // Composite system rule: querying a laptop or desktop build with specs must not penalize the system.
        if (types.contains(HardwareCategory.LAPTOP)) {
            return EnumSet.of(HardwareCategory.LAPTOP);
        }
        if (types.contains(HardwareCategory.PC_BUILD)) {
            return EnumSet.of(HardwareCategory.PC_BUILD);
        }
        // "main ryzen 7" là tìm bo mạch cho chip đó, trừ khi khách gõ rõ cả "cpu".
        if (types.contains(HardwareCategory.MAINBOARD) && !text.contains(" cpu ")) {
            types.remove(HardwareCategory.CPU);
        }
        // Cách nói chung chung chỉ được tính khi câu không nêu linh kiện hay thiết bị nào ("ram pc" vẫn là RAM).
        if (types.isEmpty()) {
            if (maskIfPresent(text, GAMING_MACHINE) || text.contains(" pc ")) {
                types.add(HardwareCategory.PC_BUILD);
            } else if (text.contains(" may tinh ")) {
                types.add(HardwareCategory.LAPTOP);
                types.add(HardwareCategory.PC_BUILD);
            }
        }
        return types;
    }

    private static boolean maskIfPresent(String paddedText, String... phrases) {
        for (String phrase : phrases) {
            if (paddedText.contains(phrase))
                return true;
        }
        return false;
    }

    private static String maskReplace(String paddedText, String... phrases) {
        String out = paddedText;
        for (String phrase : phrases) {
            out = out.replace(phrase, " ");
        }
        return out;
    }

    public HardwareCategory detectProductCategory(Product p) {
        Category cat = p.getCategory();
        if (cat != null) {
            HardwareCategory fromCat = categoryFromName(cat.getName());
            if (fromCat != null)
                return fromCat;
            if (cat.getParent() != null) {
                HardwareCategory fromParent = categoryFromName(cat.getParent().getName());
                if (fromParent != null)
                    return fromParent;
            }
        }
        String code = p.getCode() == null ? "" : p.getCode().toLowerCase(Locale.ROOT);
        if (code.startsWith("cpu-") || code.startsWith("ps-cpu-"))
            return HardwareCategory.CPU;
        if (code.startsWith("vga-") || code.startsWith("ps-vga-"))
            return HardwareCategory.VGA;
        if (code.startsWith("ps-mb-"))
            return HardwareCategory.MAINBOARD;
        if (code.startsWith("ram-") || code.startsWith("ps-ram-"))
            return HardwareCategory.RAM;
        if (code.startsWith("ssd-") || code.startsWith("ps-ssd-"))
            return HardwareCategory.SSD;
        if (code.startsWith("ps-hdd-"))
            return HardwareCategory.HDD;
        if (code.startsWith("ps-card-") || code.startsWith("ps-usb-"))
            return HardwareCategory.FLASH_STORAGE;
        if (code.startsWith("ps-psu-"))
            return HardwareCategory.PSU;
        if (code.startsWith("ps-case-"))
            return HardwareCategory.CASE;
        if (code.startsWith("ps-cool-") || code.startsWith("ps-fan-"))
            return HardwareCategory.COOLING;
        if (code.startsWith("ps-mon-"))
            return HardwareCategory.MONITOR;
        if (code.startsWith("ps-lap-"))
            return HardwareCategory.LAPTOP;
        if (code.startsWith("ps-pc-"))
            return HardwareCategory.PC_BUILD;
        if (code.startsWith("ps-kb-"))
            return HardwareCategory.KEYBOARD;
        if (code.startsWith("ps-mou-"))
            return HardwareCategory.MOUSE;
        if (code.startsWith("ps-pad-"))
            return HardwareCategory.MOUSEPAD;
        if (code.startsWith("ps-hs-"))
            return HardwareCategory.HEADSET;
        if (code.startsWith("ps-spk-"))
            return HardwareCategory.SPEAKER;
        if (code.startsWith("ps-cam-"))
            return HardwareCategory.WEBCAM;
        return categoryFromName(p.getConfigSummary());
    }

    private static HardwareCategory categoryFromName(String raw) {
        if (raw == null || raw.isBlank())
            return null;
        String f = " " + normalizeForMatch(raw) + " ";
        if (f.contains(" lot chuot ") || f.contains(" mousepad "))
            return HardwareCategory.MOUSEPAD;
        if (f.contains(" card man hinh ") || f.contains(" card do hoa ") || f.contains(" vga "))
            return HardwareCategory.VGA;
        if (f.contains(" tan nhiet ") || f.contains(" quat may tinh ") || f.contains(" fan case "))
            return HardwareCategory.COOLING;
        if (f.contains(" nguon may tinh ") || f.contains(" psu "))
            return HardwareCategory.PSU;
        if (f.contains(" vo case ") || f.contains(" case "))
            return HardwareCategory.CASE;
        if (f.contains(" mainboard "))
            return HardwareCategory.MAINBOARD;
        if (f.contains(" the nho ") || f.contains(" usb "))
            return HardwareCategory.FLASH_STORAGE;
        if (f.contains(" hdd "))
            return HardwareCategory.HDD;
        if (f.contains(" ssd "))
            return HardwareCategory.SSD;
        if (f.contains(" ram "))
            return HardwareCategory.RAM;
        if (f.contains(" cpu "))
            return HardwareCategory.CPU;
        if (f.contains(" laptop "))
            return HardwareCategory.LAPTOP;
        if (f.contains(" pc gaming ") || f.contains(" may bo "))
            return HardwareCategory.PC_BUILD;
        if (f.contains(" man hinh "))
            return HardwareCategory.MONITOR;
        if (f.contains(" ban phim "))
            return HardwareCategory.KEYBOARD;
        if (f.contains(" chuot "))
            return HardwareCategory.MOUSE;
        if (f.contains(" tai nghe "))
            return HardwareCategory.HEADSET;
        if (f.contains(" loa "))
            return HardwareCategory.SPEAKER;
        if (f.contains(" webcam "))
            return HardwareCategory.WEBCAM;
        return null;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n))
                return true;
        }
        return false;
    }

    private static float[] l2Normalize(float[] v) {
        double sumSq = 0.0;
        for (float x : v)
            sumSq += (double) x * x;
        if (sumSq <= 1e-12)
            return v;
        float inv = (float) (1.0 / Math.sqrt(sumSq));
        for (int i = 0; i < v.length; i++)
            v[i] *= inv;
        return v;
    }

    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}.+-]+");

    private static String normalizeText(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).trim();
    }

    public static String foldDiacritics(String s) {
        if (s == null || s.isEmpty())
            return "";
        String decomposed = Normalizer.normalize(s, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D');
    }

    private static List<String> tokenize(String text) {
        if (text == null || text.isBlank())
            return List.of();
        String[] parts = NON_ALNUM.split(text);
        List<String> out = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (!p.isBlank())
                out.add(p);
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
            if (i > 0)
                sb.append(',');
            sb.append(String.format(Locale.ROOT, "%.5f", vec[i]));
        }
        sb.append(']');
        return sb.toString();
    }

    private static float[] parseVectorJson(String json) {
        if (json == null || json.isBlank())
            return new float[0];
        String trimmed = json.trim();
        if (trimmed.startsWith("["))
            trimmed = trimmed.substring(1);
        if (trimmed.endsWith("]"))
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        if (trimmed.isBlank())
            return new float[0];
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
