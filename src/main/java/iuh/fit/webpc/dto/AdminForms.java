package iuh.fit.webpc.dto;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.entity.Role;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

/** Commands accepted by the administration UI. Entity IDs are rechecked by services. */
public final class AdminForms {
    private AdminForms() {}

    public static class ProductForm {
        public Long id;
        public String code;
        public String name;
        public Long categoryId;
        public String brand;
        public String configSummary;
        /** Khóa là id của category_attributes. */
        public Map<Long, String> attributes = new LinkedHashMap<>();
        public String description;
        public BigDecimal price;
        public String imageUrl = "/images/product-pc.svg";
        public String manufacturerUrl;
        public Map<String, String> componentProductCodes = new LinkedHashMap<>();
        public Map<String, String> componentManufacturerUrls = new LinkedHashMap<>();
        public String additionalImages;
        public boolean active = true;
        public int lowStockThreshold = 5;

        public static ProductForm from(Product p) {
            ProductForm f = new ProductForm();
            f.id = p.getId(); f.code = p.getCode(); f.name = p.getName();
            f.categoryId = p.getCategory() == null ? null : p.getCategory().getId();
            f.brand = p.getBrand();
            f.configSummary = p.getConfigSummary();
            p.getAttributes().forEach((attribute, value) -> f.attributes.put(attribute.getId(), value));
            f.description = p.getDescription(); f.price = p.getPrice(); f.imageUrl = p.getImageUrl();
            f.manufacturerUrl = p.getManufacturerUrl();
            if (p.getCategory() != null && p.getCategory().isPcBuild()) {
                p.getComponentReferences().forEach((key, reference) -> {
                    if (reference.getProduct() != null) f.componentProductCodes.put(key, reference.getProduct().getCode());
                    f.componentManufacturerUrls.put(key, reference.getManufacturerUrl());
                });
            }
            f.additionalImages = String.join("\n", p.getImages());
            f.active = p.isActive(); f.lowStockThreshold = p.getLowStockThreshold();
            return f;
        }
        public Long getId() { return id; }
        public String getCode() { return code; }
        public String getName() { return name; }
        public Long getCategoryId() { return categoryId; }
        public String getBrand() { return brand; }
        public String getConfigSummary() { return configSummary; }
        public Map<Long, String> getAttributes() { return attributes; }
        public String getDescription() { return description; }
        public BigDecimal getPrice() { return price; }
        public String getImageUrl() { return imageUrl; }
        public String getManufacturerUrl() { return manufacturerUrl; }
        public Map<String, String> getComponentProductCodes() { return componentProductCodes; }
        public Map<String, String> getComponentManufacturerUrls() { return componentManufacturerUrls; }
        public String getAdditionalImages() { return additionalImages; }
        public boolean isActive() { return active; }
        public int getLowStockThreshold() { return lowStockThreshold; }
    }

    public static class CategoryForm {
        public Long id;
        public String name;
        public Long parentId;
        public int sortOrder;
        public boolean active = true;

        public static CategoryForm from(Category c) {
            CategoryForm f = new CategoryForm();
            f.id = c.getId(); f.name = c.getName();
            f.parentId = c.getParent() == null ? null : c.getParent().getId();
            f.sortOrder = c.getSortOrder(); f.active = c.isActive();
            return f;
        }
        public Long getId() { return id; }
        public String getName() { return name; }
        public Long getParentId() { return parentId; }
        public int getSortOrder() { return sortOrder; }
        public boolean isActive() { return active; }
    }

    public static class ReceiptForm {
        public String requestKey;
        public Long supplierId;
        public List<ReceiptLine> lines = new ArrayList<>();
        public String getRequestKey() { return requestKey; }
        public Long getSupplierId() { return supplierId; }
        public List<ReceiptLine> getLines() { return lines; }
    }

    public static class ReceiptLine {
        public Long productId;
        public Integer quantity;
        public BigDecimal unitCost;
        public Long getProductId() { return productId; }
        public Integer getQuantity() { return quantity; }
        public BigDecimal getUnitCost() { return unitCost; }
    }

    public static class SupplierForm {
        public String name;
        public String email;
        public String phone;
        public String address;
    }

    public static class AccountForm {
        public String fullName;
        public String email;
        public String phone;
        public String address;
        public Role role;
        public boolean enabled;
    }
}
