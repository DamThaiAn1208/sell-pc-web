package iuh.fit.webpc.dto;

import iuh.fit.webpc.entity.Banner;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BannerForm {
    private Long id;
    private String title;
    private String link;
    private int sortOrder;
    private boolean active = true;

    public static BannerForm from(Banner banner) {
        BannerForm form = new BannerForm();
        form.id = banner.getId();
        form.title = banner.getTitle();
        form.link = banner.getLink();
        form.sortOrder = banner.getSortOrder();
        form.active = banner.isActive();
        return form;
    }
}
