package iuh.fit.webpc.config;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Chạy sau dữ liệu demo: tạo thông số mặc định cho các loại và điền thông số cho linh kiện mẫu. */
@Component
@Order(100)
public class CategoryAttributeInitializer implements ApplicationRunner {
    @PersistenceContext private EntityManager em;
    private final boolean seedDemo;

    public CategoryAttributeInitializer(@Value("${app.seed-demo:false}") boolean seedDemo) {
        this.seedDemo = seedDemo;
    }

    // Lấy theo phần mô tả của sản phẩm demo; không ghi những gì mô tả không nói.
    private static final Map<String, Map<String, String>> DEMO_SPECS = Map.of(
            "CPU-AMD-R5-7600X", Map.of("socket", "AM5", "cores", "6", "threads", "12", "cache", "L3 32MB", "tdp", "105W", "memory_support", "DDR5"),
            "CPU-AMD-R7-7800X3D", Map.of("socket", "AM5", "cores", "8", "threads", "16", "cache", "L3 96MB", "tdp", "120W", "memory_support", "DDR5"),
            "CPU-AMD-R7-9700X", Map.of("socket", "AM5", "cores", "8", "threads", "16", "cache", "L3 32MB", "tdp", "65W", "memory_support", "DDR5"),
            "VGA-AMD-RX7600XT", Map.of("chip", "AMD Radeon RX 7600 XT", "vram", "16GB", "memory_type", "GDDR6", "memory_bus", "128-bit"),
            "SSD-SAM-990EVO-1TB", Map.of("capacity", "1TB", "interface", "PCIe 4.0 x4 / 5.0 x2, NVMe 2.0", "form_factor", "M.2 2280"),
            "SSD-SAM-990PRO-1TB", Map.of("capacity", "1TB", "interface", "PCIe 4.0, NVMe", "form_factor", "M.2 2280"),
            "RAM-COR-VENG-D5-32G-5600", Map.of("memory_type", "DDR5", "capacity", "32GB", "kit", "2 x 16GB", "bus", "5600 MT/s", "latency", "CL36"));

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        em.createQuery("select c from Category c", Category.class).getResultList()
                .forEach(category -> CategoryAttributeDefaults.ensure(em, category));
        em.flush();
        if (seedDemo) DEMO_SPECS.forEach(this::fillDemoProduct);
    }

    /** Chỉ điền khi sản phẩm chưa có thông số nào, nên không ghi đè những gì quản trị viên đã sửa. */
    private void fillDemoProduct(String code, Map<String, String> values) {
        em.createQuery("select p from Product p where p.code = :code", Product.class).setParameter("code", code)
                .getResultStream().findFirst().filter(p -> p.getAttributes().isEmpty()).ifPresent(product ->
                        em.createQuery("select a from CategoryAttribute a where a.category = :c", CategoryAttribute.class)
                                .setParameter("c", product.getCategory()).getResultList().stream()
                                .filter(a -> values.containsKey(a.getCode()))
                                .forEach(a -> product.getAttributes().put(a, values.get(a.getCode()))));
    }
}
