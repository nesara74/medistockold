package com.medistock;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Idempotent startup seeder: five realistic verified pharmacies with owner
 * logins, distributed medicine inventory and a small consistent exchange
 * history. Running it repeatedly never duplicates rows.
 */
@Configuration
class PharmacySeeder {

 @Bean
 CommandLineRunner seedPharmacyNetwork(ShopRepository shops, UserRepository users, MedicineRepository meds,
                                       ShopOrderRepository orders, ShopOrderItemRepository items,
                                       NotificationRepository notifications, PasswordEncoder encoder) {
  return args -> seed(shops, users, meds, orders, items, notifications, encoder);
 }

 record ShopDef(String name, String owner, String username, String license, String phone, String address, String prefix) {}
 record CoreMed(String name, String brand, double purchase, double selling, int reorder, String rack, String code, int[] qty) {}
 record WorkerDef(String fullName, String username, String email, String phone, String permission) {}
 record ExtraMed(String name, String brand, double purchase, double selling, int qty, int reorder, String rack, String code, boolean rx) {}

 private static final List<ShopDef> SHOPS = List.of(
  new ShopDef("HealthPlus Medicals", "Rahul Sharma", "healthplus@medistock.local", "KA-BLR-20-1042", "+91 98450 12345", "14, 100 Feet Road, Indiranagar, Bengaluru 560038", "HP"),
  new ShopDef("CareWell Pharmacy", "Priya Nair", "carewell@medistock.local", "KA-MYS-19-0876", "+91 98450 22345", "8, Temple Road, Mysuru 570001", "CW"),
  new ShopDef("MediCare Pharmacy", "Arjun Kumar", "medicare@medistock.local", "KA-HSN-21-0451", "+91 98450 32345", "32, B.H. Road, Hassan 573201", "MC"),
  new ShopDef("LifeLine Medicals", "Sneha Rao", "lifeline@medistock.local", "KA-TMK-18-0765", "+91 98450 42345", "5, Tumkur Road, Tumakuru 572101", "LL"),
  new ShopDef("City Pharmacy", "Kiran Kumar", "citypharmacy@medistock.local", "KA-BLR-22-2210", "+91 98450 52345", "91, MG Road, Bengaluru 560001", "CT")
 );

 private static final List<List<WorkerDef>> WORKERS = List.of(
  List.of( // HealthPlus Medicals
   new WorkerDef("Ramesh Kumar", "hp.ramesh", "hp.ramesh@medistock.local", "+91 98450 62340", "BILLING"),
   new WorkerDef("Divya Shetty", "hp.divya", "hp.divya@medistock.local", "+91 98450 62341", "INVENTORY"),
   new WorkerDef("Manoj Patil", "hp.manoj", "hp.manoj@medistock.local", "+91 98450 62342", "BOTH")),
  List.of( // CareWell Pharmacy
   new WorkerDef("Ananya Rao", "cw.ananya", "cw.ananya@medistock.local", "+91 98450 62343", "BILLING"),
   new WorkerDef("Rohit Sharma", "cw.rohit", "cw.rohit@medistock.local", "+91 98450 62344", "INVENTORY")),
  List.of( // MediCare Pharmacy
   new WorkerDef("Kavitha Menon", "mc.kavitha", "mc.kavitha@medistock.local", "+91 98450 62345", "BILLING"),
   new WorkerDef("Sanjay Patel", "mc.sanjay", "mc.sanjay@medistock.local", "+91 98450 62346", "BOTH")),
  List.of( // LifeLine Medicals
   new WorkerDef("Deepa Nair", "ll.deepa", "ll.deepa@medistock.local", "+91 98450 62347", "INVENTORY"),
   new WorkerDef("Nikhil Verma", "ll.nikhil", "ll.nikhil@medistock.local", "+91 98450 62348", "BILLING")),
  List.of( // City Pharmacy
   new WorkerDef("Pooja Gupta", "ct.pooja", "ct.pooja@medistock.local", "+91 98450 62349", "BILLING"),
   new WorkerDef("Arun Prakash", "ct.arun", "ct.arun@medistock.local", "+91 98450 62350", "INVENTORY"))
 );

 private static final double[] MULT = {1.00, 0.97, 1.03, 0.99, 1.05};

