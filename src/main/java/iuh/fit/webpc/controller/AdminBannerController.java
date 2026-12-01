package iuh.fit.webpc.controller;

import iuh.fit.webpc.dto.BannerForm;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.service.BannerService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/banners")
public class AdminBannerController {
    private final BannerService banners;

    public AdminBannerController(BannerService banners) { this.banners = banners; }

    @InitBinder
    void bind(WebDataBinder binder) { binder.initDirectFieldAccess(); }

    @GetMapping
    public String list(@RequestParam(required = false) Long edit, Model model) {
        return page(edit == null ? new BannerForm() : BannerForm.from(banners.get(edit)), model);
    }

    @PostMapping("/save")
    public String save(@ModelAttribute("form") BannerForm form, BindingResult result,
                       @RequestParam(name = "imageUpload", required = false) MultipartFile image,
                       Model model, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("error", "Thứ tự hiển thị phải là số từ 0 đến 9999.");
            return page(form, model);
        }
        try {
            banners.save(form, image);
        } catch (BusinessException ex) {
            model.addAttribute("error", ex.getMessage());
            return page(form, model);
        }
        redirect.addFlashAttribute("success", "Đã lưu banner.");
        return "redirect:/admin/banners";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            banners.delete(id);
            redirect.addFlashAttribute("success", "Đã xóa banner.");
        } catch (BusinessException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/banners";
    }

    private String page(BannerForm form, Model model) {
        model.addAttribute("activePage", "banners");
        model.addAttribute("activeNav", "banners");
        model.addAttribute("title", "Banner trang chủ");
        model.addAttribute("banners", banners.all());
        model.addAttribute("form", form);
        return "admin/banners";
    }
}
