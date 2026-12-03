package iuh.fit.webpc.service;

import iuh.fit.webpc.entity.PcComponent;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.entity.ProductComponentReference;
import iuh.fit.webpc.repository.ProductRepository;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;

@Service
public class ProductShoppingLinks {
    private final ProductRepository products;
    private final Map<String, String> manufacturers = new HashMap<>();
    private final Map<String, Map<String, DefaultComponent>> defaultComponents = new HashMap<>();

    private record DefaultComponent(String value, String name, String sku, String url) {
    }

    public record ComponentDestination(String name, Long productId, String manufacturerUrl) {
    }

    public ProductShoppingLinks(ProductRepository products, ResourcePatternResolver resources) throws IOException {
        this.products = products;
        for (Resource resource : resources.getResources("classpath*:/catalog/manufacturer-*.tsv")) {
            read(resource, 2, row -> {
                if (manufacturers.putIfAbsent(row[0], httpsUrl(row[1])) != null) {
                    throw new IllegalArgumentException("duplicate product code");
                }
            });
        }
        for (Resource resource : resources.getResources("classpath*:/catalog/pc-components.tsv")) {
            read(resource, 6, row -> {
                var fields = defaultComponents.computeIfAbsent(row[0], code -> new HashMap<>());
                var component = new DefaultComponent(row[2], row[3], row[4], row[5].isBlank() ? null : httpsUrl(row[5]));
                if (fields.putIfAbsent(row[1], component) != null) {
                    throw new IllegalArgumentException("duplicate component");
                }
            });
        }
    }

    public String manufacturerUrl(Product product) {
        if (product.getCategory().isPcBuild())
            return null;
        return product.getManufacturerUrl() != null ? product.getManufacturerUrl() : catalogManufacturerUrl(product.getCode());
    }

    public String catalogManufacturerUrl(String code) {
        return manufacturers.get(code);
    }

    public Map<String, ComponentDestination> components(Product build) {
        if (!build.getCategory().isPcBuild())
            return Map.of();
        Map<String, DefaultComponent> defaults = defaultComponents.getOrDefault(build.getCode(), Map.of());
        var values = build.getSpecs().stream().collect(Collectors.toMap(entry -> entry.getKey().getCode(), Map.Entry::getValue));
        var skus = defaults.values().stream().map(DefaultComponent::sku).filter(sku -> !sku.isBlank()).distinct().toList();
        Map<String, Product> available = skus.isEmpty() ? Map.of() : products.findAllByCodeIn(skus).stream()
                .collect(Collectors.toMap(Product::getCode, Function.identity()));
        Map<String, ComponentDestination> result = new HashMap<>();
        for (PcComponent part : PcComponent.values()) {
            String key = part.code();
            String value = values.get(key);
            if (value == null)
                continue;
            ProductComponentReference reference = build.getComponentReferences().get(key);
            ComponentDestination destination;
            if (reference != null && value.strip().equalsIgnoreCase(reference.getComponentName())) {
                destination = destination(part, value, reference.getProduct(), reference.getManufacturerUrl());
            } else {
                DefaultComponent fallback = defaults.get(key);
                if (fallback == null || !value.strip().equalsIgnoreCase(fallback.value()))
                    continue;
                String name = fallback.name().isBlank() ? value : fallback.name();
                destination = destination(part, name, available.get(fallback.sku()), fallback.url());
            }
            if (destination != null)
                result.put(key, destination);
        }
        return result;
    }

    private ComponentDestination destination(PcComponent part, String name, Product candidate, String url) {
        if (candidate != null && part.matches(candidate.getCategory())) {
            if (candidate.isInStock() && CatalogService.visible(candidate.getCategory())) {
                return new ComponentDestination(name, candidate.getId(), null);
            }
            if (url == null)
                url = manufacturerUrl(candidate);
        }
        return url == null ? null : new ComponentDestination(name, null, url);
    }

    static String httpsUrl(String value) {
        try {
            URI uri = new URI(value.strip());
            String url = uri.toASCIIString();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
 || url.length() > 1000) {
                throw new IllegalArgumentException("Expected an HTTPS address");
            }
            return url;
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid HTTPS address", e);
        }
    }

    private static void read(Resource resource, int columnCount, Consumer<String[]> accept) throws IOException {
        try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            int index = 0;
            for (String line; (line = reader.readLine()) != null;) {
                index++;
                if (line.isBlank() || line.startsWith("#") || line.startsWith("code\t"))
                    continue;
                try {
                    String[] row = line.split("\t", -1);
                    if (row.length != columnCount || row[0].isBlank())
                        throw new IllegalArgumentException("invalid catalog row");
                    accept.accept(row);
                } catch (IllegalArgumentException e) {
                    throw new IllegalStateException(resource.getFilename() + ":" + index + ": " + e.getMessage(), e);
                }
            }
        }
    }
}
