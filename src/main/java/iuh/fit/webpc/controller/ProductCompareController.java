package iuh.fit.webpc.controller;

import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.service.CompareService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class ProductCompareController {
    private final CompareService compareService;

    public ProductCompareController(CompareService compareService) {
        this.compareService = compareService;
    }

    @GetMapping("/products/compare")
    public String compare(@RequestParam(name = "ids", required = false) String ids, Model model,
                          HttpServletResponse response) {
        try {
            model.addAttribute("comparison", compareService.compare(ids));
        } catch (BusinessException e) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            model.addAttribute("comparison", CompareService.Comparison.empty());
            model.addAttribute("compareError", e.getMessage());
        }
        model.addAttribute("activeNav", "products");
        return "products/compare";
    }
}
