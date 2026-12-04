package iuh.fit.webpc.service;

import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.repository.*;
import jakarta.servlet.http.HttpSession;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class CartService {
    private static final String GUEST_CART = "PCSPACE_GUEST_CART";

    private final CartItemRepository items;
    private final ProductRepository products;
    private final UserAccountRepository accounts;
    private final AccountService accountService;
    private final EntityManager em;

    public CartService(
            CartItemRepository items,
            ProductRepository products,
            UserAccountRepository accounts,
            AccountService accountService,
            EntityManager em) {
        this.items = items;
        this.products = products;
        this.accounts = accounts;
        this.accountService = accountService;
        this.em = em;
    }

    public record CartLine(Product product, int quantity, BigDecimal lineTotal) {
        public Product getProduct() {
            return product;
        }

        public int getQuantity() {
            return quantity;
        }

        public BigDecimal getLineTotal() {
            return lineTotal;
        }
    }

    public record CartView(List<CartLine> lines, BigDecimal total, int count, List<String> alerts) {
        public List<CartLine> getLines() {
            return lines;
        }

        public BigDecimal getTotal() {
            return total;
        }

        public int getCount() {
            return count;
        }

        public List<String> getAlerts() {
            return alerts;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Long, Integer> guest(HttpSession session) {
        if (session == null) {
            return new LinkedHashMap<>();
        }
        Object data = session.getAttribute(GUEST_CART);
        if (data instanceof Map<?, ?>) {
            return new LinkedHashMap<>((Map<Long, Integer>) data);
        }
        return new LinkedHashMap<>();
    }

    @Transactional(readOnly = true)
    public int count(Authentication auth, HttpSession session) {
        UserAccount account = accountService.current(auth);
        return account == null
                ? guest(session).values().stream().mapToInt(Integer::intValue).sum()
                : items.findByAccountId(account.getId()).stream().mapToInt(i -> i.getQuantity()).sum();
    }

    @Transactional(readOnly = true)
    public CartView view(Authentication auth, HttpSession session) {
        UserAccount account = accountService.current(auth);
        List<CartLine> lines = new ArrayList<>();
        List<String> alerts = new ArrayList<>();

        if (account == null) {
            guest(session).forEach((id, q) -> products.findById(id).ifPresentOrElse(
                    p -> line(lines, alerts, p, q),
                    () -> alerts.add("Một sản phẩm không còn tồn tại.")));
        } else {
            for (CartItem item : items.findByAccountId(account.getId())) {
                line(lines, alerts, item.getProduct(), item.getQuantity());
            }
        }

        return new CartView(
                lines,
                lines.stream().map(CartLine::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add),
                lines.stream().mapToInt(CartLine::quantity).sum(),
                alerts);
    }

    private void line(List<CartLine> lines, List<String> alerts, Product p, int requested) {
        if (!p.isActive() || p.getSellableStock() <= 0) {
            alerts.add(p.getName() + " đã hết hàng hoặc ngừng kinh doanh. Vui lòng xóa khỏi giỏ trước khi đặt hàng.");
            lines.add(new CartLine(p, requested, p.getPrice().multiply(BigDecimal.valueOf(requested))));
            return;
        }
        if (requested > p.getSellableStock()) {
            alerts.add(p.getName() + " chỉ còn " + p.getSellableStock() + " sản phẩm. Vui lòng cập nhật số lượng.");
        }
        lines.add(new CartLine(p, requested, p.getPrice().multiply(BigDecimal.valueOf(requested))));
    }

    @Transactional
    public void add(Authentication auth, HttpSession session, Long productId, int quantity) {
        change(auth, session, productId, quantity, true);
    }

    @Transactional
    public void update(Authentication auth, HttpSession session, Long productId, int quantity) {
        change(auth, session, productId, quantity, false);
    }

    private void change(Authentication auth, HttpSession session, Long productId, int quantity, boolean add) {
        if (quantity < 1 || quantity > 10000) {
            throw new BusinessException("Số lượng phải từ 1 đến 10.000.");
        }
        UserAccount u = accountService.current(auth);
        if (u != null) {
            u = lockAccount(u);
        }
        Product p = products.findById(productId).orElseThrow(NotFoundException::new);
        if (!p.isActive() || p.getSellableStock() <= 0) {
            throw new BusinessException("Sản phẩm đã hết hàng hoặc ngừng kinh doanh.");
        }

        if (u == null) {
            synchronized (session) {
                Map<Long, Integer> cart = guest(session);
                int newQty = quantity + (add ? cart.getOrDefault(productId, 0) : 0);
                checkStock(p, newQty);
                cart.put(productId, newQty);
                session.setAttribute(GUEST_CART, cart);
            }
        } else {
            CartItem item = items.findByAccountIdAndProductId(u.getId(), productId).orElseGet(CartItem::new);
            if (item.getId() != null) {
                em.refresh(item, LockModeType.PESSIMISTIC_WRITE);
            }
            int newQty = quantity + (add && item.getId() != null ? item.getQuantity() : 0);
            checkStock(p, newQty);
            item.setAccount(u);
            item.setProduct(p);
            item.setQuantity(newQty);
            items.save(item);
        }
    }

    private void checkStock(Product p, int quantity) {
        if (quantity > p.getSellableStock()) {
            throw new BusinessException(p.getName() + " chỉ còn " + p.getSellableStock() + " sản phẩm.");
        }
    }

    @Transactional
    public void remove(Authentication auth, HttpSession session, Long productId) {
        UserAccount u = accountService.current(auth);
        if (u == null) {
            synchronized (session) {
                Map<Long, Integer> cart = guest(session);
                cart.remove(productId);
                session.setAttribute(GUEST_CART, cart);
            }
        } else {
            lockAccount(u);
            items.findByAccountIdAndProductId(u.getId(), productId).ifPresent(items::delete);
        }
    }

    @Transactional
    public List<String> mergeGuest(UserAccount account, HttpSession session) {
        List<String> alerts = new ArrayList<>();
        Map<Long, Integer> guest;
        if (session == null) {
            guest = new LinkedHashMap<>();
        } else {
            synchronized (session) {
                guest = guest(session);
                session.removeAttribute(GUEST_CART);
            }
        }

        // Claim the session basket atomically, restoring it if the database transaction fails.
        if (session != null && !guest.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        try {
                            synchronized (session) {
                                Map<Long, Integer> restored = guest(session);
                                guest.forEach((id, quantity) -> restored.merge(id, quantity, Integer::sum));
                                session.setAttribute(GUEST_CART, restored);
                            }
                        } catch (IllegalStateException ignored) {
                            /* Session was explicitly invalidated. */
                        }
                    }
                }
            });
        }

        UserAccount u = lockAccount(account);
        for (var entry : guest.entrySet()) {
            Product p = products.findById(entry.getKey()).orElse(null);
            if (p == null || !p.isActive() || p.getSellableStock() <= 0) {
                alerts.add("Một sản phẩm trong giỏ khách không còn bán.");
                continue;
            }
            CartItem item = items.findByAccountIdAndProductId(u.getId(), p.getId()).orElseGet(CartItem::new);
            if (item.getId() != null) {
                em.refresh(item, LockModeType.PESSIMISTIC_WRITE);
            }
            int combined = (item.getId() == null ? 0 : item.getQuantity()) + Math.max(0, entry.getValue());
            int accepted = Math.min(combined, p.getSellableStock());
            if (accepted < combined) {
                alerts.add("Giỏ hàng " + p.getName() + " đã được điều chỉnh còn " + accepted + " theo tồn kho.");
            }
            item.setAccount(u);
            item.setProduct(p);
            item.setQuantity(accepted);
            items.save(item);
        }
        return alerts;
    }

    private UserAccount lockAccount(UserAccount account) {
        UserAccount fresh = accounts.lockById(account.getId()).orElseThrow(NotFoundException::new);
        em.refresh(fresh, LockModeType.PESSIMISTIC_WRITE);
        if (!fresh.isEnabled()) {
            throw new BusinessException("Tài khoản đã bị khóa.");
        }
        return fresh;
    }
}
