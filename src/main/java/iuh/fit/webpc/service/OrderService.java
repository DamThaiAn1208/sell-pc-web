package iuh.fit.webpc.service;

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
    private final CustomerOrderRepository orders; private final CartItemRepository cart;
    private final ProductRepository products;private final UserAccountRepository accounts;
    private final StockMovementRepository movements;private final Clock clock;private final EntityManager em;
    public OrderService(CustomerOrderRepository orders,CartItemRepository cart,ProductRepository products,UserAccountRepository accounts,StockMovementRepository movements,Clock clock,EntityManager em){this.orders=orders;this.cart=cart;this.products=products;this.accounts=accounts;this.movements=movements;this.clock=clock;this.em=em;}
    @Transactional
    public CustomerOrder place(UserAccount customer,CheckoutForm form){
        UserAccount account=accounts.lockById(customer.id).orElseThrow(NotFoundException::new);
        em.refresh(account,LockModeType.PESSIMISTIC_WRITE);
        if(!account.enabled)throw new AccessDeniedException("Tài khoản đã bị khóa.");
        CustomerOrder existing=orders.findByRequestKey(form.requestKey).orElse(null);
        if(existing!=null){checkOwner(existing,account);return existing;}
        if(form.requestKey==null || !form.requestKey.matches("[a-fA-F0-9-]{36}"))throw new BusinessException("Phiên đặt hàng không hợp lệ. Vui lòng tải lại trang.");
        List<CartItem> lines=new ArrayList<>(cart.findByAccountId(account.id));
        if(lines.isEmpty())throw new BusinessException("Giỏ hàng đang trống.");
        lines.sort(Comparator.comparing(i->i.product.id));
        CustomerOrder order=new CustomerOrder();order.account=account;order.requestKey=form.requestKey;
        order.code="DH"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(Locale.ROOT);
        order.recipient=form.recipient.trim();order.phone=form.phone.trim();order.address=form.address.trim();order.note=form.note==null?"":form.note.trim();
        order.paymentMethod=Objects.requireNonNull(form.paymentMethod);order.paymentStatus=PaymentStatus.UNPAID;order.status=OrderStatus.PENDING;
        order.createdAt=LocalDateTime.now(clock);order.total=BigDecimal.ZERO;
        for(CartItem line:lines){
            Product p=products.lockById(line.product.id).orElseThrow(NotFoundException::new);
            em.refresh(p,LockModeType.PESSIMISTIC_WRITE);
            if(!p.active || line.quantity<1 || p.stock<line.quantity)throw new BusinessException("Tồn kho của "+p.name+" đã thay đổi. Vui lòng cập nhật giỏ hàng.");
            OrderItem item=new OrderItem();item.order=order;item.product=p;item.productName=p.name;item.configSummary=p.configSummary;
            item.unitPrice=p.price;item.quantity=line.quantity;item.lineTotal=p.price.multiply(BigDecimal.valueOf(line.quantity));
            order.items.add(item);order.total=order.total.add(item.lineTotal);p.stock-=line.quantity;
            movement(p,-line.quantity,order.code,"Đặt hàng",account.username);
        }
        event(order,account.username,"Khách hàng tạo đơn");
        orders.saveAndFlush(order);cart.deleteAll(lines);
        return order;
    }
    @Transactional(readOnly=true)
    public List<CustomerOrder> listForCustomer(UserAccount account){return orders.findByAccountIdOrderByCreatedAtDesc(account.id);}
    @Transactional(readOnly=true)
    public CustomerOrder findForCustomer(Long id,UserAccount account){CustomerOrder order=findForAdmin(id);checkOwner(order,account);return order;}
    @Transactional(readOnly=true)
    public CustomerOrder findForAdmin(Long id){return orders.findById(id).orElseThrow(NotFoundException::new);}
    @Transactional
    public CustomerOrder cancelByCustomer(Long id,UserAccount account,String reason){
        account=accounts.lockById(account.id).orElseThrow(NotFoundException::new);em.refresh(account,LockModeType.PESSIMISTIC_WRITE);
        if(!account.enabled)throw new AccessDeniedException("Tài khoản đã bị khóa.");
        CustomerOrder order=orders.lockById(id).orElseThrow(NotFoundException::new);em.refresh(order,LockModeType.PESSIMISTIC_WRITE);checkOwner(order,account);
        if(order.status==OrderStatus.CANCELLED)return order;
        if(order.status!=OrderStatus.PENDING)throw new BusinessException("Chỉ có thể hủy đơn còn Chờ duyệt.");
        cancel(order,account.username,reason==null || reason.isBlank()?"Khách hàng yêu cầu hủy":reason.trim());return order;
    }
    @Transactional
    public CustomerOrder adminTransition(Long id,String action,boolean received,String note,UserAccount actor){
        if(actor!=null){actor=accounts.lockById(actor.id).orElseThrow(NotFoundException::new);em.refresh(actor,LockModeType.PESSIMISTIC_WRITE);}
        if(actor==null || actor.role!=Role.ADMIN || !actor.enabled)throw new AccessDeniedException("Bạn không có quyền quản trị.");
        CustomerOrder o=orders.lockById(id).orElseThrow(NotFoundException::new);
        em.refresh(o,LockModeType.PESSIMISTIC_WRITE);
        switch(action==null?"":action.toUpperCase(Locale.ROOT)){
            case "APPROVE" -> {expect(o,OrderStatus.PENDING);if(o.paymentMethod==PaymentMethod.BANK_TRANSFER){if(!received)throw new BusinessException("Cần đối soát đã nhận đủ tiền chuyển khoản trước khi duyệt.");o.paymentStatus=PaymentStatus.PAID;}o.status=OrderStatus.APPROVED;event(o,actor.username,"Duyệt đơn"+(received?"; đã đối soát chuyển khoản":""));}
            case "SHIP" -> {expect(o,OrderStatus.APPROVED);o.status=OrderStatus.SHIPPING;event(o,actor.username,"Bắt đầu giao hàng");}
            case "COMPLETE" -> {expect(o,OrderStatus.SHIPPING);o.status=OrderStatus.COMPLETED;o.paymentStatus=PaymentStatus.PAID;o.completedAt=LocalDateTime.now(clock);event(o,actor.username,"Đã giao hàng và hoàn tất đơn");}
            case "CANCEL" -> {if(o.status==OrderStatus.CANCELLED)return o;if(o.status!=OrderStatus.PENDING && o.status!=OrderStatus.APPROVED)throw new BusinessException("Chỉ được hủy đơn trước khi bắt đầu giao.");if(note==null || note.isBlank() || note.length()>1000)throw new BusinessException("Vui lòng nhập lý do hủy (tối đa 1.000 ký tự).");cancel(o,actor.username,note.trim());}
            case "REFUND" -> {expect(o,OrderStatus.CANCELLED);if(o.paymentStatus!=PaymentStatus.REFUND_PENDING)throw new BusinessException("Đơn không ở trạng thái chờ hoàn tiền.");if(note==null || note.isBlank() || note.length()>1000)throw new BusinessException("Nhập chứng từ hoặc ghi chú xác nhận hoàn tiền thủ công.");o.paymentStatus=PaymentStatus.REFUNDED;event(o,actor.username,"Đã hoàn tiền thủ công: "+note.trim());}
            default -> throw new BusinessException("Thao tác không hợp lệ.");
        }
        return o;
    }
    private void cancel(CustomerOrder order,String actor,String reason){
        if(reason.length()>1000)throw new BusinessException("Lý do hủy tối đa 1.000 ký tự.");
        if(!order.stockRestored){
            List<OrderItem> lines=new ArrayList<>(order.items);lines.sort(Comparator.comparing(i->i.product.id));
            for(OrderItem line:lines){Product p=products.lockById(line.product.id).orElseThrow(NotFoundException::new);em.refresh(p,LockModeType.PESSIMISTIC_WRITE);p.stock=Math.addExact(p.stock,line.quantity);movement(p,line.quantity,order.code,"Hoàn tồn khi hủy đơn",actor);}
            order.stockRestored=true;
        }
        order.status=OrderStatus.CANCELLED;if(order.paymentStatus==PaymentStatus.PAID)order.paymentStatus=PaymentStatus.REFUND_PENDING;
        event(order,actor,reason);
    }
    private void expect(CustomerOrder order,OrderStatus expected){if(order.status!=expected)throw new BusinessException("Trạng thái đơn đã thay đổi. Vui lòng tải lại trang.");}
    private void checkOwner(CustomerOrder order,UserAccount account){if(account==null || !order.account.id.equals(account.id))throw new AccessDeniedException("Bạn không có quyền xem đơn này.");}
    private void event(CustomerOrder order,String actor,String note){OrderEvent e=new OrderEvent();e.order=order;e.actor=actor;e.status=order.status;e.note=note;e.createdAt=LocalDateTime.now(clock);order.history.add(e);}
    private void movement(Product product,int delta,String reference,String reason,String actor){StockMovement m=new StockMovement();m.product=product;m.delta=delta;m.balance=product.stock;m.reference=reference;m.reason=reason;m.actor=actor;m.createdAt=LocalDateTime.now(clock);movements.save(m);}
}
