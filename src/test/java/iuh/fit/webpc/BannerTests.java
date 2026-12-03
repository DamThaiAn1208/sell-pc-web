package iuh.fit.webpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import iuh.fit.webpc.dto.BannerForm;
import iuh.fit.webpc.entity.Banner;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.service.BannerService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:banners;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false", "app.seed-demo=false",
        "app.upload-dir=target/test-uploads"})
@ActiveProfiles("test")
@Transactional
class BannerTests {
    @Autowired BannerService banners;
    @Autowired MockMvc mvc;

    private MockMultipartFile poster() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("imageUpload", "poster.png", "image/png", bytes.toByteArray());
    }

    private BannerForm form(String title, String link, int order) {
        BannerForm form = new BannerForm();
        form.setTitle(title);
        form.setLink(link);
        form.setSortOrder(order);
        return form;
    }

    @Test
    void homeShowsOnlyActiveBannersInOrder() throws Exception {
        banners.save(form("Poster sau", "/products", 2), poster());
        banners.save(form("Poster trước", "https://example.com/sale", 1), poster());
        BannerForm hidden = form("Poster ẩn", null, 0);
        hidden.setActive(false);
        banners.save(hidden, poster());

        assertThat(banners.visible()).extracting(Banner::getTitle).containsExactly("Poster trước", "Poster sau");
        String html = mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("alt=\"Poster trước\"", "href=\"https://example.com/sale\"").doesNotContain("Poster ẩn");
    }

    @Test
    void homeHidesTheBannerAreaWhenThereIsNone() throws Exception {
        String html = mvc.perform(get("/")).andReturn().getResponse().getContentAsString();
        assertThat(html).doesNotContain("data-carousel");
    }

    @Test
    void unsafeLinksAndMissingImagesAreRejected() throws Exception {
        for (String link : new String[] {"javascript:alert(1)", "//evil.example", "http://plain.example", "/a b", "/\\evil.example"})
            assertThatThrownBy(() -> banners.save(form("Banner", link, 0), poster())).as(link).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> banners.save(form("Banner", "/products", 0), null)).isInstanceOf(BusinessException.class);
        assertThat(banners.all()).isEmpty();
    }

    @Test
    void editingWithoutANewImageKeepsTheOldOne() throws Exception {
        banners.save(form("Cũ", null, 0), poster());
        Banner saved = banners.all().get(0);
        String image = saved.getImageUrl();
        BannerForm edit = BannerForm.from(saved);
        edit.setTitle("Mới");
        banners.save(edit, null);

        assertThat(banners.get(saved.getId())).satisfies(b -> {
            assertThat(b.getTitle()).isEqualTo("Mới");
            assertThat(b.getImageUrl()).isEqualTo(image).startsWith("/uploads/");
        });
    }

    @Test
    void onlyAdminsManageBanners() throws Exception {
        mvc.perform(get("/admin/banners").with(user("khach").roles("CUSTOMER"))).andExpect(status().isForbidden());
        mvc.perform(multipart("/admin/banners/save").file(poster()).param("title", "Từ form").param("sortOrder", "3")
                        .param("active", "true").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(redirectedUrl("/admin/banners"));
        assertThat(banners.all()).extracting(Banner::getTitle).containsExactly("Từ form");
    }
}
