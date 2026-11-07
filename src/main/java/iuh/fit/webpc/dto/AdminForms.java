package iuh.fit.webpc.dto;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.entity.Role;
import java.math.BigDecimal;
import java.util.ArrayList;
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
        public String cpu;
        public String ram;
        public String gpu;
        public String storage;
        public String configSummary;
        public String description;
        public BigDecimal price;
        public String imageUrl = "/images/product-pc.svg";
        public String additionalImages;
        public boolean active = true;
        public int lowStockThreshold = 5;

        public static ProductForm from(Product p) {
            ProductForm f = new ProductForm();
            f.id = p.id; f.code = p.code; f.name = p.name;
            f.categoryId = p.category == null ? null : p.category.id;
            f.brand = p.brand; f.cpu = p.cpu; f.ram = p.ram;
            f.gpu = p.gpu; f.storage = p.storage; f.configSummary = p.configSummary;
            f.description = p.description; f.price = p.price; f.imageUrl = p.imageUrl;
            f.additionalImages = String.join("\n", p.images);
            f.active = p.active; f.lowStockThreshold = p.lowStockThreshold;
            return f;
        }
        public Long getId() { return id; }
        public String getCode() { return code; }
        public String getName() { return name; }
        public Long getCategoryId() { return categoryId; }
        public String getBrand() { return brand; }
        public String getCpu() { return cpu; }
        public String getRam() { return ram; }
        public String getGpu() { return gpu; }
        public String getStorage() { return storage; }
        public String getConfigSummary() { return configSummary; }
        public String getDescription() { return description; }
        public BigDecimal getPrice() { return price; }
        public String getImageUrl() { return imageUrl; }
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
            f.id = c.id; f.name = c.name;
            f.parentId = c.parent == null ? null : c.parent.id;
            f.sortOrder = c.sortOrder; f.active = c.active;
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
