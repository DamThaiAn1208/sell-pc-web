package iuh.fit.webpc.service;

import iuh.fit.webpc.dto.BannerForm;
import iuh.fit.webpc.entity.Banner;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.BannerRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(readOnly = true)
public class BannerService {
    private final BannerRepository banners;
    private final AdminService admin;

    public BannerService(BannerRepository banners, AdminService admin) {
        this.banners = banners;
        this.admin = admin;
    }

    public List<Banner> all() {
        return banners.findAllByOrderBySortOrderAscIdAsc();
    }

    public List<Banner> visible() {
        return banners.findByActiveTrueOrderBySortOrderAscIdAsc();
    }

    public Banner get(Long id) {
        return banners.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy banner."));
    }

    /** Banner mới bắt buộc có ảnh; khi sửa mà không chọn ảnh thì giữ ảnh cũ. */
    @Transactional
    public void save(BannerForm form, MultipartFile image) {
        Banner banner = form.getId() == null ? new Banner() : get(form.getId());
        String title = form.getTitle() == null ? "" : form.getTitle().trim();
        if (title.isEmpty() || title.length() > 150)
            throw new BusinessException("Tiêu đề banner phải có từ 1 đến 150 ký tự.");
        if (form.getSortOrder() < 0 || form.getSortOrder() > 9999)
            throw new BusinessException("Thứ tự hiển thị phải từ 0 đến 9999.");
        String link = link(form.getLink());
        boolean hasImage = image != null && !image.isEmpty();
        if (!hasImage && banner.getImageUrl() == null)
            throw new BusinessException("Hãy chọn ảnh poster.");
        // Kiểm tra hết các trường rồi mới lưu tệp, để form sai không để lại ảnh thừa.
        if (hasImage)
            banner.setImageUrl(admin.storeImage(image));
        banner.setTitle(title);
        banner.setLink(link);
        banner.setSortOrder(form.getSortOrder());
        banner.setActive(form.isActive());
        banners.save(banner);
    }

    @Transactional
    public void delete(Long id) {
        banners.delete(get(id));
    }

    /** Chỉ nhận đường dẫn trong cửa hàng hoặc địa chỉ https, nên không thể chèn javascript: vào trang chủ. */
    private String link(String value) {
        String link = value == null ? "" : value.trim();
        if (link.isEmpty())
            return null;
        boolean internal = link.startsWith("/") && !link.startsWith("//") && !link.contains("\\");
        if (link.length() > 500 || link.chars().anyMatch(Character::isWhitespace) || !(internal || link.startsWith("https://")))
            throw new BusinessException("Link phải bắt đầu bằng / (trang trong cửa hàng) hoặc https://, không có khoảng trắng.");
        return link;
    }
}
