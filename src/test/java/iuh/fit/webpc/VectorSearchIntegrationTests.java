package iuh.fit.webpc;

import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.ProductEmbeddingRepository;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.CatalogService;
import iuh.fit.webpc.service.VectorSearchService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:vector-search-test;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=true",
        "app.demo.admin-password=Admin@123456",
        "app.demo.customer-password=Customer@123456",
        "app.mail-mode=console"
})
@ActiveProfiles("test")
class VectorSearchIntegrationTests {
    @Autowired CatalogService catalog;
    @Autowired VectorSearchService vectorSearch;
    @Autowired ProductRepository products;
    @Autowired ProductEmbeddingRepository embeddings;

    @Test
    void demoProductsAreIndexedInVectorDatabaseAndSupportNaturalLanguageSemanticSearch() {
        List<Product> all = products.findAll();
        vectorSearch.ensureIndexed(all);
        assertThat(embeddings.count()).isEqualTo(all.size());

        // 1. Natural language query for fast storage / graphics work (no exact title words "Samsung" or "NVMe")
        var storageSearch = catalog.searchSemantic(
                "ổ cứng tốc độ cao làm đồ họa", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(storageSearch.semanticActive()).isTrue();
        assertThat(storageSearch.page().getContent()).isNotEmpty();
        assertThat(storageSearch.page().getContent().get(0).getCode()).startsWith("SSD-SAM-990");
        assertThat(storageSearch.matchScores()).containsKey(storageSearch.page().getContent().get(0).getId());

        // 2. Natural language query for smooth gaming
        var gamingSearch = catalog.searchSemantic(
                "máy chơi game mượt fps cao", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(gamingSearch.page().getContent()).isNotEmpty();
        List<String> topGamingCodes = gamingSearch.page().getContent().stream().limit(2).map(Product::getCode).toList();
        assertThat(topGamingCodes).anyMatch(code -> code.equals("CPU-AMD-R7-7800X3D") || code.equals("VGA-AMD-RX7600XT"));

        // 3. Natural language query for multitasking memory
        var ramSearch = catalog.searchSemantic(
                "bộ nhớ đa nhiệm mở nhiều tab", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(ramSearch.page().getContent()).isNotEmpty();
        assertThat(ramSearch.page().getContent().get(0).getCode()).isEqualTo("RAM-COR-VENG-D5-32G-5600");

        // 4. Natural language query for power-efficient cool chip
        var efficientCpuSearch = catalog.searchSemantic(
                "chip tiết kiệm điện mát mẻ", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(efficientCpuSearch.page().getContent()).isNotEmpty();
        assertThat(efficientCpuSearch.page().getContent().get(0).getCode()).isEqualTo("CPU-AMD-R7-9700X");

        // 5. Unaccented Vietnamese query works seamlessly
        var unaccentedSearch = catalog.searchSemantic(
                "o cung luu tru toc do cao", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(unaccentedSearch.page().getContent()).isNotEmpty();
        assertThat(unaccentedSearch.page().getContent().get(0).getCode()).startsWith("SSD-SAM-990");
    }
}

