package iuh.fit.webpc.service;

import iuh.fit.webpc.dto.AccountForms;
import iuh.fit.webpc.dto.AccountForms.CheckoutForm;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    private final CustomerOrderRepository orders;
    private final CartItemRepository cart;
    private final ProductRepository products;
    private final UserAccountRepository accounts;
    private final StockMovementRepository movements;
    private final Clock clock;
    private final EntityManager em;

    public OrderService(
            CustomerOrderRepository orders,
            CartItemRepository cart,
            ProductRepository products,
            UserAccountRepository accounts,
            StockMovementRepository movements,
            Clock clock,
            EntityManager em) {
        this.orders = orders;
        this.cart = cart;
        this.products = products;
        this.accounts = accounts;
        this.movements = movements;
        this.clock = clock;
        this.em = em;
    }

    @Transactional
    public CustomerOrder place(UserAccount customer, CheckoutForm form) {
        UserAccount account = accounts.lockById(customer.getId()).orElseThrow(NotFoundException::new);
        em.refresh(account, LockModeType.PESSIMISTIC_WRITE);
        if (!account.isEnabled()) {
            throw new AccessDeniedException("Tài khoản đã bị khóa.");
        }

        CustomerOrder existing = orders.findByRequestKey(form.getRequestKey()).orElse(null);
        if (existing != null) {
            checkOwner(existing, account);
            return existing;
        }
        if (form.getRequestKey() == null || !form.getRequestKey().matches("[a-fA-F0-9-]{36}")) {
            throw new BusinessException("Phiên đặt hàng không hợp lệ. Vui lòng tải lại trang.");
        }
        if (form.getPhone() == null || !form.getPhone().matches(AccountForms.PHONE_FORMAT)) {
            throw new BusinessException(AccountForms.INVALID_PHONE);
        }

        List<CartItem> lines = new ArrayList<>(cart.findByAccountId(account.getId()));
        if (lines.isEmpty()) {
            throw new BusinessException("Giỏ hàng đang trống.");
        }
        lines.sort(Comparator.comparing(i -> i.getProduct().getId()));

        CustomerOrder order = new CustomerOrder();
        order.setAccount(account);
        order.setRequestKey(form.getRequestKey());
        order.setCode("DH" + UUID.randomUUID().toString()
                .replace("-", "")
                .substring(0, 12)
                .toUpperCase(Locale.ROOT));
        order.setRecipient(form.getRecipient().trim());
        order.setPhone(form.getPhone().replaceAll("[ ().-]", ""));
        order.setAddress(form.getAddress().trim());
        order.setNote(form.getNote() == null ? "" : form.getNote().trim());
        order.setPaymentMethod(Objects.requireNonNull(form.getPaymentMethod()));
        order.setPaymentStatus(PaymentStatus.UNPAID);
        order.setStatus(OrderStatus.PENDING);
        order.setCreatedAt(LocalDateTime.now(clock));
        order.setTotal(BigDecimal.ZERO);

        // Khóa mọi sản phẩm sẽ bị trừ tồn: sản phẩm trong giỏ và linh kiện của các bộ PC.
        // Khóa theo thứ tự id để hai đơn chạy cùng lúc không chờ nhau vòng tròn (deadlock).
        Map<Long, Product> locked = new HashMap<>();
        SortedSet<Long> ids = new TreeSet<>();
        for (CartItem line : lines) {
            ids.add(line.getProduct().getId());
            line.getProduct().getComponentsPerUnit().keySet().forEach(part -> ids.add(part.getId()));
        }
        ids.forEach(id -> lock(id, locked));

        // Kiểm tra trước khi trừ: từng dòng đủ hàng, rồi tổng nhu cầu mỗi sản phẩm (kể cả phần dùng để lắp PC) không vượt tồn.
        Map<Long, Integer> needed = new HashMap<>();
        Map<Long, String> neededBy = new HashMap<>();   // linh kiện -> tên bộ PC cần nó, để báo lỗi rõ
        for (CartItem line : lines) {
            Product p = lock(line.getProduct().getId(), locked);
            if (!p.isActive() || line.getQuantity() < 1 || p.getStock() < line.getQuantity()) {
                throw new BusinessException("Tồn kho của " + p.getName() + " đã thay đổi. Vui lòng cập nhật giỏ hàng.");
            }
            needed.merge(p.getId(), line.getQuantity(), Integer::sum);
            for (Map.Entry<Product, Integer> part : p.getComponentsPerUnit().entrySet()) {
                Product component = lock(part.getKey().getId(), locked);
                needed.merge(component.getId(), Math.multiplyExact(part.getValue(), line.getQuantity()), Math::addExact);
                neededBy.putIfAbsent(component.getId(), p.getName());
            }
        }
        for (Map.Entry<Long, Integer> need : needed.entrySet()) {
            Product p = locked.get(need.getKey());
            if (p.getStock() < need.getValue()) {
                String build = neededBy.get(p.getId());
                throw new BusinessException(build == null
                        ? "Tồn kho của " + p.getName() + " đã thay đổi. Vui lòng cập nhật giỏ hàng."
                        : "Không đủ linh kiện " + p.getName() + " để lắp " + build + ". Vui lòng giảm số lượng hoặc chọn sản phẩm khác.");
            }
        }

        for (CartItem line : lines) {
            Product p = locked.get(line.getProduct().getId());

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(p);
            item.setProductName(p.getName());
            item.setConfigSummary(p.getConfigSummary());
            item.setUnitPrice(p.getPrice());
            item.setQuantity(line.getQuantity());
            item.setLineTotal(p.getPrice().multiply(BigDecimal.valueOf(line.getQuantity())));

            order.getItems().add(item);
            order.setTotal(order.getTotal().add(item.getLineTotal()));
            p.setStock(p.getStock() - line.getQuantity());
            movement(p, -line.getQuantity(), order.getCode(), "Đặt hàng", account.getUsername());

            // Bộ PC: trừ luôn tồn các linh kiện đã liên kết và ghi lại để hủy đơn hoàn đúng số này
            for (Map.Entry<Product, Integer> part : p.getComponentsPerUnit().entrySet()) {
                Product component = locked.get(part.getKey().getId());
                int used = part.getValue() * line.getQuantity();
                component.setStock(component.getStock() - used);
                movement(component, -used, order.getCode(), "Lắp vào bộ PC " + p.getCode(), account.getUsername());
                item.getComponents().merge(component, used, Integer::sum);
            }
        }

        event(order, account.getUsername(), "Khách hàng tạo đơn");
        orders.saveAndFlush(order);
        cart.deleteAll(lines);
        return order;
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> listForCustomer(UserAccount account) {
        return orders.findByAccountIdOrderByCreatedAtDesc(account.getId());
    }

    @Transactional(readOnly = true)
    public CustomerOrder findForCustomer(Long id, UserAccount account) {
        CustomerOrder order = findForAdmin(id);
        checkOwner(order, account);
        return order;
    }

    @Transactional(readOnly = true)
    public CustomerOrder findForAdmin(Long id) {
        return orders.findById(id).orElseThrow(NotFoundException::new);
    }

    @Transactional
    public CustomerOrder cancelByCustomer(Long id, UserAccount account, String reason) {
        account = accounts.lockById(account.getId()).orElseThrow(NotFoundException::new);
        em.refresh(account, LockModeType.PESSIMISTIC_WRITE);
        if (!account.isEnabled()) {
            throw new AccessDeniedException("Tài khoản đã bị khóa.");
        }

        CustomerOrder order = orders.lockById(id).orElseThrow(NotFoundException::new);
        em.refresh(order, LockModeType.PESSIMISTIC_WRITE);
        checkOwner(order, account);
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return order;
        }
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BusinessException("Chỉ có thể hủy đơn còn Chờ duyệt.");
        }

        cancel(
                order,
                account.getUsername(),
                reason == null || reason.isBlank() ? "Khách hàng yêu cầu hủy" : reason.trim());
        return order;
    }

    @Transactional
    public CustomerOrder adminTransition(Long id, String action, boolean received, String note, UserAccount actor) {
        if (actor != null) {
            actor = accounts.lockById(actor.getId()).orElseThrow(NotFoundException::new);
            em.refresh(actor, LockModeType.PESSIMISTIC_WRITE);
        }
        if (actor == null || actor.getRole() != Role.ADMIN || !actor.isEnabled()) {
            throw new AccessDeniedException("Bạn không có quyền quản trị.");
        }

        CustomerOrder o = orders.lockById(id).orElseThrow(NotFoundException::new);
        em.refresh(o, LockModeType.PESSIMISTIC_WRITE);

        switch (action == null ? "" : action.toUpperCase(Locale.ROOT)) {
            case "APPROVE" -> {
                expect(o, OrderStatus.PENDING);
                if (o.getPaymentMethod() == PaymentMethod.BANK_TRANSFER) {
                    if (!received) {
                        throw new BusinessException("Cần đối soát đã nhận đủ tiền chuyển khoản trước khi duyệt.");
                    }
                    o.setPaymentStatus(PaymentStatus.PAID);
                }
                o.setStatus(OrderStatus.APPROVED);
                event(o, actor.getUsername(), "Duyệt đơn" + (received ? "; đã đối soát chuyển khoản" : ""));
            }
            case "SHIP" -> {
                expect(o, OrderStatus.APPROVED);
                o.setStatus(OrderStatus.SHIPPING);
                event(o, actor.getUsername(), "Bắt đầu giao hàng");
            }
            case "COMPLETE" -> {
                expect(o, OrderStatus.SHIPPING);
                o.setStatus(OrderStatus.COMPLETED);
                o.setPaymentStatus(PaymentStatus.PAID);
                o.setCompletedAt(LocalDateTime.now(clock));
                event(o, actor.getUsername(), "Đã giao hàng và hoàn tất đơn");
            }
            case "CANCEL" -> {
                if (o.getStatus() == OrderStatus.CANCELLED) {
                    return o;
                }
                if (o.getStatus() != OrderStatus.PENDING && o.getStatus() != OrderStatus.APPROVED) {
                    throw new BusinessException("Chỉ được hủy đơn trước khi bắt đầu giao.");
                }
                if (note == null || note.isBlank() || note.length() > 1000) {
                    throw new BusinessException("Vui lòng nhập lý do hủy (tối đa 1.000 ký tự).");
                }
                cancel(o, actor.getUsername(), note.trim());
            }
            case "REFUND" -> {
                expect(o, OrderStatus.CANCELLED);
                if (o.getPaymentStatus() != PaymentStatus.REFUND_PENDING) {
                    throw new BusinessException("Đơn không ở trạng thái chờ hoàn tiền.");
                }
                if (note == null || note.isBlank() || note.length() > 1000) {
                    throw new BusinessException("Nhập chứng từ hoặc ghi chú xác nhận hoàn tiền thủ công.");
                }
                o.setPaymentStatus(PaymentStatus.REFUNDED);
                event(o, actor.getUsername(), "Đã hoàn tiền thủ công: " + note.trim());
            }
            default -> throw new BusinessException("Thao tác không hợp lệ.");
        }
        return o;
    }

    private void cancel(CustomerOrder order, String actor, String reason) {
        if (reason.length() > 1000) {
            throw new BusinessException("Lý do hủy tối đa 1.000 ký tự.");
        }

        if (!order.isStockRestored()) {
            // Khóa theo thứ tự id cả sản phẩm của đơn lẫn linh kiện đã trừ cho bộ PC
            Map<Long, Product> locked = new HashMap<>();
            SortedSet<Long> ids = new TreeSet<>();
            for (OrderItem line : order.getItems()) {
                ids.add(line.getProduct().getId());
                line.getComponents().keySet().forEach(part -> ids.add(part.getId()));
            }
            ids.forEach(id -> lock(id, locked));

            List<OrderItem> lines = new ArrayList<>(order.getItems());
            lines.sort(Comparator.comparing(i -> i.getProduct().getId()));
            for (OrderItem line : lines) {
                Product p = locked.get(line.getProduct().getId());
                p.setStock(Math.addExact(p.getStock(), line.getQuantity()));
                movement(p, line.getQuantity(), order.getCode(), "Hoàn tồn khi hủy đơn", actor);
                for (Map.Entry<Product, Integer> part : line.getComponents().entrySet()) {
                    Product component = locked.get(part.getKey().getId());
                    component.setStock(Math.addExact(component.getStock(), part.getValue()));
                    movement(component, part.getValue(), order.getCode(), "Hoàn linh kiện khi hủy bộ PC " + p.getCode(), actor);
                }
            }
            order.setStockRestored(true);
        }

        order.setStatus(OrderStatus.CANCELLED);
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            order.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        }
        event(order, actor, reason);
    }

    /** Khóa ghi một sản phẩm (đọc lại từ DB) và nhớ lại, để mỗi sản phẩm chỉ khóa một lần trong giao dịch. */
    private Product lock(Long id, Map<Long, Product> locked) {
        return locked.computeIfAbsent(id, key -> {
            Product p = products.lockById(key).orElseThrow(NotFoundException::new);
            em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
            return p;
        });
    }

    private void expect(CustomerOrder order, OrderStatus expected) {
        if (order.getStatus() != expected) {
            throw new BusinessException("Trạng thái đơn đã thay đổi. Vui lòng tải lại trang.");
        }
    }

    private void checkOwner(CustomerOrder order, UserAccount account) {
        if (account == null || !order.getAccount().getId().equals(account.getId())) {
            throw new AccessDeniedException("Bạn không có quyền xem đơn này.");
        }
    }

    private void event(CustomerOrder order, String actor, String note) {
        OrderEvent e = new OrderEvent();
        e.setOrder(order);
        e.setActor(actor);
        e.setStatus(order.getStatus());
        e.setNote(note);
        e.setCreatedAt(LocalDateTime.now(clock));
        order.getHistory().add(e);
    }

    private void movement(Product product, int delta, String reference, String reason, String actor) {
        StockMovement m = new StockMovement();
        m.setProduct(product);
        m.setDelta(delta);
        m.setBalance(product.getStock());
        m.setReference(reference);
        m.setReason(reason);
        m.setActor(actor);
        m.setCreatedAt(LocalDateTime.now(clock));
        movements.save(m);
    }
}
