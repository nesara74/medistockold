package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/orders")
class OrderController {
 private final ShopOrderRepository orders;
 private final ShopOrderItemRepository items;
 private final ShopRepository shops;
 private final MedicineRepository meds;
 private final NotificationRepository notifications;
 private final PaymentRecordRepository payments;

 private static final List<String> PAYMENT_METHODS = List.of("UPI", "ONLINE", "BANK_TRANSFER", "CASH_ON_DELIVERY");

 OrderController(ShopOrderRepository o, ShopOrderItemRepository i, ShopRepository s, MedicineRepository m, NotificationRepository n, PaymentRecordRepository p) {
  orders = o; items = i; shops = s; meds = m; notifications = n; payments = p;
 }

 // ---------------- create ----------------

 @PostMapping
 @Transactional
 @ResponseStatus(HttpStatus.CREATED)
 Map<String,Object> create(@RequestBody Map<String,Object> b, HttpSession session) {
  AppUser u = SessionUser.get(session);
  SessionUser.requireOwner(u);
  SessionUser.requireVerifiedShop(u);
  Long sellerId;
  try { sellerId = Long.valueOf(String.valueOf(b.get("sellerShopId"))); }
  catch (Exception e) { throw bad("Seller shop is required"); }
  if (u.shop.id.equals(sellerId)) throw bad("You cannot order from your own shop");
  Shop seller = shops.findById(sellerId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found"));
  if (!seller.verified || !seller.active) throw bad("Seller shop is not verified or not active");
  String paymentMethod = String.valueOf(b.getOrDefault("paymentMethod", "UPI")).trim().toUpperCase();
  if (!PAYMENT_METHODS.contains(paymentMethod)) throw bad("Payment preference must be UPI, Online, Bank Transfer or Cash on Delivery");
  Object raw = b.get("items");
  if (!(raw instanceof List<?> list) || list.isEmpty()) throw bad("Add at least one item");

  Map<Long,Integer> quantities = new LinkedHashMap<>();
  for (Object rawItem : list) {
   if (!(rawItem instanceof Map<?,?> row)) throw bad("Invalid order item");
   Long mid; int qty;
   try {
    mid = Long.valueOf(String.valueOf(row.get("medicineId")));
    qty = Integer.parseInt(String.valueOf(row.get("quantity")));
   } catch (Exception e) { throw bad("Medicine and quantity are required for every item"); }
   if (qty < 1) throw bad("Quantity must be positive");
   quantities.merge(mid, qty, Integer::sum);
  }

  ShopOrder order = new ShopOrder();
  order.buyerShop = u.shop;
  order.sellerShop = seller;
  order.paymentMethod = paymentMethod;
  order.paymentStatus = "UNPAID";
  order.notes = String.valueOf(b.getOrDefault("notes", "")).trim();
  order.totalAmount = 0.0;
  orders.save(order);
  order.orderReference = order.id == null ? "MS-" + System.currentTimeMillis() : "MS-" + String.format("%06d", order.id);
  double total = 0.0;
  for (Map.Entry<Long,Integer> entry : quantities.entrySet()) {
   Medicine m = meds.findByIdAndShopId(entry.getKey(), sellerId)
    .orElseThrow(() -> bad("Medicine does not belong to seller shop"));
   int available = m.quantity == null ? 0 : m.quantity;
   if (entry.getValue() > available)
    throw bad("Insufficient stock for " + m.name + " — only " + available + " available");
   double unitPrice = m.sellingPrice == null ? 0.0 : m.sellingPrice;
   ShopOrderItem oi = new ShopOrderItem();
   oi.order = order;
   oi.medicine = m;
   oi.quantity = entry.getValue();
   oi.unitPrice = unitPrice;
   oi.medicineName = m.name == null ? "" : m.name;
   oi.brand = m.brand == null ? "" : m.brand;
   items.save(oi);
   total += unitPrice * entry.getValue();
  }
  order.totalAmount = round(total);
  orders.save(order);
  notify(seller, order, "New stock request " + ref(order) + " from " + u.shop.name + " (" + money(order.totalAmount) + ")");
  return view(order);
 }

 // ---------------- reads ----------------

 @GetMapping
 List<Map<String,Object>> list(HttpSession s) {
  AppUser u = SessionUser.get(s);
  if ("SUPER_ADMIN".equals(u.role)) {
   List<ShopOrder> all = new ArrayList<>(orders.findAll());
   all.sort(Comparator.comparing((ShopOrder o) -> o.createdAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed());
   return all.stream().map(this::view).toList();
  }
  SessionUser.requireOwner(u);
  return orders.findByBuyerShopIdOrSellerShopIdOrderByCreatedAtDesc(u.shop.id, u.shop.id).stream().map(this::view).toList();
 }

 @GetMapping("/outgoing")
 List<Map<String,Object>> outgoing(HttpSession s) {
  AppUser u = SessionUser.get(s);
  SessionUser.requireOwner(u);
  return orders.findByBuyerShopIdOrderByCreatedAtDesc(u.shop.id).stream().map(this::view).toList();
 }

 @GetMapping("/incoming")
 List<Map<String,Object>> incoming(HttpSession s) {
  AppUser u = SessionUser.get(s);
  SessionUser.requireOwner(u);
  return orders.findBySellerShopIdOrderByCreatedAtDesc(u.shop.id).stream().map(this::view).toList();
 }

 @GetMapping("/{id}")
 Map<String,Object> getOne(@PathVariable Long id, HttpSession s) {
  AppUser u = SessionUser.get(s);
  ShopOrder o = orders.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
  if ("SUPER_ADMIN".equals(u.role)) return view(o);
  SessionUser.requireOwner(u);
  requireParticipant(u, o);
  return view(o);
 }

 // ---------------- workflow endpoints ----------------

 @PutMapping("/{id}/accept")
 @Transactional
 Map<String,Object> accept(@PathVariable Long id, HttpSession s) { return doAccept(SessionUser.get(s), id); }

 @PutMapping("/{id}/reject")
 @Transactional
 Map<String,Object> reject(@PathVariable Long id, HttpSession s) { return doReject(SessionUser.get(s), id); }

 @PutMapping("/{id}/processing")
 @Transactional
 Map<String,Object> processing(@PathVariable Long id, HttpSession s) { return doProcessing(SessionUser.get(s), id); }

 @PutMapping("/{id}/ship")
 @Transactional
 Map<String,Object> ship(@PathVariable Long id, HttpSession s) { return doShip(SessionUser.get(s), id); }

 @PutMapping("/{id}/complete")
 @Transactional
 Map<String,Object> complete(@PathVariable Long id, HttpSession s) { return doComplete(SessionUser.get(s), id); }

 @PutMapping("/{id}/cancel")
 @Transactional
 Map<String,Object> cancel(@PathVariable Long id, HttpSession s) { return doCancel(SessionUser.get(s), id); }

 /** Legacy generic endpoint kept for compatibility; dispatches to the same workflow logic. */
 @PatchMapping("/{id}/status")
 @Transactional
 Map<String,Object> status(@PathVariable Long id, @RequestBody Map<String,String> b, HttpSession s) {
  AppUser u = SessionUser.get(s);
  String st = b.getOrDefault("status", "").trim().toUpperCase();
  return switch (st) {
   case "ACCEPTED" -> doAccept(u, id);
   case "REJECTED" -> doReject(u, id);
   case "PROCESSING" -> doProcessing(u, id);
   case "SHIPPED" -> doShip(u, id);
   case "COMPLETED" -> doComplete(u, id);
   case "CANCELLED" -> doCancel(u, id);
   default -> throw bad("Invalid status. Use ACCEPTED, REJECTED, PROCESSING, SHIPPED, COMPLETED or CANCELLED");
  };
 }

 // ---------------- workflow implementation (must run inside a transaction) ----------------

 private Map<String,Object> doAccept(AppUser u, Long id) {
  SessionUser.requireOwner(u);
  ShopOrder o = lockOrder(id);
  requireSeller(u, o);
  requireStatus(o, List.of("PENDING"), "accept");
  List<ShopOrderItem> lines = sortedItems(o);
  List<Medicine> locked = new ArrayList<>();
  for (ShopOrderItem item : lines) locked.add(lockMedicine(item));
  for (int i = 0; i < lines.size(); i++) {
   Medicine m = locked.get(i);
   int available = m.quantity == null ? 0 : m.quantity;
   int qty = lines.get(i).quantity == null ? 0 : lines.get(i).quantity;
   if (qty > available) throw conflict("Insufficient stock for " + m.name + " — only " + available + " available. The request stays pending.");
  }
  for (int i = 0; i < lines.size(); i++) {
   Medicine m = locked.get(i);
   m.quantity = (m.quantity == null ? 0 : m.quantity) - (lines.get(i).quantity == null ? 0 : lines.get(i).quantity);
   meds.save(m);
  }
  o.status = "ACCEPTED";
  o.acceptedAt = LocalDateTime.now();
  touch(o);
  orders.save(o);
  if ("CASH_ON_DELIVERY".equals(o.paymentMethod)) {
   PaymentRecord pr = payments.findByOrderId(o.id).orElseGet(() -> {
    PaymentRecord r = new PaymentRecord();
    r.order = o;
    r.paymentMethod = "CASH_ON_DELIVERY";
    r.paymentStatus = "COD_PENDING";
    r.amount = o.totalAmount;
    r.sellerUpiId = o.sellerShop == null ? "" : (o.sellerShop.upiId == null ? "" : o.sellerShop.upiId);
    r.sellerQrCode = o.sellerShop == null ? "" : (o.sellerShop.upiQr == null ? "" : o.sellerShop.upiQr);
    r.bankDetails = o.sellerShop == null ? "" : (o.sellerShop.bankDetails == null ? "" : o.sellerShop.bankDetails);
    return r;
   });
   pr.paymentStatus = "COD_PENDING";
   pr.updatedAt = LocalDateTime.now();
   payments.save(pr);
   o.paymentStatus = "COD_PENDING";
   orders.save(o);
  }
  notify(o.buyerShop, o, "Order " + ref(o) + " accepted by " + o.sellerShop.name + " — stock reserved");
  return view(o);
 }

 private Map<String,Object> doReject(AppUser u, Long id) {
  SessionUser.requireOwner(u);
  ShopOrder o = lockOrder(id);
  requireSeller(u, o);
  requireStatus(o, List.of("PENDING"), "reject");
  o.status = "REJECTED";
  touch(o);
  orders.save(o);
  notify(o.buyerShop, o, "Order " + ref(o) + " was rejected by " + o.sellerShop.name);
  return view(o);
 }

 private Map<String,Object> doProcessing(AppUser u, Long id) {
  SessionUser.requireOwner(u);
  ShopOrder o = lockOrder(id);
  requireSeller(u, o);
  requireStatus(o, List.of("ACCEPTED"), "mark as processing");
  o.status = "PROCESSING";
  touch(o);
  orders.save(o);
  notify(o.buyerShop, o, "Order " + ref(o) + " is being prepared by " + o.sellerShop.name);
  return view(o);
 }

 private Map<String,Object> doShip(AppUser u, Long id) {
  SessionUser.requireOwner(u);
  ShopOrder o = lockOrder(id);
  requireSeller(u, o);
  requireStatus(o, List.of("PROCESSING"), "ship");
  o.status = "SHIPPED";
  o.dispatchedAt = LocalDateTime.now();
  touch(o);
  orders.save(o);
  notify(o.buyerShop, o, "Order " + ref(o) + " has been dispatched by " + o.sellerShop.name);
  return view(o);
 }

 private Map<String,Object> doComplete(AppUser u, Long id) {
  SessionUser.requireOwner(u);
  ShopOrder o = lockOrder(id);
  requireBuyer(u, o);
  requireStatus(o, List.of("SHIPPED"), "complete");
  for (ShopOrderItem item : sortedItems(o)) {
   Medicine sellerMed = lockMedicine(item);
   int qty = item.quantity == null ? 0 : item.quantity;
   Medicine buyerMed = findBuyerMedicine(o.buyerShop.id, sellerMed);
   if (buyerMed == null) {
    buyerMed = new Medicine();
    buyerMed.shop = o.buyerShop;
    buyerMed.name = sellerMed.name;
    buyerMed.brand = sellerMed.brand;
    buyerMed.batchNumber = sellerMed.batchNumber;
    buyerMed.barcode = sellerMed.barcode;
    buyerMed.expiryDate = sellerMed.expiryDate;
    buyerMed.rack = sellerMed.rack;
    buyerMed.reorderLevel = sellerMed.reorderLevel;
    buyerMed.quantity = qty;
    buyerMed.purchasePrice = item.unitPrice;
    buyerMed.sellingPrice = item.unitPrice;
   } else {
    buyerMed.quantity = (buyerMed.quantity == null ? 0 : buyerMed.quantity) + qty;
    buyerMed.purchasePrice = item.unitPrice;
   }
   meds.save(buyerMed);
  }
  o.status = "COMPLETED";
  o.completedAt = LocalDateTime.now();
  touch(o);
  orders.save(o);
  notify(o.sellerShop, o, "Order " + ref(o) + " completed — delivery confirmed by " + o.buyerShop.name);
  return view(o);
 }

 private Map<String,Object> doCancel(AppUser u, Long id) {
  SessionUser.requireOwner(u);
  ShopOrder o = lockOrder(id);
  requireParticipant(u, o);
  requireStatus(o, List.of("PENDING", "ACCEPTED", "PROCESSING"), "cancel");
  if ("ACCEPTED".equals(o.status) || "PROCESSING".equals(o.status)) {
   for (ShopOrderItem item : sortedItems(o)) {
    Medicine m = lockMedicine(item);
    m.quantity = (m.quantity == null ? 0 : m.quantity) + (item.quantity == null ? 0 : item.quantity);
    meds.save(m);
   }
  }
  o.status = "CANCELLED";
  o.cancelledAt = LocalDateTime.now();
  touch(o);
  orders.save(o);
  Shop other = u.shop.id.equals(o.buyerShop.id) ? o.sellerShop : o.buyerShop;
  notify(other, o, "Order " + ref(o) + " was cancelled by " + u.shop.name);
  return view(o);
 }

 // ---------------- helpers ----------------

 private ShopOrder lockOrder(Long id) {
  return orders.findByIdForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
 }

 private Medicine lockMedicine(ShopOrderItem item) {
  if (item.medicine == null || item.medicine.id == null) throw bad("Order item has no medicine");
  return meds.findById(item.medicine.id).orElseThrow(() -> bad("Medicine no longer exists for order item"));
 }

 private List<ShopOrderItem> sortedItems(ShopOrder o) {
  List<ShopOrderItem> lines = new ArrayList<>(items.findByOrderId(o.id));
  lines.sort(Comparator.comparing(i -> i.id == null ? Long.MAX_VALUE : i.id));
  return lines;
 }

 private Medicine findBuyerMedicine(Long buyerShopId, Medicine sellerMed) {
  for (Medicine m : meds.findByShopId(buyerShopId)) {
   if (sameText(m.name, sellerMed.name) && sameText(m.brand, sellerMed.brand) && sameText(m.batchNumber, sellerMed.batchNumber)) return m;
  }
  return null;
 }

 private static boolean sameText(String a, String b) {
  String x = a == null ? "" : a.trim();
  String y = b == null ? "" : b.trim();
  return x.equalsIgnoreCase(y);
 }

 private void requireSeller(AppUser u, ShopOrder o) {
  if (u.shop == null || o.sellerShop == null || !u.shop.id.equals(o.sellerShop.id))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the seller shop can do this");
 }

 private void requireBuyer(AppUser u, ShopOrder o) {
  if (u.shop == null || o.buyerShop == null || !u.shop.id.equals(o.buyerShop.id))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the buyer shop can do this");
 }

 private void requireParticipant(AppUser u, ShopOrder o) {
  boolean participant = u.shop != null && o.buyerShop != null && o.sellerShop != null
   && (u.shop.id.equals(o.buyerShop.id) || u.shop.id.equals(o.sellerShop.id));
  if (!participant) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this order");
 }

 private void requireStatus(ShopOrder o, List<String> allowed, String action) {
  if (!allowed.contains(o.status))
   throw conflict("Order " + ref(o) + " is " + o.status + " — it cannot be " + action + " right now (allowed from: " + String.join(", ", allowed) + ")");
 }

 private void notify(Shop shop, ShopOrder order, String message) {
  if (shop == null) return;
  Notification n = new Notification();
  n.shop = shop;
  n.order = order;
  n.message = message;
  notifications.save(n);
 }

 private void touch(ShopOrder o) { o.updatedAt = LocalDateTime.now(); }

 private static String ref(ShopOrder o) { return o.orderReference == null ? ("#" + o.id) : o.orderReference; }
 private static String ts(LocalDateTime t) { return t == null ? "" : t.toString(); }
 private static double round(double v) { return Math.round(v * 100.0) / 100.0; }
 private static String money(double v) { return "₹" + String.format("%.2f", v); }
 private static ResponseStatusException bad(String msg) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg); }
 private static ResponseStatusException conflict(String msg) { return new ResponseStatusException(HttpStatus.CONFLICT, msg); }

