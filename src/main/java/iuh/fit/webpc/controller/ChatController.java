package iuh.fit.webpc.controller;

import iuh.fit.webpc.service.ChatModelClient;
import iuh.fit.webpc.service.ChatRateLimiter;
import iuh.fit.webpc.service.ShopChatService;
import iuh.fit.webpc.service.ShopChatService.Entry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.security.Principal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.WebUtils;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private static final int MAX_LENGTH = 500;
    private static final String STATE = "shopChat";

    public record ChatRequest(String message) {
    }

    /** Trạng thái trong session: hội thoại gần nhất và thời điểm các lượt hỏi (để giới hạn tốc độ). */
    private record ChatState(ArrayList<Entry> history, ArrayList<Long> requestTimes) implements Serializable {
    }

    private final ShopChatService chat;
    private final ChatModelClient model;
    private final ChatRateLimiter limiter;
    private final Clock clock = Clock.systemDefaultZone();
    private final int perSessionPerMinute;

    public ChatController(ShopChatService chat, ChatModelClient model, ChatRateLimiter limiter,
                          @Value("${app.ai.chat.per-session-per-minute:6}") int perSessionPerMinute) {
        this.chat = chat;
        this.model = model;
        this.limiter = limiter;
        this.perSessionPerMinute = perSessionPerMinute;
    }

    @GetMapping
    public Map<String, Object> history(HttpSession session) {
        synchronized (WebUtils.getSessionMutex(session)) {
            return Map.of("messages", List.copyOf(state(session).history()));
        }
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> send(@RequestBody ChatRequest request, HttpSession session,
                                                    HttpServletRequest http, Principal principal) {
        if (!model.isConfigured()) {
            return error(HttpStatus.NOT_FOUND, "Trợ lý tư vấn chưa được bật.");
        }
        String message = request.message() == null ? "" : request.message().trim();
        if (message.isEmpty() || message.length() > MAX_LENGTH) {
            return error(HttpStatus.BAD_REQUEST, "Câu hỏi cần có từ 1 đến " + MAX_LENGTH + " ký tự.");
        }
        List<Entry> history;
        synchronized (WebUtils.getSessionMutex(session)) {
            ChatState current = state(session);
            long now = clock.millis();
            current.requestTimes().removeIf(time -> now - time >= 60_000);
            if (current.requestTimes().size() >= perSessionPerMinute) {
                return error(HttpStatus.TOO_MANY_REQUESTS, limitMessage(ChatRateLimiter.Result.IP_TOO_FAST));
            }
            // Giới hạn theo session ở trên dễ bị lách bằng trình duyệt khác, nên còn đếm theo IP và tài khoản.
            String account = principal == null ? null : principal.getName().toLowerCase(Locale.ROOT);
            ChatRateLimiter.Result verdict = limiter.tryAcquire(http.getRemoteAddr(), account);
            if (verdict != ChatRateLimiter.Result.OK) {
                return error(HttpStatus.TOO_MANY_REQUESTS, limitMessage(verdict));
            }
            current.requestTimes().add(now);
            session.setAttribute(STATE, current);
            history = List.copyOf(current.history());
        }
        List<Entry> updated;
        try {
            // Gọi mô hình ngoài khối synchronized để không chặn các yêu cầu khác của cùng phiên.
            updated = chat.answer(message, history);
        } catch (ChatModelClient.UnavailableException ex) {
            return error(HttpStatus.BAD_GATEWAY, "Trợ lý đang bận, bạn vui lòng thử lại sau ít phút.");
        }
        synchronized (WebUtils.getSessionMutex(session)) {
            ChatState current = state(session);
            current.history().clear();
            current.history().addAll(updated);
            session.setAttribute(STATE, current);
        }
        return ResponseEntity.ok(Map.of("messages", updated.subList(updated.size() - 2, updated.size())));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable() {
        return error(HttpStatus.BAD_REQUEST, "Nội dung gửi lên không hợp lệ.");
    }

    private static String limitMessage(ChatRateLimiter.Result reason) {
        String contact = " Bạn gọi 0123 456 789 để được tư vấn.";
        return switch (reason) {
            case IP_DAILY -> "Mạng của bạn đã hết lượt hỏi hôm nay." + contact;
            case ACCOUNT_DAILY -> "Tài khoản của bạn đã hết lượt hỏi hôm nay." + contact;
            case SHOP_DAILY -> "Trợ lý đã hết lượt trả lời hôm nay." + contact;
            default -> "Bạn hỏi hơi nhanh, vui lòng đợi một phút rồi thử lại.";
        };
    }

    private static ChatState state(HttpSession session) {
        return session.getAttribute(STATE) instanceof ChatState saved ? saved
                : new ChatState(new ArrayList<>(), new ArrayList<>());
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
