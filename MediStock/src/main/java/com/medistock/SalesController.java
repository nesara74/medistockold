package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/sales")
class SalesController {
 private final SalesInvoiceRepository invoices;
 private final SalesInvoiceItemRepository invoiceItems;
 private final MedicineRepository medicines;
 private final UserRepository users;
 private final ShopOrderRepository orders;
 private final WorkerActivityRepository activityLogs;

 SalesController(SalesInvoiceRepository invoices, SalesInvoiceItemRepository invoiceItems,
                 MedicineRepository medicines, UserRepository users, ShopOrderRepository orders, WorkerActivityRepository activityLogs) {
  this.invoices=invoices; this.invoiceItems=invoiceItems; this.medicines=medicines; this.users=users; this.orders=orders; this.activityLogs=activityLogs;
 }

 @PostMapping("/invoices")
 @Transactional
 @ResponseStatus(HttpStatus.CREATED)
  Map<String,Object> create(@RequestBody Map<String,Object> body, HttpSession session) {
   AppUser actor=SessionUser.get(session);
   SessionUser.requireBilling(actor);
   String customer=String.valueOf(body.getOrDefault("customerName","")).trim();
   if(customer.isBlank()) throw bad("Customer name is required");
   String paymentMethod=String.valueOf(body.getOrDefault("paymentMethod","UPI")).trim().toUpperCase();
   if(!paymentMethod.equals("UPI")&&!paymentMethod.equals("CASH")&&!paymentMethod.equals("CREDIT_CARD")&&!paymentMethod.equals("DEBIT_CARD")&&!paymentMethod.equals("OTHER"))
    throw bad("Payment mode must be UPI, Cash, Credit Card, Debit Card or Other");
  Object rawItems=body.get("items");
  if(!(rawItems instanceof List<?> list) || list.isEmpty()) throw bad("Add at least one medicine");

  Map<Long,Integer> quantities=new LinkedHashMap<>();
  for(Object raw:list) {
   if(!(raw instanceof Map<?,?> item)) throw bad("Invalid invoice item");
   Long medicineId=parseLong(item.get("medicineId"));
   Integer quantity=parseInt(item.get("quantity"));
   if(medicineId==null || quantity==null || quantity<=0) throw bad("Medicine and positive quantity are required");
   quantities.merge(medicineId,quantity,Integer::sum);
  }

  SalesInvoice invoice=new SalesInvoice();
  invoice.shop=actor.shop;
  invoice.billedBy=actor;
   invoice.customerName=customer;
   invoice.paymentMethod=paymentMethod;
  double total=0.0, profit=0.0;

  for(Map.Entry<Long,Integer> entry:quantities.entrySet()) {
   Medicine medicine=medicines.findById(entry.getKey())
    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid medicine"));
   if(medicine.shop==null || !Objects.equals(medicine.shop.id,actor.shop.id))
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Medicine does not belong to your shop");
   int available=medicine.quantity==null?0:medicine.quantity;
   int quantity=entry.getValue();
   if(quantity>available)
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Insufficient stock for "+medicine.name);

   double selling=medicine.sellingPrice==null?0.0:medicine.sellingPrice;
   double purchase=medicine.purchasePrice==null?0.0:medicine.purchasePrice;
   double lineTotal=round(selling*quantity);
   double lineProfit=round((selling-purchase)*quantity);
   SalesInvoiceItem line=new SalesInvoiceItem();
   line.invoice=invoice;
   line.medicineId=medicine.id;
   line.medicineName=medicine.name==null?"":medicine.name;
   line.brand=medicine.brand==null?"":medicine.brand;
   line.quantity=quantity;
   line.purchasePriceSnapshot=purchase;
   line.sellingPriceSnapshot=selling;
   line.lineTotal=lineTotal;
   line.lineProfit=lineProfit;
   invoice.items.add(line);
   medicine.quantity=available-quantity;
   medicines.save(medicine);
   total+=lineTotal;
   profit+=lineProfit;
  }
   invoice.totalAmount=round(total);
   invoice.grossProfit=round(profit);
   invoices.save(invoice);
   ActivityLog.record(activityLogs,actor,"CREATE_INVOICE","Created invoice #"+invoice.id+" for "+customer+" ("+round(total)+")");
   return invoiceView(invoice);
 }

 @GetMapping("/invoices")
 @Transactional(readOnly=true)
  List<Map<String,Object>> history(HttpSession session) {
   AppUser actor=SessionUser.get(session);
   SessionUser.requireBilling(actor);
  List<SalesInvoice> list=actor.role.equals("SHOP_OWNER")
   ? invoices.findByShopIdOrderByCreatedAtDesc(actor.shop.id)
   : invoices.findByShopIdAndBilledByIdOrderByCreatedAtDesc(actor.shop.id,actor.id);
  return list.stream().map(this::invoiceView).toList();
 }