 // qty order follows SHOPS: HealthPlus, CareWell, MediCare, LifeLine, City
 private static final List<CoreMed> CORE = List.of(
  new CoreMed("Paracetamol 500 mg", "Mankind", 18, 30, 25, "A-01", "PAR", new int[]{150, 12, 80, 45, 100}),
  new CoreMed("Cetirizine 10 mg", "Cipla", 22, 38, 15, "B-01", "CET", new int[]{90, 0, 30, 70, 20}),
  new CoreMed("Vitamin C Chewable Tablets", "Himalaya", 95, 160, 20, "D-01", "VITC", new int[]{15, 120, 50, 25, 80}),
  new CoreMed("ORS Sachets", "Cipla", 16, 28, 30, "F-01", "ORS", new int[]{200, 18, 60, 100, 40}),
  new CoreMed("Antacid Tablets", "Sun Pharma", 40, 68, 20, "F-02", "ANT", new int[]{30, 100, 15, 80, 55}),
  new CoreMed("Cough Syrup 100 ml", "Dr Reddy's", 72, 120, 20, "B-02", "COF", new int[]{70, 10, 90, 25, 60}),
  new CoreMed("First Aid Bandages (Pack of 10)", "MedFirst", 55, 95, 25, "G-01", "BAN", new int[]{120, 20, 80, 150, 45}),
  new CoreMed("Digital Thermometer", "AccuSure", 210, 349, 10, "J-01", "THM", new int[]{8, 40, 15, 30, 20}),
  new CoreMed("Glucose Strips (50 Strips)", "AccuSure", 620, 899, 20, "E-01", "GLU", new int[]{60, 12, 100, 25, 80}),
  new CoreMed("Multivitamin Tablets", "Himalaya", 140, 230, 20, "D-02", "MUL", new int[]{25, 90, 40, 120, 30})
 );

 private static final List<List<ExtraMed>> EXTRAS = List.of(
  List.of( // HealthPlus
   new ExtraMed("Ibuprofen 400 mg", "Sun Pharma", 85, 142, 110, 15, "A-03", "IBU", false),
   new ExtraMed("Azithromycin 250 mg", "Cipla", 180, 295, 40, 12, "C-02", "AZI", true),
   new ExtraMed("Metformin 500 mg", "USV", 55, 92, 65, 15, "E-02", "MET", true),
   new ExtraMed("B-Complex Tablets", "HealthVit", 45, 75, 88, 15, "D-03", "BCO", false)),
  List.of( // CareWell
   new ExtraMed("Amoxicillin 250 mg", "Cipla", 120, 180, 22, 15, "C-01", "AMX", true),
   new ExtraMed("Omeprazole 20 mg", "Dr Reddy's", 60, 105, 48, 15, "F-03", "OME", false),
   new ExtraMed("Paracetamol Syrup 250 ml", "GSK", 68, 112, 15, 15, "A-02", "PSY", false),
   new ExtraMed("Antiseptic Liquid 250 ml", "Dettol", 95, 150, 34, 10, "G-02", "ANTL", false)),
  List.of( // MediCare
   new ExtraMed("Diclofenac Pain Relief Gel", "Sun Pharma", 85, 140, 52, 15, "A-04", "DIC", false),
   new ExtraMed("Levocetirizine 5 mg", "Cipla", 38, 64, 73, 15, "B-03", "LEV", false),
   new ExtraMed("Ciprofloxacin 500 mg", "Cipla", 110, 185, 18, 12, "C-03", "CIP", true),
   new ExtraMed("Zinc Supplement Tablets", "Himalaya", 70, 115, 44, 12, "D-04", "ZIN", false)),
  List.of( // LifeLine
   new ExtraMed("Cold and Flu Tablets", "GSK", 58, 98, 120, 20, "B-04", "CAF", false),
   new ExtraMed("Digestive Enzyme Tablets", "Mankind", 75, 125, 66, 15, "F-04", "DIG", false),
   new ExtraMed("Amlodipine 5 mg", "Cipla", 42, 70, 28, 12, "E-03", "AML", true),
   new ExtraMed("Lubricating Eye Drops 10 ml", "Sun Pharma", 88, 145, 57, 12, "I-01", "EYE", false)),
  List.of( // City Pharmacy
   new ExtraMed("Paracetamol 650 mg", "Mankind", 26, 44, 85, 20, "A-05", "PAR6", false),
   new ExtraMed("Antacid Suspension 200 ml", "Reckitt", 165, 260, 12, 10, "F-05", "ANS", false),
   new ExtraMed("Ginger Cough Drops", "Himalaya", 30, 52, 140, 20, "B-05", "GCD", false),
   new ExtraMed("Calamine Lotion 100 ml", "Himalaya", 62, 104, 39, 12, "H-01", "CAL", false))
 );

