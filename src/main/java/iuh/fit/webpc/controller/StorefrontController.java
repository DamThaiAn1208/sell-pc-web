package iuh.fit.webpc.controller;

import iuh.fit.webpc.dto.AccountForms.CheckoutForm;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.service.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class StorefrontController {
    private final CatalogService catalog;private final CartService carts;private final AccountService accounts;private final OrderService orders;
    public StorefrontController(CatalogService catalog,CartService carts,AccountService accounts,OrderService orders){this.catalog=catalog;this.carts=carts;this.accounts=accounts;this.orders=orders;}
    @InitBinder void directFields(WebDataBinder binder){binder.initDirectFieldAccess();}
    @GetMapping("/") public String home(Model model){model.addAttribute("products",catalog.featured());model.addAttribute("home",catalog.homeSections());model.addAttribute("activeNav","home");return "home";}
    @GetMapping("/products")
    public String products(@RequestParam(required=false)String q,@RequestParam(required=false)Long categoryId,@RequestParam(required=false)String brand,
        @RequestParam(required=false)BigDecimal minPrice,@RequestParam(required=false)BigDecimal maxPrice,@RequestParam(required=false)String cpu,@RequestParam(required=false)String ram,@RequestParam(required=false)String gpu,
        @RequestParam(defaultValue="newest")String sort,@RequestParam(defaultValue="0")int page,Model model){
        String effectiveSort = (q != null && !q.isBlank() && "newest".equals(sort)) ? "semantic" : sort;
        try{
            model.addAttribute("page",catalog.searchSemantic(q,categoryId,brand,minPrice,maxPrice,cpu,ram,gpu,effectiveSort,page).page());
        }catch(BusinessException e){
            model.addAttribute("error",e.getMessage());
            model.addAttribute("page",Page.empty());
        }
        model.addAttribute("q",q);model.addAttribute("categoryId",categoryId);model.addAttribute("brand",brand);model.addAttribute("minPrice",minPrice);model.addAttribute("maxPrice",maxPrice);
        model.addAttribute("cpu",cpu);model.addAttribute("ram",ram);model.addAttribute("gpu",gpu);model.addAttribute("sort",effectiveSort);model.addAttribute("brands",catalog.brands());model.addAttribute("priceRanges",CatalogService.PRICE_RANGES);
        Category selectedCategory = catalog.category(categoryId);
        model.addAttribute("selectedCategory", selectedCategory);
        model.addAttribute("categoryTrail", selectedCategory != null ? catalog.breadcrumbTrail(selectedCategory) : List.of());
        model.addAttribute("activeNav","products");return "products/catalog";
    }
    @GetMapping("/api/vector-search")
    @ResponseBody
    public Map<String, Object> vectorSearchApi(
            @RequestParam String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "false") boolean fast) {
        var suggestions = catalog.suggestQueries(q);
        if (q.isBlank()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("query", "");
            empty.put("totalMatches", 0L);
            empty.put("suggestions", suggestions);
            empty.put("results", List.of());
            return empty;
        }
        var result = catalog.searchSemantic(q, categoryId, null, null, null, null, null, null, "semantic", 0, fast);
        List<Map<String, Object>> hits = result.page().getContent().stream().map(p -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("code", p.getCode());
            item.put("name", p.getName());
            item.put("category", p.getCategory() != null ? p.getCategory().getName() : "");
            item.put("brand", p.getBrand() != null ? p.getBrand() : "");
            item.put("configSummary", p.getConfigSummary() != null ? p.getConfigSummary() : "");
            item.put("price", p.getPrice());
            item.put("imageUrl", p.getImageUrl());
            item.put("matchPercent", result.matchScores().getOrDefault(p.getId(), 0));
            return item;
        }).toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", q);
        body.put("model", result.activeModel());
        body.put("indexedVectors", result.indexedVectors());
        body.put("totalMatches", result.page().getTotalElements());
        body.put("suggestions", suggestions);
        body.put("results", hits);
        return body;
    }
    @GetMapping("/products/{id}")public String product(@PathVariable Long id,Model model){
        Product p=catalog.product(id);
        model.addAttribute("product",p);
        String about=p.getDescription()==null||p.getDescription().isBlank()?p.getName():p.getDescription();
        model.addAttribute("pageDescription",about.length()>160?about.substring(0,157)+"...":about);
        model.addAttribute("ogImage",p.getImageUrl());
        model.addAttribute("categoryTrail",catalog.breadcrumbTrail(p.getCategory()));
        model.addAttribute("relatedProducts",catalog.related(p));
        return "products/detail";
    }
    @GetMapping("/chinh-sach")public String policy(){return "policy";}
    @GetMapping("/cart")public String cart(Authentication auth,HttpSession session,Model model){var cart=carts.view(auth,session);model.addAttribute("cart",cart);model.addAttribute("suggestions",cart.lines().isEmpty()?catalog.featured():List.of());notice(session,model);return "cart";}
    @PostMapping("/cart/add")public String add(@RequestParam Long productId,@RequestParam(defaultValue="1")int quantity,@RequestParam(defaultValue="false")boolean buyNow,Authentication auth,HttpSession session,RedirectAttributes redirect){
        try{carts.add(auth,session,productId,quantity);if(buyNow)return "redirect:/checkout";redirect.addFlashAttribute("success","Đã thêm sản phẩm vào giỏ hàng.");}catch(BusinessException e){redirect.addFlashAttribute("error",e.getMessage());}return "redirect:/products/"+productId;
    }
    @PostMapping("/cart/update")public String update(@RequestParam Long productId,@RequestParam int quantity,Authentication auth,HttpSession session,RedirectAttributes redirect){try{carts.update(auth,session,productId,quantity);redirect.addFlashAttribute("success","Đã cập nhật giỏ hàng.");}catch(BusinessException e){redirect.addFlashAttribute("error",e.getMessage());}return "redirect:/cart";}
    @PostMapping("/cart/remove")public String remove(@RequestParam Long productId,Authentication auth,HttpSession session,RedirectAttributes redirect){carts.remove(auth,session,productId);redirect.addFlashAttribute("success","Đã xóa sản phẩm khỏi giỏ hàng.");return "redirect:/cart";}
    @GetMapping("/checkout")public String checkout(Authentication auth,HttpSession session,Model model){
        UserAccount account=accounts.require(auth);CheckoutForm form=new CheckoutForm();form.recipient=account.getFullName();form.phone=account.getPhone();form.address=account.getAddress();form.requestKey=UUID.randomUUID().toString();
        session.setAttribute("checkoutKey",form.requestKey);model.addAttribute("checkoutForm",form);model.addAttribute("cart",carts.view(auth,session));notice(session,model);return "checkout";
    }
    @PostMapping("/checkout")public String place(@Valid @ModelAttribute("checkoutForm")CheckoutForm form,BindingResult result,Authentication auth,HttpSession session,Model model,RedirectAttributes redirect){
        if(!result.hasErrors())try{
            UserAccount customer=accounts.require(auth);
            if(!Objects.equals(session.getAttribute("checkoutKey"),form.requestKey)){
                // A successful repeated submission is safe; service rechecks ownership.
                var previous=orders.listForCustomer(customer).stream().filter(o->o.getRequestKey().equals(form.requestKey)).findFirst();
                if(previous.isPresent())return "redirect:/orders/"+previous.get().getId();
                throw new BusinessException("Phiên đặt hàng đã thay đổi. Vui lòng tải lại trang đặt hàng.");
            }
            CustomerOrder order=orders.place(customer,form);session.removeAttribute("checkoutKey");redirect.addFlashAttribute("success","Đặt hàng thành công! Mã đơn: "+order.getCode());return "redirect:/orders/"+order.getId();
        }catch(BusinessException e){model.addAttribute("error",e.getMessage());}
        else model.addAttribute("error","Vui lòng kiểm tra thông tin nhận hàng.");
        AuthController.fieldErrors(result,model);model.addAttribute("cart",carts.view(auth,session));return "checkout";
    }
    @GetMapping("/orders")public String orders(@RequestParam(required=false)OrderStatus status,Authentication auth,Model model){List<CustomerOrder> list=orders.listForCustomer(accounts.require(auth));if(status!=null)list=list.stream().filter(o->o.getStatus()==status).toList();model.addAttribute("orders",list);model.addAttribute("status",status);model.addAttribute("statuses",OrderStatus.values());return "orders/list";}
    @GetMapping("/orders/{id}")public String order(@PathVariable Long id,Authentication auth,Model model){model.addAttribute("order",orders.findForCustomer(id,accounts.require(auth)));return "orders/detail";}
    @PostMapping("/orders/{id}/cancel")public String cancel(@PathVariable Long id,@RequestParam(defaultValue="")String reason,Authentication auth,RedirectAttributes redirect){try{orders.cancelByCustomer(id,accounts.require(auth),reason);redirect.addFlashAttribute("success","Đã hủy đơn và hoàn lại tồn kho.");}catch(BusinessException e){redirect.addFlashAttribute("error",e.getMessage());}return "redirect:/orders/"+id;}
    private void notice(HttpSession session,Model model){Object notice=session.getAttribute("cartMergeNotice");if(notice!=null){model.addAttribute("success",notice);session.removeAttribute("cartMergeNotice");}}
}
