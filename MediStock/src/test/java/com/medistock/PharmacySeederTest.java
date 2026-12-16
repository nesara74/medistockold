package com.medistock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PharmacySeederTest {
 private ShopRepository shops;
 private UserRepository users;
 private MedicineRepository meds;
 private ShopOrderRepository orders;
 private ShopOrderItemRepository items;
 private NotificationRepository notifications;
 private PasswordEncoder encoder;

 private final Map<String,Shop> shopsByName = new LinkedHashMap<>();
 private final Map<String,AppUser> usersByName = new LinkedHashMap<>();
 private final Map<Long,List<Medicine>> medsByShop = new HashMap<>();
 private final Map<Long,ShopOrder> ordersById = new LinkedHashMap<>();
 private final List<ShopOrderItem> allItems = new ArrayList<>();
 private final List<Notification> allNotifications = new ArrayList<>();
 private final AtomicLong seq = new AtomicLong(0);

 @BeforeEach
 void setUp() {
  shops = mock(ShopRepository.class);
  users = mock(UserRepository.class);
  meds = mock(MedicineRepository.class);
  orders = mock(ShopOrderRepository.class);
  items = mock(ShopOrderItemRepository.class);
  notifications = mock(NotificationRepository.class);
  encoder = new BCryptPasswordEncoder();

  when(shops.findByName(anyString())).thenAnswer(inv -> Optional.ofNullable(shopsByName.get(inv.getArgument(0))));
  when(shops.save(any(Shop.class))).thenAnswer(inv -> {
   Shop s = inv.getArgument(0);
   if (s.id == null) s.id = seq.incrementAndGet();
   shopsByName.put(s.name, s);
   return s;
  });
  when(users.findByUsername(anyString())).thenAnswer(inv -> Optional.ofNullable(usersByName.get(inv.getArgument(0))));
  when(users.save(any(AppUser.class))).thenAnswer(inv -> {
   AppUser u = inv.getArgument(0);
   if (u.id == null) u.id = seq.incrementAndGet();
   usersByName.put(u.username, u);
   return u;
  });
  when(users.findAll()).thenAnswer(inv -> new ArrayList<>(usersByName.values()));
  when(meds.findByShopId(anyLong())).thenAnswer(inv -> new ArrayList<>(medsByShop.getOrDefault(inv.getArgument(0), List.of())));
  when(meds.save(any(Medicine.class))).thenAnswer(inv -> {
   Medicine m = inv.getArgument(0);
   if (m.id == null) m.id = seq.incrementAndGet();
   medsByShop.computeIfAbsent(m.shop.id, k -> new ArrayList<>()).add(m);
   return m;
  });
  when(orders.save(any(ShopOrder.class))).thenAnswer(inv -> {
   ShopOrder o = inv.getArgument(0);
   if (o.id == null) o.id = seq.incrementAndGet();
   ordersById.put(o.id, o);
   return o;
  });
  when(orders.findByBuyerShopIdOrderByCreatedAtDesc(anyLong())).thenAnswer(inv -> {
   Long buyer = inv.getArgument(0);
   return ordersById.values().stream().filter(o -> o.buyerShop != null && buyer.equals(o.buyerShop.id)).toList();
  });
  when(items.save(any(ShopOrderItem.class))).thenAnswer(inv -> {
   ShopOrderItem i = inv.getArgument(0);
   if (i.id == null) i.id = seq.incrementAndGet();
   allItems.add(i);
   return i;
  });
  when(notifications.save(any(Notification.class))).thenAnswer(inv -> {
   Notification n = inv.getArgument(0);
   allNotifications.add(n);
   return n;
  });
 }

 private void runSeed() {
  PharmacySeeder.seed(shops, users, meds, orders, items, notifications, encoder);
 }

 private Medicine med(String shopName, String medName) {
  Shop s = shopsByName.get(shopName);
  return medsByShop.getOrDefault(s.id, List.of()).stream()
   .filter(m -> medName.equalsIgnoreCase(m.name)).findFirst().orElseThrow();
 }

 @Test
 void createsFiveShopsOwnersMedicinesAndOrdersExactlyOnce() {
  runSeed();

  assertEquals(5, shopsByName.size());
  for (String username : List.of("healthplus@medistock.local", "carewell@medistock.local", "medicare@medistock.local",
   "lifeline@medistock.local", "citypharmacy@medistock.local")) {
   AppUser u = usersByName.get(username);
   assertNotNull(u, username);
   assertEquals("SHOP_OWNER", u.role);
   assertTrue(u.active);
   assertTrue(encoder.matches("shop123", u.password), username);
  }
  for (Shop s : shopsByName.values()) { assertTrue(s.verified); assertTrue(s.active); }

  long medCount = medsByShop.values().stream().mapToLong(List::size).sum();
  assertEquals(70, medCount);
  assertEquals(14, medsByShop.get(shopsByName.get("HealthPlus Medicals").id).size());

  assertEquals(150, med("HealthPlus Medicals", "Paracetamol 500 mg").quantity);
  assertEquals(12, med("CareWell Pharmacy", "Paracetamol 500 mg").quantity);
  assertEquals(0, med("CareWell Pharmacy", "Cetirizine 10 mg").quantity);
  assertEquals(150, med("LifeLine Medicals", "First Aid Bandages (Pack of 10)").quantity);
  assertEquals(31.5, med("City Pharmacy", "Paracetamol 500 mg").sellingPrice, 0.001);
  assertTrue(med("HealthPlus Medicals", "Azithromycin 250 mg").prescriptionRequired);
  assertFalse(med("HealthPlus Medicals", "Paracetamol 500 mg").prescriptionRequired);
  for (List<Medicine> list : medsByShop.values())
   for (Medicine m : list) {
    assertTrue(m.expiryDate.isAfter(LocalDate.parse("2026-12-16")), m.name);
    String lower = m.name.toLowerCase();
    assertFalse(lower.contains("demo") || lower.contains("sample") || lower.contains("dummy") || lower.contains("test"), m.name);
   }

  assertEquals(6, ordersById.size());
  assertEquals(3, ordersById.values().stream().filter(o -> "COMPLETED".equals(o.status)).count());
  assertEquals(2, ordersById.values().stream().filter(o -> "PENDING".equals(o.status)).count());
  assertEquals(1, ordersById.values().stream().filter(o -> "ACCEPTED".equals(o.status)).count());
  assertEquals(7, allItems.size());
  assertEquals(3, allNotifications.size());
  for (ShopOrder o : ordersById.values()) assertNotNull(o.orderReference);

  runSeed(); // second run must be a no-op

  assertEquals(5, shopsByName.size());
  assertEquals(16, usersByName.size()); // 5 owners + 11 seeded workers
  assertTrue(usersByName.values().stream().anyMatch(u -> "SHOP_WORKER".equals(u.role) && "BILLING".equals(u.workerPermission)));
  assertTrue(usersByName.values().stream().anyMatch(u -> "SHOP_WORKER".equals(u.role) && "INVENTORY".equals(u.workerPermission)));
  assertTrue(usersByName.values().stream().anyMatch(u -> "SHOP_WORKER".equals(u.role) && "BOTH".equals(u.workerPermission)));
  assertEquals(70, medsByShop.values().stream().mapToLong(List::size).sum());
  assertEquals(6, ordersById.size());
  assertEquals(3, allNotifications.size());
 }

 @Test
 void legacyBannedWordNamesAreRenamed() {
  Shop legacy = new Shop();
  legacy.id = 900L; legacy.name = "MediStock Demo Pharmacy"; legacy.verified = true; legacy.active = true;
  shopsByName.put(legacy.name, legacy);
  AppUser legacyUser = new AppUser();
  legacyUser.id = 901L; legacyUser.username = "testowner1"; legacyUser.fullName = "Test Owner";
  legacyUser.role = "SHOP_OWNER"; legacyUser.shop = legacy; legacyUser.active = true;
  usersByName.put(legacyUser.username, legacyUser);

  runSeed();

  assertEquals("GreenCross Medicals", legacy.name);
  assertEquals("Amit Verma", legacyUser.fullName);
 }
}