 private Map<String,Object> view(ShopOrder o) {
  Map<String,Object> v = new LinkedHashMap<>();
  v.put("id", o.id);
  v.put("orderReference", ref(o));
  v.put("buyerShop", o.buyerShop == null ? "" : o.buyerShop.name);
  v.put("sellerShop", o.sellerShop == null ? "" : o.sellerShop.name);
  v.put("buyerShopId", o.buyerShop == null ? 0 : o.buyerShop.id);
  v.put("sellerShopId", o.sellerShop == null ? 0 : o.sellerShop.id);
  v.put("status", o.status);
  v.put("paymentMethod", o.paymentMethod == null ? "UPI" : o.paymentMethod);
  v.put("paymentStatus", o.paymentStatus == null ? "UNPAID" : o.paymentStatus);
  v.put("totalAmount", o.totalAmount);
  v.put("notes", o.notes == null ? "" : o.notes);
  v.put("createdAt", ts(o.createdAt));
  v.put("updatedAt", ts(o.updatedAt));
  v.put("acceptedAt", ts(o.acceptedAt));
  v.put("dispatchedAt", ts(o.dispatchedAt));
  v.put("completedAt", ts(o.completedAt));
  v.put("cancelledAt", ts(o.cancelledAt));
  PaymentRecord pr = payments.findByOrderId(o.id).orElse(null);
  if (pr != null) {
   v.put("paymentRecordStatus", pr.paymentStatus == null ? "" : pr.paymentStatus);
   v.put("transactionReference", pr.transactionReference == null ? "" : pr.transactionReference);
   v.put("sellerUpiId", pr.sellerUpiId == null ? "" : pr.sellerUpiId);
   v.put("sellerQrCode", pr.sellerQrCode == null ? "" : pr.sellerQrCode);
   v.put("bankDetails", pr.bankDetails == null ? "" : pr.bankDetails);
   v.put("paymentAmount", pr.amount == null ? 0.0 : pr.amount);
   v.put("paymentVerifiedAt", pr.verifiedAt == null ? "" : pr.verifiedAt.toString());
   v.put("paymentRejectedReason", pr.rejectedReason == null ? "" : pr.rejectedReason);
  } else {
   v.put("paymentRecordStatus", "NONE");
   v.put("transactionReference", "");
   v.put("sellerUpiId", o.sellerShop == null ? "" : (o.sellerShop.upiId == null ? "" : o.sellerShop.upiId));
   v.put("sellerQrCode", o.sellerShop == null ? "" : (o.sellerShop.upiQr == null ? "" : o.sellerShop.upiQr));
   v.put("bankDetails", o.sellerShop == null ? "" : (o.sellerShop.bankDetails == null ? "" : o.sellerShop.bankDetails));
   v.put("paymentAmount", o.totalAmount);
  }
  List<Map<String,Object>> lines = new ArrayList<>();
  for (ShopOrderItem item : items.findByOrderId(o.id)) {
   Map<String,Object> line = new LinkedHashMap<>();
   double unit = item.unitPrice == null ? 0.0 : item.unitPrice;
   int qty = item.quantity == null ? 0 : item.quantity;
   line.put("id", item.id);
   line.put("medicineId", item.medicine == null ? null : item.medicine.id);
   line.put("name", item.medicineName != null && !item.medicineName.isBlank() ? item.medicineName : (item.medicine == null || item.medicine.name == null ? "" : item.medicine.name));
   line.put("brand", item.brand != null && !item.brand.isBlank() ? item.brand : (item.medicine == null || item.medicine.brand == null ? "" : item.medicine.brand));
   line.put("quantity", qty);
   line.put("unitPrice", unit);
   line.put("lineTotal", round(unit * qty));
   lines.add(line);
  }
  v.put("items", lines);
  return v;
 }
}
