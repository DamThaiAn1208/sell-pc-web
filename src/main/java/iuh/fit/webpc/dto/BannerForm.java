package iuh.fit.webpc.dto;

import iuh.fit.webpc.entity.Banner;

/** Trường công khai, được gán trực tiếp như các form quản trị khác. */
public class BannerForm {
    public Long id;
    public String title;
    public String link;
    public int sortOrder;
    public boolean active = true;

    public static BannerForm from(Banner banner) {
        BannerForm form = new BannerForm();
        form.id = banner.getId(); form.title = banner.getTitle(); form.link = banner.getLink();
        form.sortOrder = banner.getSortOrder(); form.active = banner.isActive();
        return form;
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getLink() { return link; }
    public int getSortOrder() { return sortOrder; }
    public boolean isActive() { return active; }
}
