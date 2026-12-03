package iuh.fit.webpc.dto;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.entity.Role;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/** Commands accepted by the administration UI. Entity IDs are rechecked by services. */
public final class AdminForms {
    private AdminForms() {
    }

    @Getter
    @Setter
    public static class ProductForm {
        private Long id;
        private String code;
        private String name;
        private Long categoryId;
        private String brand;
        private String configSummary;
        /** Khóa là id của category_attributes. */
        private Map<Long, String> attributes = new LinkedHashMap<>();
        private String description;
        private BigDecimal price;
        private String imageUrl = "/images/product-pc.svg";
        private String manufacturerUrl;
        private Map<String, String> componentProductCodes = new LinkedHashMap<>();
        private Map<String, String> componentManufacturerUrls = new LinkedHashMap<>();
        private String additionalImages;
        private boolean active = true;
        private int lowStockThreshold = 5;

        public static ProductForm from(Product p) {
            ProductForm f = new ProductForm();
            f.id = p.getId();
            f.code = p.getCode();
            f.name = p.getName();
            f.categoryId = p.getCategory() == null ? null : p.getCategory().getId();
            f.brand = p.getBrand();
            f.configSummary = p.getConfigSummary();
            p.getAttributes().forEach((attribute, value) -> f.attributes.put(attribute.getId(), value));
            f.description = p.getDescription();
            f.price = p.getPrice();
            f.imageUrl = p.getImageUrl();
            f.manufacturerUrl = p.getManufacturerUrl();
            if (p.getCategory() != null && p.getCategory().isPcBuild()) {
                p.getComponentReferences().forEach((key, reference) -> {
                    if (reference.getProduct() != null) {
                        f.componentProductCodes.put(key, reference.getProduct().getCode());
                    }
                    f.componentManufacturerUrls.put(key, reference.getManufacturerUrl());
                });
            }
            f.additionalImages = String.join("\n", p.getImages());
            f.active = p.isActive();
            f.lowStockThreshold = p.getLowStockThreshold();
            return f;
        }
    }

    @Getter
    @Setter
    public static class CategoryForm {
        private Long id;
        private String name;
        private Long parentId;
        private int sortOrder;
        private boolean active = true;

        public static CategoryForm from(Category c) {
            CategoryForm f = new CategoryForm();
            f.id = c.getId();
            f.name = c.getName();
            f.parentId = c.getParent() == null ? null : c.getParent().getId();
            f.sortOrder = c.getSortOrder();
            f.active = c.isActive();
            return f;
        }
    }

    @Getter
    @Setter
    public static class ReceiptForm {
        private String requestKey;
        private Long supplierId;
        private List<ReceiptLine> lines = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class ReceiptLine {
        private Long productId;
        private Integer quantity;
        private BigDecimal unitCost;
    }

    @Getter
    @Setter
    public static class SupplierForm {
        private String name;
        private String email;
        private String phone;
        private String address;
    }

    @Getter
    @Setter
    public static class AccountForm {
        private String fullName;
        private String email;
        private String phone;
        private String address;
        private Role role;
        private boolean enabled;
    }
}