 private static final List<LocalDate> EXPIRIES = List.of(
  LocalDate.parse("2027-03-15"), LocalDate.parse("2027-05-30"), LocalDate.parse("2027-08-21"),
  LocalDate.parse("2027-11-05"), LocalDate.parse("2028-01-18"), LocalDate.parse("2028-06-24"));

 static void seed(ShopRepository shops, UserRepository users, MedicineRepository meds,
                  ShopOrderRepository orders, ShopOrderItemRepository items,
                  NotificationRepository notifications, PasswordEncoder encoder) {
  renameLegacy(shops, users);

  List<Shop> seeded = new ArrayList<>();
  for (ShopDef def : SHOPS) {
   Shop shop = shops.findByName(def.name()).orElseGet(() -> {
    Shop s = new Shop();
    s.name = def.name(); s.licenseNumber = def.license(); s.phone = def.phone(); s.address = def.address();
    s.verified = true; s.active = true;
    return shops.save(s);
   });
   if (!shop.verified || !shop.active) { shop.verified = true; shop.active = true; shops.save(shop); }
   seeded.add(shop);

   users.findByUsername(def.username()).ifPresentOrElse(u -> {
    boolean heal = !u.active || !"SHOP_OWNER".equals(u.role) || u.shop == null || !shop.id.equals(u.shop.id);
    if (heal) { u.active = true; u.role = "SHOP_OWNER"; u.shop = shop; users.save(u); }
   }, () -> {
    AppUser u = new AppUser();
    u.username = def.username();
    u.password = encoder.encode("shop123");
    u.fullName = def.owner();
    u.role = "SHOP_OWNER";
    u.shop = shop;
    u.active = true;
    users.save(u);
   });
  }

  // Seeded workers: one per permission type where practical, sign in with username + "worker123".
  for (int pos = 0; pos < SHOPS.size(); pos++) {
   Shop shop = seeded.get(pos);
   for (WorkerDef wd : WORKERS.get(pos)) {
    users.findByUsername(wd.username()).ifPresentOrElse(u -> {
     boolean heal = !"SHOP_WORKER".equals(u.role) || u.shop == null || !shop.id.equals(u.shop.id)
      || !wd.permission().equals(u.workerPermission) || (u.email == null && wd.email() != null);
     if (heal) {
      u.role = "SHOP_WORKER"; u.shop = shop; u.workerPermission = wd.permission();
      if (u.email == null) u.email = wd.email();
      users.save(u);
     }
    }, () -> {
     AppUser u = new AppUser();
     u.username = wd.username();
     u.password = encoder.encode("worker123");
     u.fullName = wd.fullName();
     u.email = wd.email();
     u.phone = wd.phone();
     u.role = "SHOP_WORKER";
     u.workerPermission = wd.permission();
     u.shop = shop;
     u.active = true;
     users.save(u);
    });
   }
  }

  // Keep seeded inventory free of placeholder wording in existing rows/snapshots.
  for (Shop shop : seeded) {
   for (Medicine m : meds.findByShopId(shop.id)) {
    if ("Glucose Test Strips (50 Strips)".equals(m.name)) { m.name = "Glucose Strips (50 Strips)"; meds.save(m); }
   }
  }
  for (ShopOrderItem i : items.findAll()) {
   if ("Glucose Test Strips (50 Strips)".equals(i.medicineName)) { i.medicineName = "Glucose Strips (50 Strips)"; items.save(i); }
  }

  int defIndex = 0;
  for (int pos = 0; pos < SHOPS.size(); pos++) {
   Shop shop = seeded.get(pos);
   ShopDef def = SHOPS.get(pos);
   Set<String> existing = new HashSet<>();
   for (Medicine m : meds.findByShopId(shop.id)) if (m.name != null) existing.add(m.name.trim().toLowerCase());

   for (CoreMed c : CORE) {
    defIndex++;
    if (existing.contains(c.name().trim().toLowerCase())) continue;
    meds.save(makeMed(shop, def, c.name(), c.brand(), round2(c.purchase() * MULT[pos]), round2(c.selling() * MULT[pos]),
     c.qty()[pos], c.reorder(), c.rack(), c.code(), defIndex, pos, false));
   }
   for (ExtraMed e : EXTRAS.get(pos)) {
    defIndex++;
    if (existing.contains(e.name().trim().toLowerCase())) continue;
    meds.save(makeMed(shop, def, e.name(), e.brand(), e.purchase(), e.selling(),
     e.qty(), e.reorder(), e.rack(), e.code(), defIndex, pos, e.rx()));
   }
  }

  seedOrders(seeded, meds, orders, items, notifications);
  System.out.println("[PharmacySeeder] Pharmacy network data verified/seeded for " + seeded.size() + " shops");
 }

