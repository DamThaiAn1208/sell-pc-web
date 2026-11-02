package iuh.fit.webpc.service;

import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.repository.*;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class CatalogService {
    private static final int FEATURED_LIMIT=4;
    private final ProductRepository products;private final CategoryRepository categories;
    public CatalogService(ProductRepository products,CategoryRepository categories){this.products=products;this.categories=categories;}
    /** Visible categories that have active products, directly or through a descendant. */
    public List<Category> categories(){
        List<Category> active=categories.findByActiveTrueOrderBySortOrderAscNameAsc().stream().filter(this::visible).toList();
        Set<Long> stocked=new HashSet<>(products.findActiveCategoryIds());
        Set<Long> withProducts=new HashSet<>();
        for(Category c:active){
            if(!stocked.contains(c.getId()))continue;
            for(Category a=c;a!=null && withProducts.add(a.getId());a=a.getParent());
        }
        List<Category> tree=new ArrayList<>();
        appendChildren(null,active.stream().filter(c->withProducts.contains(c.getId())).toList(),tree);
        return tree;
    }
    private void appendChildren(Long parentId,List<Category> all,List<Category> tree){
        for(Category c:all){
            Long parent=c.getParent()==null?null:c.getParent().getId();
            if(Objects.equals(parent,parentId)){tree.add(c);appendChildren(c.getId(),all,tree);}
        }
    }
    private boolean visible(Category c){Set<Long> seen=new HashSet<>();while(c!=null){if(!c.isActive() || !seen.add(c.getId()))return false;c=c.getParent();}return true;}
    /** One in-stock product per category for variety, topped up with the newest products. */
    public List<Product> featured(){
        Map<Long,Product> picks=new LinkedHashMap<>();
        for(Category c:categories()){
            if(picks.size()==FEATURED_LIMIT)break;
            products.findFirstByCategoryIdAndActiveTrueAndStockGreaterThanOrderByIdDesc(c.getId(),0).ifPresent(p->picks.put(p.getId(),p));
        }
        if(picks.size()<FEATURED_LIMIT)for(Product p:search(null,null,null,null,null,null,null,null,"newest",0)){
            if(picks.size()==FEATURED_LIMIT)break;
            picks.putIfAbsent(p.getId(),p);
        }
        return List.copyOf(picks.values());
    }
    public List<String> brands(){return products.findActiveBrands();}
    public Product product(Long id){Product p=products.findById(id).orElseThrow(NotFoundException::new);if(!p.isActive() || !visible(p.getCategory()))throw new NotFoundException();return p;}
    public List<Product> related(Product product){return search(null,product.getCategory().getId(),null,null,null,null,null,null,"newest",0).stream().filter(p->!p.getId().equals(product.getId())).limit(3).toList();}
    public Page<Product> search(String q,Long categoryId,String brand,BigDecimal minPrice,BigDecimal maxPrice,String cpu,String ram,String gpu,String sort,int page){
        if((minPrice!=null && minPrice.signum()<0)||(maxPrice!=null && maxPrice.signum()<0))throw new BusinessException("Giá lọc không được âm.");
        if(minPrice!=null && maxPrice!=null && minPrice.compareTo(maxPrice)>0)throw new BusinessException("Giá từ không được lớn hơn giá đến.");
        List<Category> visible=categories();Set<Long> ids=new HashSet<>();
        for(Category c:visible){if(categoryId==null){ids.add(c.getId());continue;}Category ancestor=c;while(ancestor!=null){if(ancestor.getId().equals(categoryId)){ids.add(c.getId());break;}ancestor=ancestor.getParent();}}
        if(ids.isEmpty())return Page.empty(PageRequest.of(Math.max(0,page),12));
        Sort ordering=switch(sort==null?"":sort){case "priceAsc","price_asc"->Sort.by("price").ascending();case "priceDesc","price_desc"->Sort.by("price").descending();case "name"->Sort.by("name").ascending();default->Sort.by("id").descending();};
        Specification<Product> filter=(root,query,cb)->{
            List<Predicate> p=new ArrayList<>();p.add(cb.isTrue(root.get("active")));p.add(root.get("category").get("id").in(ids));
            if(q!=null && !q.isBlank()){String pattern=like(q);p.add(cb.or(cb.like(cb.lower(root.get("name")),pattern,'\\'),cb.like(cb.lower(root.get("code")),pattern,'\\'),cb.like(cb.lower(root.get("configSummary")),pattern,'\\')));}
            if(brand!=null && !brand.isBlank())p.add(cb.equal(root.get("brand"),brand));
            if(minPrice!=null)p.add(cb.greaterThanOrEqualTo(root.get("price"),minPrice));if(maxPrice!=null)p.add(cb.lessThanOrEqualTo(root.get("price"),maxPrice));
            if(cpu!=null && !cpu.isBlank())p.add(cb.like(cb.lower(root.get("cpu")),like(cpu),'\\'));
            if(ram!=null && !ram.isBlank())p.add(cb.like(cb.lower(root.get("ram")),like(ram),'\\'));
            if(gpu!=null && !gpu.isBlank())p.add(cb.like(cb.lower(root.get("gpu")),like(gpu),'\\'));
            return cb.and(p.toArray(Predicate[]::new));
        };
        return products.findAll(filter,PageRequest.of(Math.max(0,page),12,ordering));
    }
    private String like(String text){return "%"+text.trim().toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";}
}
