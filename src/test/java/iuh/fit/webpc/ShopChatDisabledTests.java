package iuh.fit.webpc;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Máy chưa cấu hình khóa: cửa hàng vẫn chạy và không hiện chat box. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:shop-chat-off;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=false",
        "app.mail-mode=console",
        "app.ai.chat.api-key=",
        "app.ai.chat.model="
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ShopChatDisabledTests {
    @Autowired MockMvc mvc;

    @Test
    void chatStaysHiddenWithoutKey() throws Exception {
        String html = mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).doesNotContain("chat.js").doesNotContain("chat-csrf");
        mvc.perform(post("/api/chat").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isNotFound());
    }
}