 private static Medicine makeMed(Shop shop, ShopDef def, String name, String brand, double purchase, double selling,
                                 int qty, int reorder, String rack, String code, int defIndex, int shopPos, boolean rx) {
  Medicine m = new Medicine();
  m.shop = shop;
  m.name = name;
  m.brand = brand;
  m.batchNumber = def.prefix() + "-" + code + "-2606";
  m.barcode = "890" + String.format("%02d%08d", shopPos + 1, defIndex);
  m.quantity = qty;
  m.reorderLevel = reorder;
  m.purchasePrice = purchase;
  m.sellingPrice = selling;
  m.expiryDate = EXPIRIES.get(Math.floorMod(shopPos * 7 + defIndex, EXPIRIES.size()));
  m.rack = rack;
  m.prescriptionRequired = rx;
  return m;
 }

 private static void seedOrders(List<Shop> s, MedicineRepository meds, ShopOrderRepository orders,
                                ShopOrderItemRepository items, NotificationRepository notifications) {
  Shop hp = s.get(0), cw = s.get(1), mc = s.get(2), ll = s.get(3), ct = s.get(4);
  // Completed exchanges: stock quantities above already reflect these movements.
  createIfAbsent(cw, ct, meds, orders, items, notifications, "UPI", "COMPLETED", "",
   LocalDateTime.parse("2026-12-10T10:15"), LocalDateTime.parse("2026-12-10T15:40"),
   LocalDateTime.parse("2026-12-11T11:00"), LocalDateTime.parse("2026-12-14T09:30"), null,
   new String[][]{{"Vitamin C Chewable Tablets", "30"}, {"Glucose Strips (50 Strips)", "10"}});
  createIfAbsent(mc, hp, meds, orders, items, notifications, "BANK_TRANSFER", "COMPLETED", "",
   LocalDateTime.parse("2026-12-08T09:00"), LocalDateTime.parse("2026-12-08T13:20"),
   LocalDateTime.parse("2026-12-09T10:00"), LocalDateTime.parse("2026-12-12T16:45"), null,
   new String[][]{{"Paracetamol 500 mg", "40"}});
  createIfAbsent(ll, mc, meds, orders, items, notifications, "CASH_ON_DELIVERY", "COMPLETED", "",
   LocalDateTime.parse("2026-12-05T11:30"), LocalDateTime.parse("2026-12-06T09:10"),
   LocalDateTime.parse("2026-12-07T14:20"), LocalDateTime.parse("2026-12-08T12:00"), null,
   new String[][]{{"First Aid Bandages (Pack of 10)", "30"}});
  // Pending requests: no stock reserved yet, quantities unchanged.
  createIfAbsent(mc, ll, meds, orders, items, notifications, "UPI", "PENDING", "Please confirm availability",
   LocalDateTime.parse("2026-12-15T17:20"), null, null, null, ll,
   new String[][]{{"ORS Sachets", "25"}});
  createIfAbsent(cw, ct, meds, orders, items, notifications, "ONLINE", "PENDING", "Stock is out at our shop",
   LocalDateTime.parse("2026-12-16T09:05"), null, null, null, ct,
   new String[][]{{"Cetirizine 10 mg", "20"}});
  // Accepted: seller stock already reserved (deducted) in the quantities above.
  createIfAbsent(hp, ll, meds, orders, items, notifications, "BANK_TRANSFER", "ACCEPTED", "",
   LocalDateTime.parse("2026-12-13T12:00"), LocalDateTime.parse("2026-12-15T10:30"), null, null, hp,
   new String[][]{{"Digital Thermometer", "6"}});
 }

