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
class PaymentController {
  private final ShopOrderRepository orders;
  private final PaymentRecordRepository payments;
  private final ShopRepository shops;
  private final NotificationRepository notifications;
  private final WorkerActivityRepository activityLogs;
  private final ShopOrderItemRepository items;

  PaymentController(ShopOrderRepository o, PaymentRecordRepository p, ShopRepository s, NotificationRepository n, WorkerActivityRepository l, ShopOrderItemRepository i) {
   orders = o; payments = p; shops = s; notifications = n; activityLogs = l; items = i;
  }

  // ---------------- buyer submits payment reference ----------------

  @PostMapping("/{id}/payment")
  @Transactional
  Map<String,Object> submitPayment(@PathVariable Long id, @RequestBody Map<String,String> b, HttpSession session) {
   AppUser u = SessionUser.get(session);
   SessionUser.requireOwner(u);
   ShopOrder o = lockOrder(id);
   requireBuyer(u, o);

   String paymentMethod = o.paymentMethod == null ? "UPI" : o.paymentMethod.toUpperCase();
   String reference = b.getOrDefault("transactionReference", "").trim();
   if (reference.isBlank()) throw bad("Transaction reference is required");

   PaymentRecord pr = payments.findByOrderId(id).orElseGet(() -> {
    PaymentRecord r = new PaymentRecord();
    r.order = o;
    r.paymentMethod = paymentMethod;
    r.paymentStatus = "PENDING";
    r.amount = o.totalAmount;
    r.sellerUpiId = o.sellerShop == null ? "" : (o.sellerShop.upiId == null ? "" : o.sellerShop.upiId);
    r.sellerQrCode = o.sellerShop == null ? "" : (o.sellerShop.upiQr == null ? "" : o.sellerShop.upiQr);
    r.bankDetails = o.sellerShop == null ? "" : (o.sellerShop.bankDetails == null ? "" : o.sellerShop.bankDetails);
    return r;
   });
   pr.transactionReference = reference;
   pr.paymentStatus = "SUBMITTED";
   pr.updatedAt = LocalDateTime.now();
   payments.save(pr);

   o.paymentStatus = "SUBMITTED";
   o.updatedAt = LocalDateTime.now();
   orders.save(o);

   notify(o.sellerShop, o, "Payment submitted for order " + ref(o) + " by " + u.shop.name + " — reference: " + reference);
   ActivityLog.record(activityLogs, u, "PAYMENT_SUBMITTED", "Submitted payment for order " + ref(o) + " (" + paymentMethod + ")");

   return view(o, pr);
  }

  // ---------------- seller verifies payment ----------------

  @PutMapping("/{id}/payment/verify")
  @Transactional
  Map<String,Object> verifyPayment(@PathVariable Long id, @RequestBody Map<String,String> b, HttpSession session) {
   AppUser u = SessionUser.get(session);
   SessionUser.requireOwner(u);
   ShopOrder o = lockOrder(id);
   requireSeller(u, o);

   PaymentRecord pr = payments.findByOrderId(id)
    .orElseThrow(() -> bad("No payment record found for this order"));

   if (!"SUBMITTED".equals(pr.paymentStatus)) throw bad("Payment is not in submitted state — cannot verify");
   pr.paymentStatus = "VERIFIED";
   pr.verifiedBy = u.id;
   pr.verifiedAt = LocalDateTime.now();
   pr.rejectedReason = null;
   pr.updatedAt = LocalDateTime.now();
   payments.save(pr);

   o.paymentStatus = "VERIFIED";
   o.updatedAt = LocalDateTime.now();
   orders.save(o);

   notify(o.buyerShop, o, "Payment verified for order " + ref(o) + " by " + o.sellerShop.name);
   ActivityLog.record(activityLogs, u, "PAYMENT_VERIFIED", "Verified payment for order " + ref(o));

   return view(o, pr);
  }

  // ---------------- seller rejects payment ----------------

  @PutMapping("/{id}/payment/reject")
  @Transactional
  Map<String,Object> rejectPayment(@PathVariable Long id, @RequestBody Map<String,String> b, HttpSession session) {
   AppUser u = SessionUser.get(session);
   SessionUser.requireOwner(u);
   ShopOrder o = lockOrder(id);
   requireSeller(u, o);

   PaymentRecord pr = payments.findByOrderId(id)
    .orElseThrow(() -> bad("No payment record found for this order"));

   if (!"SUBMITTED".equals(pr.paymentStatus)) throw bad("Payment is not in submitted state — cannot reject");
   String reason = b.getOrDefault("rejectedReason", "").trim();
   pr.paymentStatus = "REJECTED";
   pr.verifiedBy = u.id;
   pr.verifiedAt = LocalDateTime.now();
   pr.rejectedReason = reason.isBlank() ? "Rejected by seller" : reason;
   pr.updatedAt = LocalDateTime.now();
   payments.save(pr);

   o.paymentStatus = "REJECTED";
   o.updatedAt = LocalDateTime.now();
   orders.save(o);

   notify(o.buyerShop, o, "Payment rejected for order " + ref(o) + " by " + o.sellerShop.name + (reason.isBlank() ? "" : " — " + reason));
   ActivityLog.record(activityLogs, u, "PAYMENT_REJECTED", "Rejected payment for order " + ref(o) + (reason.isBlank() ? "" : ": " + reason));

   return view(o, pr);
  }

  // ---------------- mark COD as collected ----------------

