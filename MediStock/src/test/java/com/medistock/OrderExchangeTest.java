package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderExchangeTest {
 private ShopOrderRepository orders;
 private ShopOrderItemRepository items;
 private ShopRepository shops;
 private MedicineRepository meds;
 private NotificationRepository notifications;
 private PaymentRecordRepository payments;
 private OrderController controller;
 private NetworkController network;
 private final List<ShopOrderItem> savedItems = new ArrayList<>();
 private final List<Notification> savedNotifications = new ArrayList<>();
 private final List<Medicine> savedMeds = new ArrayList<>();
 private final List<PaymentRecord> savedPayments = new ArrayList<>();

 @BeforeEach
 void setUp() {
  orders = mock(ShopOrderRepository.class);
  items = mock(ShopOrderItemRepository.class);
  shops = mock(ShopRepository.class);
  meds = mock(MedicineRepository.class);
  notifications = mock(NotificationRepository.class);
  payments = mock(PaymentRecordRepository.class);
  controller = new OrderController(orders, items, shops, meds, notifications, payments);
  network = new NetworkController(meds, shops, notifications);

  AtomicLong orderIds = new AtomicLong(0);
  AtomicLong itemIds = new AtomicLong(0);
  when(orders.save(any(ShopOrder.class))).thenAnswer(inv -> {
   ShopOrder o = inv.getArgument(0);
   if (o.id == null) o.id = orderIds.incrementAndGet();
   return o;
  });
  when(items.save(any(ShopOrderItem.class))).thenAnswer(inv -> {
   ShopOrderItem i = inv.getArgument(0);
   if (i.id == null) i.id = itemIds.incrementAndGet();
   savedItems.add(i);
   return i;
  });
  when(items.findByOrderId(anyLong())).thenAnswer(inv -> new ArrayList<>(savedItems));
  when(notifications.save(any(Notification.class))).thenAnswer(inv -> {
   Notification n = inv.getArgument(0);
   savedNotifications.add(n);
   return n;
  });
  when(meds.save(any(Medicine.class))).thenAnswer(inv -> {
   Medicine m = inv.getArgument(0);
   savedMeds.add(m);
   return m;
  });
  when(payments.findByOrderId(anyLong())).thenReturn(Optional.empty());
 }

 private Shop shop(long id, String name, boolean verified) {
  Shop s = new Shop();
  s.id = id; s.name = name; s.verified = verified; s.active = true;
  s.address = "MG Road"; s.phone = "9999999999"; s.licenseNumber = "DL-" + id;
  return s;
 }

 private AppUser user(String role, Shop shop) {
  AppUser u = new AppUser();
  u.id = 1L; u.username = "u" + shop.id; u.fullName = "User"; u.role = role; u.shop = shop; u.active = true;
  return u;
 }

 private HttpSession sessionFor(AppUser u) {
  HttpSession s = mock(HttpSession.class);
  when(s.getAttribute("user")).thenReturn(u);
  return s;
 }

 private Medicine medicine(long id, Shop shop, String name, int qty, double price) {
  Medicine m = new Medicine();
  m.id = id; m.shop = shop; m.name = name; m.brand = "Generic";
  m.batchNumber = "B1"; m.barcode = "BC1"; m.quantity = qty;
  m.reorderLevel = 5; m.purchasePrice = price - 10; m.sellingPrice = price;
  m.expiryDate = java.time.LocalDate.of(2027, 1, 1); m.rack = "A1";
  return m;
 }

 private ShopOrderItem stubOrder(Shop buyer, Shop seller, String status, Medicine med, int qty, double unitPrice) {
  ShopOrder o = new ShopOrder();
  o.id = 5L; o.orderReference = "MS-000005"; o.buyerShop = buyer; o.sellerShop = seller;
  o.status = status; o.paymentMethod = "UPI"; o.paymentStatus = "UNPAID"; o.totalAmount = qty * unitPrice;
  ShopOrderItem i = new ShopOrderItem();
  i.id = 1L; i.order = o; i.medicine = med; i.quantity = qty; i.unitPrice = unitPrice;
  i.medicineName = med.name; i.brand = med.brand;
  savedItems.add(i);
  when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
  when(orders.findById(5L)).thenReturn(Optional.of(o));
  when(meds.findById(med.id)).thenReturn(Optional.of(med));
  return i;
 }

 // ----- network search -----

 @Test
 void networkSearchExcludesOwnShopAndReturnsOtherShopsStock() {
  Shop mine = shop(10, "Mine", true);
  Shop other = shop(20, "Other Pharmacy", true);
  Medicine m = medicine(7, other, "Paracetamol", 100, 50.0);
  when(meds.searchNetwork(eq("para"), eq(""), isNull(), eq(10L), any(Pageable.class))).thenReturn(List.of(m));

  var result = network.searchMedicines("para", "", null, sessionFor(user("SHOP_OWNER", mine)));

  assertEquals(1, result.size());
  assertEquals("Other Pharmacy", result.get(0).get("shopName"));
  assertEquals(100, result.get(0).get("quantity"));
  assertEquals(50.0, result.get(0).get("price"));
 }

 @Test
 void unverifiedShopCannotUseNetworkSearch() {
  Shop mine = shop(10, "Mine", false);
  ResponseStatusException ex = assertThrows(ResponseStatusException.class,
   () -> network.searchMedicines("para", "", null, sessionFor(user("SHOP_OWNER", mine))));
  assertEquals(403, ex.getStatusCode().value());
 }

 // ----- create order -----

 @Test
 void createOrderSucceedsWithReferenceTotalAndNotification() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 100, 50.0);
  when(shops.findById(3L)).thenReturn(Optional.of(seller));
  when(meds.findByIdAndShopId(7L, 3L)).thenReturn(Optional.of(m));

  var result = controller.create(Map.of(
   "sellerShopId", 3L, "paymentMethod", "BANK_TRANSFER", "notes", "urgent",
   "items", List.of(Map.of("medicineId", 7L, "quantity", 30))),
   sessionFor(user("SHOP_OWNER", buyer)));

  assertEquals("PENDING", result.get("status"));
  assertEquals("UNPAID", result.get("paymentStatus"));
  assertEquals("MS-000001", result.get("orderReference"));
  assertEquals(1500.0, result.get("totalAmount"));
  assertEquals(100, m.quantity); // stock is only reserved on accept
  assertEquals(1, savedItems.size());
  assertEquals(50.0, savedItems.get(0).unitPrice);
  assertEquals(1, savedNotifications.size());
  assertEquals(3L, savedNotifications.get(0).shop.id);
 }

 @Test
 void createOrderFromOwnShopRejected() {
  Shop mine = shop(2, "Mine", true);
  ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.create(Map.of(
   "sellerShopId", 2L, "items", List.of(Map.of("medicineId", 7L, "quantity", 1))),
   sessionFor(user("SHOP_OWNER", mine))));
  assertEquals(400, ex.getStatusCode().value());
 }

 @Test
 void createOrderFromUnverifiedSellerRejected() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", false);
  when(shops.findById(3L)).thenReturn(Optional.of(seller));
  ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.create(Map.of(
   "sellerShopId", 3L, "items", List.of(Map.of("medicineId", 7L, "quantity", 1))),
   sessionFor(user("SHOP_OWNER", buyer))));
  assertEquals(400, ex.getStatusCode().value());
 }

 @Test
 void createOrderExceedingStockRejected() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 10, 50.0);
  when(shops.findById(3L)).thenReturn(Optional.of(seller));
  when(meds.findByIdAndShopId(7L, 3L)).thenReturn(Optional.of(m));
  ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.create(Map.of(
   "sellerShopId", 3L, "items", List.of(Map.of("medicineId", 7L, "quantity", 30))),
   sessionFor(user("SHOP_OWNER", buyer))));
  assertEquals(400, ex.getStatusCode().value());
 }

 @Test
 void createOrderByUnverifiedBuyerShopRejected() {
  Shop buyer = shop(2, "Buyer", false);
  ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.create(Map.of(
   "sellerShopId", 3L, "items", List.of(Map.of("medicineId", 7L, "quantity", 1))),
   sessionFor(user("SHOP_OWNER", buyer))));
  assertEquals(403, ex.getStatusCode().value());
 }

 // ----- accept / reject -----

 @Test
 void acceptReservesStockByDeductingSellerInventory() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 100, 50.0);
  stubOrder(buyer, seller, "PENDING", m, 30, 50.0);

  var result = controller.accept(5L, sessionFor(user("SHOP_OWNER", seller)));

  assertEquals("ACCEPTED", result.get("status"));
  assertEquals(70, m.quantity);
  assertFalse(String.valueOf(result.get("acceptedAt")).isBlank());
 }

 @Test
 void acceptWithInsufficientStockFailsAndKeepsStockAndStatus() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 20, 50.0);
  ShopOrderItem item = stubOrder(buyer, seller, "PENDING", m, 30, 50.0);

  ResponseStatusException ex = assertThrows(ResponseStatusException.class,
   () -> controller.accept(5L, sessionFor(user("SHOP_OWNER", seller))));

  assertEquals(409, ex.getStatusCode().value());
  assertEquals(20, m.quantity);
  assertEquals("PENDING", item.order.status);
 }

 @Test
 void rejectByWrongShopForbidden() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 100, 50.0);
  stubOrder(buyer, seller, "PENDING", m, 30, 50.0);

  ResponseStatusException ex = assertThrows(ResponseStatusException.class,
   () -> controller.reject(5L, sessionFor(user("SHOP_OWNER", buyer))));
  assertEquals(403, ex.getStatusCode().value());
 }

 @Test
 void shipFromPendingRejected() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 100, 50.0);
  stubOrder(buyer, seller, "PENDING", m, 30, 50.0);

  ResponseStatusException ex = assertThrows(ResponseStatusException.class,
   () -> controller.ship(5L, sessionFor(user("SHOP_OWNER", seller))));
  assertEquals(409, ex.getStatusCode().value());
 }

 // ----- complete / cancel -----

 @Test
 void completeCreatesBuyerStockFromReceivedQuantity() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine sellerMed = medicine(7, seller, "Paracetamol", 70, 50.0);
  stubOrder(buyer, seller, "SHIPPED", sellerMed, 30, 50.0);
  when(meds.findByShopId(2L)).thenReturn(List.of());

  var result = controller.complete(5L, sessionFor(user("SHOP_OWNER", buyer)));

  assertEquals("COMPLETED", result.get("status"));
  assertEquals(70, sellerMed.quantity); // seller stock untouched at completion
  Medicine received = savedMeds.stream().filter(x -> x.shop != null && x.shop.id.equals(2L)).findFirst().orElseThrow();
  assertEquals(30, received.quantity);
  assertEquals(50.0, received.purchasePrice);
  assertEquals(50.0, received.sellingPrice);
 }

 @Test
 void completeMergesIntoExistingBuyerMedicine() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine sellerMed = medicine(7, seller, "Paracetamol", 70, 50.0);
  stubOrder(buyer, seller, "SHIPPED", sellerMed, 30, 50.0);
  Medicine existing = medicine(21, buyer, "Paracetamol", 5, 45.0);
  when(meds.findByShopId(2L)).thenReturn(List.of(existing));

   controller.complete(5L, sessionFor(user("SHOP_OWNER", buyer)));

  assertEquals(35, existing.quantity);
 }

 @Test
 void cancelAcceptedOrderRestoresReservedStock() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 70, 50.0);
  stubOrder(buyer, seller, "ACCEPTED", m, 30, 50.0);

  var result = controller.cancel(5L, sessionFor(user("SHOP_OWNER", buyer)));

  assertEquals("CANCELLED", result.get("status"));
  assertEquals(100, m.quantity);
 }

 @Test
 void cancelShippedOrderRejected() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Medicine m = medicine(7, seller, "Paracetamol", 70, 50.0);
  stubOrder(buyer, seller, "SHIPPED", m, 30, 50.0);

  ResponseStatusException ex = assertThrows(ResponseStatusException.class,
   () -> controller.cancel(5L, sessionFor(user("SHOP_OWNER", buyer))));
  assertEquals(409, ex.getStatusCode().value());
  assertEquals(70, m.quantity);
 }

 // ----- access control -----

 @Test
 void outsiderShopCannotViewOrder() {
  Shop buyer = shop(2, "Buyer", true);
  Shop seller = shop(3, "Seller", true);
  Shop outsider = shop(9, "Outsider", true);
  Medicine m = medicine(7, seller, "Paracetamol", 100, 50.0);
  stubOrder(buyer, seller, "PENDING", m, 30, 50.0);

  ResponseStatusException ex = assertThrows(ResponseStatusException.class,
   () -> controller.getOne(5L, sessionFor(user("SHOP_OWNER", outsider))));
  assertEquals(403, ex.getStatusCode().value());
 }
}