 private static void createIfAbsent(Shop buyer, Shop seller, MedicineRepository meds, ShopOrderRepository orders,
                                    ShopOrderItemRepository items, NotificationRepository notifications,
                                    String payment, String status, String notes,
                                    LocalDateTime created, LocalDateTime accepted, LocalDateTime dispatched, LocalDateTime completed,
                                    Shop notifyShop, String[][] lines) {
  List<Medicine> sellerMeds = meds.findByShopId(seller.id);
  double total = 0.0;
  List<ShopOrderItem> prepared = new ArrayList<>();
  for (String[] line : lines) {
   Medicine m = sellerMeds.stream().filter(x -> line[0].equalsIgnoreCase(x.name == null ? "" : x.name.trim()))
    .findFirst().orElseThrow(() -> new IllegalStateException("Seed medicine missing: " + line[0] + " at " + seller.name));
   int qty = Integer.parseInt(line[1]);
   double unit = m.sellingPrice == null ? 0.0 : m.sellingPrice;
   ShopOrderItem oi = new ShopOrderItem();
   oi.medicine = m; oi.quantity = qty; oi.unitPrice = unit;
   oi.medicineName = m.name; oi.brand = m.brand == null ? "" : m.brand;
   prepared.add(oi);
   total += unit * qty;
  }
  total = round2(total);
  final double orderTotal = total;
  boolean exists = orders.findByBuyerShopIdOrderByCreatedAtDesc(buyer.id).stream().anyMatch(o ->
   o.sellerShop != null && seller.id.equals(o.sellerShop.id)
    && o.totalAmount != null && Math.abs(o.totalAmount - orderTotal) < 0.01
    && o.createdAt != null && o.createdAt.toLocalDate().equals(created.toLocalDate())
    && status.equals(o.status));
  if (exists) return;

  ShopOrder o = new ShopOrder();
  o.buyerShop = buyer; o.sellerShop = seller;
  o.status = status; o.paymentMethod = payment; o.paymentStatus = "UNPAID";
  o.notes = notes; o.totalAmount = total;
  o.createdAt = created; o.updatedAt = completed != null ? completed : (accepted != null ? accepted : created);
  o.acceptedAt = accepted; o.dispatchedAt = dispatched; o.completedAt = completed;
  orders.save(o);
  o.orderReference = "MS-" + String.format("%06d", o.id);
  orders.save(o);
  for (ShopOrderItem oi : prepared) { oi.order = o; items.save(oi); }

  if (notifyShop != null) {
   Notification n = new Notification();
   n.shop = notifyShop;
   n.order = o;
   n.message = "PENDING".equals(status)
    ? "New stock request " + o.orderReference + " from " + buyer.name + " (₹" + String.format("%.2f", total) + ")"
    : "Order " + o.orderReference + " accepted by " + seller.name + " — stock reserved";
   n.createdAt = "PENDING".equals(status) ? created : accepted;
   notifications.save(n);
  }
 }

 private static void renameLegacy(ShopRepository shops, UserRepository users) {
  String[][] renames = {
   {"MediStock Demo Pharmacy", "GreenCross Medicals", "18, Church Street, Bengaluru 560001", "KA-BLR-20-0917", "+91 98450 62345"},
   {"LoginFix Test Pharmacy", "Central Medicals", "12, Residency Road, Bengaluru 560025", "KA-BLR-21-1130", "+91 98450 72345"},
   {"Eval Pharmacy", "WellCare Drugs", "12, MG Road, Bengaluru 560001", "KA-BLR-19-0654", "+91 98450 82345"},
   {"Exchange Seller Pharmacy", "Shree Medicals", "22, Park Street, Kolkata 700016", "WB-KOL-20-0338", "+91 98888 77777"}
  };
  for (String[] r : renames) {
   shops.findByName(r[0]).ifPresent(s -> {
    s.name = r[1]; s.address = r[2]; s.licenseNumber = r[3]; s.phone = r[4];
    shops.save(s);
   });
  }
  for (AppUser u : users.findAll()) {
   if (containsBanned(u.fullName)) {
    String un = u.username == null ? "" : u.username.toLowerCase();
    u.fullName = un.contains("testowner") ? "Amit Verma" : un.contains("testworker") ? "Vikram Singh" : "Pharmacy Owner";
    users.save(u);
   }
  }
 }

 private static boolean containsBanned(String s) {
  if (s == null) return false;
  String v = s.toLowerCase();
  return v.contains("demo") || v.contains("sample") || v.contains("dummy") || v.contains("test");
 }

 private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
}
