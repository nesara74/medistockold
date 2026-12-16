package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/network")
class NetworkController {
 private final MedicineRepository meds;
 private final ShopRepository shops;
 private final NotificationRepository notifications;

 NetworkController(MedicineRepository m, ShopRepository s, NotificationRepository n) {
  meds = m; shops = s; notifications = n;
 }

 @GetMapping("/medicines")
 List<Map<String,Object>> searchMedicines(@RequestParam(defaultValue = "") String q,
                                          @RequestParam(defaultValue = "") String location,
                                          @RequestParam(required = false) Double maxPrice,
                                          HttpSession session) {
  AppUser u = SessionUser.get(session);
  Long excludeShopId = -1L;
  if (!"SUPER_ADMIN".equals(u.role)) {
   SessionUser.requireOwner(u);
   SessionUser.requireVerifiedShop(u);
   excludeShopId = u.shop.id;
  }
  List<Medicine> results = meds.searchNetwork(q.trim(), location.trim(), maxPrice, excludeShopId, Pageable.ofSize(100));
  List<Map<String,Object>> out = new ArrayList<>();
  for (Medicine m : results) {
   Map<String,Object> v = new LinkedHashMap<>();
   v.put("medicineId", m.id);
   v.put("name", m.name == null ? "" : m.name);
   v.put("brand", m.brand == null ? "" : m.brand);
   v.put("batchNumber", m.batchNumber == null ? "" : m.batchNumber);
   v.put("barcode", m.barcode == null ? "" : m.barcode);
   v.put("quantity", m.quantity == null ? 0 : m.quantity);
   v.put("price", m.sellingPrice);
   v.put("expiryDate", m.expiryDate == null ? "" : m.expiryDate.toString());
   v.put("rack", m.rack == null ? "" : m.rack);
   v.put("shopId", m.shop == null ? 0 : m.shop.id);
   v.put("shopName", m.shop == null ? "" : m.shop.name);
   v.put("shopAddress", m.shop == null || m.shop.address == null ? "" : m.shop.address);
   v.put("shopPhone", m.shop == null || m.shop.phone == null ? "" : m.shop.phone);
   out.add(v);
  }
  return out;
 }

 @GetMapping("/shops")
 List<Map<String,Object>> networkShops(HttpSession session) {
  AppUser u = SessionUser.get(session);
  Long excludeShopId = -1L;
  if (!"SUPER_ADMIN".equals(u.role)) {
   SessionUser.requireOwner(u);
   SessionUser.requireVerifiedShop(u);
   excludeShopId = u.shop.id;
  }
  List<Map<String,Object>> out = new ArrayList<>();
  for (Shop s : shops.findByVerifiedTrueAndActiveTrue()) {
   if (s.id != null && s.id.equals(excludeShopId)) continue;
   Map<String,Object> v = new LinkedHashMap<>();
   v.put("id", s.id);
   v.put("name", s.name == null ? "" : s.name);
   v.put("address", s.address == null ? "" : s.address);
   v.put("phone", s.phone == null ? "" : s.phone);
   out.add(v);
  }
  return out;
 }

 @GetMapping("/notifications")
  Map<String,Object> notifications(HttpSession session) {
   AppUser u = SessionUser.get(session);
   if ("SUPER_ADMIN".equals(u.role)) return Map.of("unread", 0L, "items", List.of());
   SessionUser.requireOwner(u);
   if (u.shop == null) return Map.of("unread", 0L, "items", List.of());
  List<Notification> list = notifications.findByShopIdOrderByCreatedAtDesc(u.shop.id);
  List<Map<String,Object>> out = new ArrayList<>();
  for (Notification n : list.stream().limit(20).toList()) {
   Map<String,Object> v = new LinkedHashMap<>();
   v.put("id", n.id);
   v.put("message", n.message == null ? "" : n.message);
   v.put("orderId", n.order == null ? null : n.order.id);
   v.put("orderReference", n.order == null ? "" : (n.order.orderReference == null ? ("#" + n.order.id) : n.order.orderReference));
   v.put("seen", n.seen);
   v.put("createdAt", n.createdAt == null ? "" : n.createdAt.toString());
   out.add(v);
  }
  return Map.of("unread", notifications.countByShopIdAndSeenFalse(u.shop.id), "items", out);
 }

 @PutMapping("/notifications/read-all")
 @Transactional
  Map<String,Object> markAllRead(HttpSession session) {
   AppUser u = SessionUser.get(session);
   if ("SUPER_ADMIN".equals(u.role)) return Map.of("message", "All notifications marked as read", "unread", 0L);
   SessionUser.requireOwner(u);
   if (u.shop != null) {
   for (Notification n : notifications.findByShopIdOrderByCreatedAtDesc(u.shop.id)) {
    if (!n.seen) {
     n.seen = true;
     notifications.save(n);
    }
   }
  }
  return Map.of("message", "All notifications marked as read", "unread", 0L);
 }
}
