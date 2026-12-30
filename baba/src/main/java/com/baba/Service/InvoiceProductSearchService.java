package com.baba.Service;
import com.baba.entity.*;
import com.baba.enums.*;
import com.baba.exception.*;
import com.baba.repository.CustomerRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;
@Service
public class InvoiceProductSearchService {
 public record Option(String id,Long productId,String productName,String productCode,Long warehouseId,String warehouseName,BigDecimal quantity,BigDecimal unitPrice){}
 public record Result(List<Option> content,int page,int size,boolean hasNext){}
 private final EntityManager em;private final CustomerRepository customers;
 public InvoiceProductSearchService(EntityManager em,CustomerRepository customers){this.em=em;this.customers=customers;}
 @Transactional(readOnly=true) public Result search(String keyword,InvoiceType type,InvoiceDirection direction,Long customerId,int page,int size){
  int safePage=Math.max(0,Math.min(page,10000)),safeSize=Math.max(1,Math.min(size,50));
  String term=keyword==null?"":keyword.trim().toLowerCase(Locale.ROOT);
  if(term.isEmpty())return new Result(List.of(),safePage,safeSize,false);
  if(term.length()>100)throw new BusinessRuleException("كلمة البحث طويلة جدًا.");
  String compactTerm=term.replaceAll("(?U)\\s+", "");
  boolean purchase=direction==InvoiceDirection.PURCHASE;
  Customer customer=null;
  if(customerId!=null){customer=customers.findById(customerId).orElseThrow(()->new ResourceNotFoundException("Customer not found"));if(!customer.isVisible())throw new BusinessRuleException("العميل غير متاح.");}
  if(purchase){if(customer==null)throw new BusinessRuleException("اختر العميل الذي تشتري منه.");}
  else if(type!=InvoiceType.SMALL_WHOLESALE){if(customer==null||!customer.getCategory().name().equals(type.name()))throw new BusinessRuleException("اختر العميل المناسب لنوع الفاتورة.");}
  else if(customer!=null)throw new BusinessRuleException("فاتورة القطاعي لا تستخدم حساب عميل مسجل.");
  List<Option> options=new ArrayList<>();
  if(purchase){
   var query=em.createQuery("select stock, coalesce(cp.price,p.purchasePrice) from WarehouseStock stock join fetch stock.product p join fetch stock.warehouse w left join CustomerPrice cp on cp.product=p and cp.customer.id=:customerId where p.active=true and (replace(lower(p.name),' ','') like :compactTerm or lower(coalesce(p.code,'')) like :term) order by p.name,p.id,w.id",Object[].class);
   query.setParameter("customerId",customerId).setParameter("term","%"+term+"%").setParameter("compactTerm","%"+compactTerm+"%").setFirstResult(safePage*safeSize).setMaxResults(safeSize+1);
   for(Object[] row:query.getResultList()){WarehouseStock stock=(WarehouseStock)row[0];Product p=stock.getProduct();Warehouse w=stock.getWarehouse();options.add(new Option(p.getId()+":"+w.getId(),p.getId(),p.getName(),p.getCode(),w.getId(),w.getName(),stock.getQuantity(),(BigDecimal)row[1]));}
  }else{
   boolean fixed=type==InvoiceType.BIG_WHOLESALE&&customer!=null&&customer.hasFixedPrices();
   PriceCategory category=type==InvoiceType.SMALL_WHOLESALE?PriceCategory.SMALL_WHOLESALE:PriceCategory.MEDIUM_WHOLESALE;
   var query=em.createQuery("select stock, case when :fixed=true and cp.price is not null then cp.price else coalesce(gp.price,p.wholesalePrice) end from WarehouseStock stock join fetch stock.product p join fetch stock.warehouse w left join CustomerPrice cp on cp.product=p and cp.customer.id=:customerId left join ProductPrice gp on gp.product=p and gp.category=:category where stock.quantity>0 and p.active=true and (replace(lower(p.name),' ','') like :compactTerm or lower(coalesce(p.code,'')) like :term) and (:big=true or gp.price is not null) order by p.name,p.id,w.id",Object[].class);
   query.setParameter("fixed",fixed).setParameter("big",type==InvoiceType.BIG_WHOLESALE).setParameter("customerId",customerId).setParameter("category",category).setParameter("term","%"+term+"%").setParameter("compactTerm","%"+compactTerm+"%").setFirstResult(safePage*safeSize).setMaxResults(safeSize+1);
   for(Object[] row:query.getResultList()){WarehouseStock stock=(WarehouseStock)row[0];Product p=stock.getProduct();Warehouse w=stock.getWarehouse();options.add(new Option(p.getId()+":"+w.getId(),p.getId(),p.getName(),p.getCode(),w.getId(),w.getName(),stock.getQuantity(),(BigDecimal)row[1]));}
  }
  boolean more=options.size()>safeSize;if(more)options=options.subList(0,safeSize);
  return new Result(List.copyOf(options),safePage,safeSize,more);
 }
}
