package iuh.fit.webpc.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Giới hạn số câu hỏi theo địa chỉ IP, theo tài khoản và cho cả cửa hàng, để đổi trình duyệt hay xóa cookie
 * không được cấp thêm lượt. Bộ đếm nằm trong bộ nhớ: đặt lại mỗi ngày và khi khởi động lại server.
 * Chỉ lượt được chấp nhận mới được ghi, nên số khóa trong bộ nhớ không vượt quá trần của cửa hàng.
 */
@Component
public class ChatRateLimiter {
    public enum Result {
        OK, IP_TOO_FAST, IP_DAILY, ACCOUNT_DAILY, SHOP_DAILY
    }

    private final Clock clock;
    private final int perIpPerMinute;
    private final int perIpDaily;
    private final int perAccountDaily;
    private final int shopDaily;
    private final Map<String, Deque<Long>> recentByIp = new HashMap<>();
    private final Map<String, Integer> todayByIp = new HashMap<>();
    private final Map<String, Integer> todayByAccount = new HashMap<>();
    private LocalDate day;
    private int todayShop;

    @Autowired
    public ChatRateLimiter(@Value("${app.ai.chat.per-ip-per-minute:10}") int perIpPerMinute,
                           @Value("${app.ai.chat.per-ip-daily:50}") int perIpDaily,
                           @Value("${app.ai.chat.per-account-daily:50}") int perAccountDaily,
                           @Value("${app.ai.chat.daily-limit:300}") int shopDaily) {
        this(Clock.systemDefaultZone(), perIpPerMinute, perIpDaily, perAccountDaily, shopDaily);
    }

    ChatRateLimiter(Clock clock, int perIpPerMinute, int perIpDaily, int perAccountDaily, int shopDaily) {
        this.clock = clock;
        this.perIpPerMinute = perIpPerMinute;
        this.perIpDaily = perIpDaily;
        this.perAccountDaily = perAccountDaily;
        this.shopDaily = shopDaily;
    }

    /**
     * Xin một lượt hỏi. {@code account} là {@code null} với khách chưa đăng nhập.
     * Bị một giới hạn từ chối thì không bộ đếm nào bị trừ.
     */
    public synchronized Result tryAcquire(String ip, String account) {
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(day)) {
            day = today;
            todayShop = 0;
            todayByIp.clear();
            todayByAccount.clear();
            recentByIp.clear();
        }
        long now = clock.millis();
        Deque<Long> recent = recentByIp.getOrDefault(ip, new ArrayDeque<>());
        while (!recent.isEmpty() && now - recent.peekFirst() >= 60_000)
            recent.removeFirst();

        if (todayByIp.getOrDefault(ip, 0) >= perIpDaily)
            return Result.IP_DAILY;
        if (account != null && todayByAccount.getOrDefault(account, 0) >= perAccountDaily)
            return Result.ACCOUNT_DAILY;
        if (todayShop >= shopDaily)
            return Result.SHOP_DAILY;
        if (recent.size() >= perIpPerMinute)
            return Result.IP_TOO_FAST;

        recent.addLast(now);
        recentByIp.put(ip, recent);
        todayByIp.merge(ip, 1, Integer::sum);
        if (account != null)
            todayByAccount.merge(account, 1, Integer::sum);
        todayShop++;
        return Result.OK;
    }
}
