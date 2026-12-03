package iuh.fit.webpc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Gọi mô hình chat qua API kiểu OpenAI ({@code POST {base-url}/chat/completions}).
 * Địa chỉ, khóa và tên model đều lấy từ cấu hình; thiếu khóa hoặc model thì chat box tắt.
 */
@Component
public class ChatModelClient {
    private static final Logger log = LoggerFactory.getLogger(ChatModelClient.class);
    private static final int MAX_ANSWER_TOKENS = 1500;

    public record Message(String role, String content) {
    }

    public static class UnavailableException extends RuntimeException {
        UnavailableException(String message) {
            super(message);
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final String baseUrl;
    private final String apiKey;
    private final String model;

    public ChatModelClient(@Value("${app.ai.chat.base-url:}") String baseUrl,
                           @Value("${app.ai.chat.api-key:}") String apiKey,
                           @Value("${app.ai.chat.model:}") String model) {
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
        this.apiKey = apiKey.trim();
        this.model = model.trim();
    }

    public boolean isConfigured() {
        return !baseUrl.isEmpty() && !apiKey.isEmpty() && !model.isEmpty();
    }

    public String complete(List<Message> messages) {
        try {
            String body = mapper.writeValueAsString(Map.of(
                    "model", model,
                    "max_tokens", MAX_ANSWER_TOKENS,
                    "stream", false,
                    "messages", messages));
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(45))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw failure("HTTP " + response.statusCode() + " " + shorten(response.body()));
            }
            String answer = readAnswer(response.body()).trim();
            if (answer.isEmpty()) {
                throw failure("phản hồi không có nội dung");
            }
            return answer;
        } catch (IOException | IllegalArgumentException ex) {
            throw failure(ex.getClass().getSimpleName() + ": " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw failure("bị ngắt khi đang chờ");
        }
    }

    /**
     * Đọc câu trả lời dạng JSON thường, hoặc dạng stream (các dòng {@code data: ...}) mà một số
     * cổng trung gian vẫn trả về dù đã yêu cầu {@code stream=false}.
     */
    private String readAnswer(String body) throws IOException {
        String text = body.stripLeading();
        if (!text.startsWith("data:") && !text.startsWith("event:") && !text.startsWith(":")) {
            return mapper.readTree(text).path("choices").path(0).path("message").path("content").asText("");
        }
        StringBuilder answer = new StringBuilder();
        boolean finished = false;
        for (String line : (Iterable<String>) text.lines()::iterator) {
            if (!line.startsWith("data:"))
                continue;
            String data = line.substring(5).trim();
            if (data.equals("[DONE]")) {
                finished = true;
                break;
            }
            if (data.isEmpty())
                continue;
            JsonNode choice = mapper.readTree(data).path("choices").path(0);
            JsonNode part = choice.has("delta") ? choice.path("delta") : choice.path("message");
            answer.append(part.path("content").asText(""));
            if (choice.hasNonNull("finish_reason"))
                finished = true;
        }
        // Stream bị đứt giữa chừng thì không đưa câu trả lời cụt cho khách.
        if (!finished)
            throw new IOException("stream kết thúc khi câu trả lời chưa xong");
        return answer.toString();
    }

    /** Ghi lý do vào log máy chủ (đã che khóa); người dùng chỉ thấy thông báo chung. */
    private UnavailableException failure(String detail) {
        String safe = apiKey.isEmpty() ? detail : detail.replace(apiKey, "***");
        log.warn("Chat model call failed: {}", safe);
        return new UnavailableException(safe);
    }

    private static String shorten(String text) {
        if (text == null)
            return "";
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() > 300 ? flat.substring(0, 300) : flat;
    }
}