  @PutMapping("/{id}/payment/cod-collect")
  @Transactional
  Map<String,Object> codCollect(@PathVariable Long id, HttpSession session) {
   AppUser u = SessionUser.get(session);
   SessionUser.requireOwner(u);
   ShopOrder o = lockOrder(id);
   requireParticipant(u, o);

   PaymentRecord pr = payments.findByOrderId(id)
    .orElseThrow(() -> bad("No payment record found for this order"));

   String method = o.paymentMethod == null ? "" : o.paymentMethod.toUpperCase();
   if (!"CASH_ON_DELIVERY".equals(method)) throw bad("COD collection is only available for Cash on Delivery orders");
   if (!"COD_PENDING".equals(pr.paymentStatus)) throw bad("COD payment is not in pending state — cannot collect");

   pr.paymentStatus = "COD_COLLECTED";
   pr.verifiedBy = u.id;
   pr.verifiedAt = LocalDateTime.now();
   pr.updatedAt = LocalDateTime.now();
   payments.save(pr);

   o.paymentStatus = "COLLECTED";
   o.updatedAt = LocalDateTime.now();
   orders.save(o);

   Shop other = u.shop.id.equals(o.buyerShop.id) ? o.sellerShop : o.buyerShop;
   notify(other, o, "COD payment collected for order " + ref(o) + " by " + u.shop.name);
   ActivityLog.record(activityLogs, u, "COD_COLLECTED", "COD payment collected for order " + ref(o));

   return view(o, pr);
  }

  // ---------------- get payment details ----------------

  @GetMapping("/{id}/payment")
  Map<String,Object> getPayment(@PathVariable Long id, HttpSession session) {
   AppUser u = SessionUser.get(session);
   if ("SUPER_ADMIN".equals(u.role)) {
    ShopOrder o = orders.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    PaymentRecord pr = payments.findByOrderId(id).orElse(null);
    return view(o, pr);
   }
   SessionUser.requireOwner(u);
   ShopOrder o = orders.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
   requireParticipant(u, o);
   PaymentRecord pr = payments.findByOrderId(id).orElse(null);
   return view(o, pr);
  }

  // ---------------- initialize COD pending when order accepted ----------------

  @Transactional
  void initializeCODIfNeeded(ShopOrder o) {
   String method = o.paymentMethod == null ? "" : o.paymentMethod.toUpperCase();
   if ("CASH_ON_DELIVERY".equals(method)) {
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
    if (pr.paymentStatus == null || "PENDING".equals(pr.paymentStatus)) {
     pr.paymentStatus = "COD_PENDING";
     pr.updatedAt = LocalDateTime.now();
     payments.save(pr);
    }
    o.paymentStatus = "COD_PENDING";
    orders.save(o);
   }
  }

  // ---------------- helpers ----------------

  private ShopOrder lockOrder(Long id) {
   return orders.findByIdForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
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

  private void notify(Shop shop, ShopOrder order, String message) {
   if (shop == null) return;
   Notification n = new Notification();
   n.shop = shop;
   n.order = order;
   n.message = message;
   notifications.save(n);
  }

  private static String ref(ShopOrder o) { return o.orderReference == null ? ("#" + o.id) : o.orderReference; }

  private Map<String,Object> view(ShopOrder o, PaymentRecord pr) {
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
   v.put("createdAt", o.createdAt == null ? "" : o.createdAt.toString());
   v.put("updatedAt", o.updatedAt == null ? "" : o.updatedAt.toString());
   v.put("acceptedAt", o.acceptedAt == null ? "" : o.acceptedAt.toString());
   v.put("dispatchedAt", o.dispatchedAt == null ? "" : o.dispatchedAt.toString());
   v.put("completedAt", o.completedAt == null ? "" : o.completedAt.toString());
   v.put("cancelledAt", o.cancelledAt == null ? "" : o.cancelledAt.toString());

   if (pr != null) {
    v.put("paymentRecordId", pr.id);
    v.put("paymentRecordStatus", pr.paymentStatus);
    v.put("transactionReference", pr.transactionReference == null ? "" : pr.transactionReference);
    v.put("sellerUpiId", pr.sellerUpiId == null ? "" : pr.sellerUpiId);
    v.put("sellerQrCode", pr.sellerQrCode == null ? "" : pr.sellerQrCode);
    v.put("bankDetails", pr.bankDetails == null ? "" : pr.bankDetails);
    v.put("amount", pr.amount == null ? 0.0 : pr.amount);
    v.put("verifiedBy", pr.verifiedBy == null ? 0 : pr.verifiedBy);
    v.put("verifiedAt", pr.verifiedAt == null ? "" : pr.verifiedAt.toString());
    v.put("rejectedReason", pr.rejectedReason == null ? "" : pr.rejectedReason);
    v.put("paymentCreatedAt", pr.createdAt == null ? "" : pr.createdAt.toString());
    v.put("paymentUpdatedAt", pr.updatedAt == null ? "" : pr.updatedAt.toString());
   } else {
    v.put("paymentRecordStatus", "NONE");
    v.put("transactionReference", "");
    v.put("sellerUpiId", o.sellerShop == null ? "" : (o.sellerShop.upiId == null ? "" : o.sellerShop.upiId));
    v.put("sellerQrCode", o.sellerShop == null ? "" : (o.sellerShop.upiQr == null ? "" : o.sellerShop.upiQr));
    v.put("bankDetails", o.sellerShop == null ? "" : (o.sellerShop.bankDetails == null ? "" : o.sellerShop.bankDetails));
    v.put("amount", o.totalAmount);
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

  private static double round(double v) { return Math.round(v * 100.0) / 100.0; }
  private static ResponseStatusException bad(String msg) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg); }
}