 @GetMapping("/dashboard")
 @Transactional(readOnly=true)
 Map<String,Object> dashboard(HttpSession session) {
   AppUser actor=SessionUser.get(session);
   SessionUser.ownerOrWorker(actor);
   boolean billing=SessionUser.canBilling(actor);
   List<SalesInvoice> shopInvoices=invoices.findByShopIdOrderByCreatedAtDesc(actor.shop.id);
   List<SalesInvoice> visible=actor.role.equals("SHOP_OWNER")?shopInvoices:
    billing?shopInvoices.stream().filter(i->i.billedBy!=null&&i.billedBy.id.equals(actor.id)).toList():List.of();

  double revenue=0, profit=0; int units=0;
  for(SalesInvoice invoice:visible) {
   revenue+=invoice.totalAmount==null?0:invoice.totalAmount;
   profit+=invoice.grossProfit==null?0:invoice.grossProfit;
   for(SalesInvoiceItem item:invoiceItems.findByInvoiceId(invoice.id))
    units+=item.quantity==null?0:item.quantity;
  }
  List<Medicine> stock=medicines.findByShopId(actor.shop.id);
  int stockUnits=stock.stream().mapToInt(m->m.quantity==null?0:m.quantity).sum();
  int low= (int) stock.stream().filter(m->(m.quantity==null?0:m.quantity)<= (m.reorderLevel==null?0:m.reorderLevel)).count();

  LinkedHashMap<String,Object> result=new LinkedHashMap<>();
  result.put("revenue",round(revenue));
  result.put("grossProfit",round(profit));
  result.put("billCount",visible.size());
  result.put("unitsSold",units);
  result.put("stockUnits",stockUnits);
  result.put("lowStockCount",low);
   result.put("workersCount",actor.role.equals("SHOP_OWNER")?users.findByShopIdAndRoleAndActiveTrue(actor.shop.id,"SHOP_WORKER").size():0);
   result.put("medicineCount",stock.size());
   List<ShopOrder> outgoing=orders.findByBuyerShopIdOrderByCreatedAtDesc(actor.shop.id);
   List<ShopOrder> incoming=orders.findBySellerShopIdOrderByCreatedAtDesc(actor.shop.id);
   long pendingIncoming=0, completedExchanges=0;
   for(ShopOrder o:incoming) if("PENDING".equals(o.status)) pendingIncoming++;
   for(ShopOrder o:outgoing) if("COMPLETED".equals(o.status)) completedExchanges++;
   for(ShopOrder o:incoming) if("COMPLETED".equals(o.status)) completedExchanges++;
    boolean owner="SHOP_OWNER".equals(actor.role);
    result.put("exchangeOutgoing",owner?outgoing.size():0);
    result.put("exchangeIncoming",owner?incoming.size():0);
    result.put("exchangePending",owner?pendingIncoming:0);
    result.put("exchangeCompleted",owner?completedExchanges:0);
   result.put("recentBills",billing?visible.stream().limit(8).map(this::invoiceView).toList():List.of());

  if(actor.role.equals("SHOP_OWNER")) {
   Map<Long,LinkedHashMap<String,Object>> workerMap=new LinkedHashMap<>();
   for(SalesInvoice invoice:shopInvoices) {
    if(invoice.billedBy==null || !"SHOP_WORKER".equals(invoice.billedBy.role)) continue;
    LinkedHashMap<String,Object> row=workerMap.computeIfAbsent(invoice.billedBy.id,k->{
     LinkedHashMap<String,Object> w=new LinkedHashMap<>();
     w.put("id",invoice.billedBy.id); w.put("name",invoice.billedBy.fullName==null?invoice.billedBy.username:invoice.billedBy.fullName);
     w.put("bills",0); w.put("units",0); w.put("revenue",0.0); w.put("profit",0.0);
     return w;
    });
    row.put("bills",(Integer)row.get("bills")+1);
    row.put("revenue",round((Double)row.get("revenue")+ (invoice.totalAmount==null?0:invoice.totalAmount)));
    row.put("profit",round((Double)row.get("profit")+ (invoice.grossProfit==null?0:invoice.grossProfit)));
    int workerUnits=invoiceItems.findByInvoiceId(invoice.id).stream().mapToInt(i->i.quantity==null?0:i.quantity).sum();
    row.put("units",(Integer)row.get("units")+workerUnits);
   }
   result.put("workerActivity",new ArrayList<>(workerMap.values()));
  } else result.put("workerActivity",List.of());
  return result;
 }

 private Map<String,Object> invoiceView(SalesInvoice invoice) {
  LinkedHashMap<String,Object> view=new LinkedHashMap<>();
  view.put("id",invoice.id);
  view.put("customerName",invoice.customerName);
  view.put("billedBy",invoice.billedBy==null?"":(invoice.billedBy.fullName==null?invoice.billedBy.username:invoice.billedBy.fullName));
  view.put("billedByRole",invoice.billedBy==null?"":invoice.billedBy.role);
  view.put("createdAt",invoice.createdAt==null?"":invoice.createdAt.toString());
   view.put("totalAmount",invoice.totalAmount);
   view.put("grossProfit",invoice.grossProfit);
   view.put("paymentMethod",invoice.paymentMethod==null?"UPI":invoice.paymentMethod);
  List<SalesInvoiceItem> lines=invoice.items.isEmpty()&&invoice.id!=null
   ? invoiceItems.findByInvoiceId(invoice.id) : invoice.items;
  view.put("items",lines.stream().map(i->{
   LinkedHashMap<String,Object> item=new LinkedHashMap<>();
   item.put("medicineId",i.medicineId); item.put("name",i.medicineName); item.put("brand",i.brand);
   item.put("quantity",i.quantity); item.put("purchasePrice",i.purchasePriceSnapshot);
   item.put("sellingPrice",i.sellingPriceSnapshot); item.put("lineTotal",i.lineTotal); item.put("lineProfit",i.lineProfit);
   return item;
  }).toList());
  return view;
 }

 private static ResponseStatusException bad(String message) {
  return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);
 }
 private static Long parseLong(Object value) { try{return Long.valueOf(String.valueOf(value));}catch(Exception e){return null;} }
 private static Integer parseInt(Object value) { try{return Integer.valueOf(String.valueOf(value));}catch(Exception e){return null;} }
 private static double round(double value) { return Math.round(value*100.0)/100.0; }
}
