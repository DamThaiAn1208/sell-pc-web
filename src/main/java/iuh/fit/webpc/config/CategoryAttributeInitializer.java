package iuh.fit.webpc.config;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Chạy sau dữ liệu demo: tạo thông số mặc định cho các loại và điền thông số cho linh kiện mẫu. */
@Component
@Order(100)
public class CategoryAttributeInitializer implements ApplicationRunner {
    @PersistenceContext
    private EntityManager em;
    private final boolean seedDemo;
    private final ResourcePatternResolver resources;

    public CategoryAttributeInitializer(@Value("${app.seed-demo:false}") boolean seedDemo,
                                        ResourcePatternResolver resources) {
        this.seedDemo = seedDemo;
        this.resources = resources;
    }

    private record Edition(String value, String previous) {
        boolean matchesPrevious(String current) {
            return previous != null && previous.equals(current);
        }
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        em.createQuery("select c from Category c", Category.class).getResultList()
                .forEach(category -> CategoryAttributeDefaults.ensure(em, category));
        if (seedDemo) {
            em.flush();
            applyDemoCatalog();
        }
    }

    private void applyDemoCatalog() {
        var catalog = readCatalog();
        var definitions = em.createQuery("select a from CategoryAttribute a", CategoryAttribute.class).getResultList().stream()
                .collect(Collectors.groupingBy(a -> a.getCategory().getId(),
                        Collectors.toMap(CategoryAttribute::getCode, Function.identity())));
        for (Product product : em.createQuery("select p from Product p where p.code in :codes", Product.class)
                .setParameter("codes", catalog.keySet()).getResultList()) {
            Map<String, CategoryAttribute> fields = definitions.getOrDefault(product.getCategory().getId(), Map.of());
            catalog.get(product.getCode()).forEach((key, edit) -> applyEdit(product, fields.get(key), key, edit));
        }
    }

    private static void applyEdit(Product product, CategoryAttribute field, String key, Edition edit) {
        switch (key) {
            case "@name" -> {
                if (edit.matchesPrevious(product.getName())) {
                    if ((product.getName() + ".").equals(product.getDescription())) {
                        product.setDescription(edit.value() + ".");
                    }
                    product.setName(edit.value());
                }
            }
            case "@summary" -> {
                if (edit.matchesPrevious(product.getConfigSummary()))
                    product.setConfigSummary(edit.value());
            }
            case "@image" -> {
                if (edit.matchesPrevious(product.getImageUrl()) && !product.getImages().contains(edit.value())) {
                    product.getImages().add(edit.value());
                }
            }
            default -> {
                if (field == null)
                    return;
                String current = product.getAttributes().get(field);
                if (current == null || edit.matchesPrevious(current)) {
                    product.getAttributes().put(field, edit.value());
                }
            }
        }
    }

    private Map<String, Map<String, Edition>> readCatalog() {
        Map<String, Map<String, Edition>> catalog = new LinkedHashMap<>();
        try {
            for (Resource resource : resources.getResources("classpath*:/catalog/specs-*.tsv")) {
                try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    int row = 0;
                    while ((line = reader.readLine()) != null) {
                        row++;
                        if (line.isBlank() || line.startsWith("#") || line.startsWith("code\tattribute\tvalue"))
                            continue;
                        String[] columns = line.split("\t", -1);
                        if (columns.length < 3 || columns.length > 4 || columns[0].isBlank() || columns[1].isBlank()
 || columns[2].isBlank() || columns[2].length() > 500) {
                            throw new IllegalStateException(resource.getFilename() + ":" + row + ": invalid catalog row");
                        }
                        var fields = catalog.computeIfAbsent(columns[0], code -> new LinkedHashMap<>());
                        var edit = new Edition(columns[2], columns.length == 4 ? columns[3] : null);
                        if (fields.putIfAbsent(columns[1], edit) != null) {
                            throw new IllegalStateException(resource.getFilename() + ":" + row + ": duplicate catalog field");
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read demo catalog specifications", e);
        }
        return catalog;
    }
}
