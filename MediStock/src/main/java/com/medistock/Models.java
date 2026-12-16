package com.medistock;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.LocalDate;

@Entity @Table(name="shops")
class Shop {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 String name; String licenseNumber; String address; String phone; String upiQr; String upiId; String bankDetails;
  boolean verified=false; boolean active=true;
}
@Entity @Table(name="users")
class AppUser {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(unique=true, nullable=false) String username;
 @Column(nullable=false) String password;
 String fullName; String role;
 @Column(unique=true) String email;
 String phone;
 String workerPermission;
 @ManyToOne Shop shop;
 boolean active=true;
 LocalDateTime createdAt=LocalDateTime.now();
 LocalDateTime lastLoginAt;
 LocalDateTime lastLogoutAt;
}
@Entity @Table(name="medicines")
class Medicine {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) Shop shop;
 String name; String brand; String batchNumber; String barcode;
 Integer quantity; Integer reorderLevel; Double purchasePrice; Double sellingPrice;
 LocalDate expiryDate; String rack;
 Boolean prescriptionRequired=false;
}
@Entity @Table(name="shop_orders")
class ShopOrder {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(unique=true) String orderReference;
 @ManyToOne Shop buyerShop; @ManyToOne Shop sellerShop;
 String status="PENDING"; String paymentMethod="UPI"; String paymentStatus="UNPAID";
 Double totalAmount=0.0; String notes;
 LocalDateTime createdAt=LocalDateTime.now();
 LocalDateTime updatedAt=LocalDateTime.now();
 LocalDateTime acceptedAt; LocalDateTime dispatchedAt; LocalDateTime completedAt; LocalDateTime cancelledAt;
}
@Entity @Table(name="payment_records")
class PaymentRecord {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) ShopOrder order;
 String paymentMethod; // UPI, BANK_TRANSFER, CASH_ON_DELIVERY
 String paymentStatus; // PENDING, SUBMITTED, VERIFIED, REJECTED, COD_PENDING, COD_COLLECTED
 String transactionReference; // UTR or reference entered by buyer
 String sellerUpiId; // snapshot of seller's UPI ID at time of order
 String sellerQrCode; // snapshot of seller's QR at time of order
 String bankDetails; // seller's bank details
 Double amount; // payable amount
 Long verifiedBy; // user id who verified/rejected
 LocalDateTime verifiedAt;
 String rejectedReason;
 @Column(nullable=false) LocalDateTime createdAt=LocalDateTime.now();
 LocalDateTime updatedAt=LocalDateTime.now();
}
@Entity @Table(name="shop_order_items")
class ShopOrderItem {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne ShopOrder order;
 @ManyToOne Medicine medicine;
 Integer quantity; Double unitPrice;
 String medicineName=""; String brand="";
}

@Entity @Table(name="notifications")
class Notification {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne Shop shop;
 @ManyToOne ShopOrder order;
 String message;
 @Column(nullable=false) boolean seen=false;
 LocalDateTime createdAt=LocalDateTime.now();
}

@Entity @Table(name="worker_attendance")
class Attendance {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne AppUser user;
 @ManyToOne Shop shop;
 @Column(nullable=false) LocalDateTime loginAt=LocalDateTime.now();
 LocalDateTime logoutAt;
 LocalDateTime lastSeenAt;
 String status="OPEN";
 String sessionId;
}

@Entity @Table(name="worker_activity")
class WorkerActivity {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne AppUser user;
 @ManyToOne Shop shop;
 String action;
 String detail;
 @Column(nullable=false) LocalDateTime createdAt=LocalDateTime.now();
}

@Entity @Table(name="sales_invoices")
class SalesInvoice {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) Shop shop;
 @ManyToOne(optional=false) AppUser billedBy;
 @Column(nullable=false) String customerName;
 @Column(nullable=false) Double totalAmount=0.0;
 @Column(nullable=false) Double grossProfit=0.0;
 String paymentMethod="UPI";
 @Column(nullable=false) LocalDateTime createdAt=LocalDateTime.now();
 @OneToMany(mappedBy="invoice", cascade=CascadeType.ALL, orphanRemoval=true)
 java.util.List<SalesInvoiceItem> items=new java.util.ArrayList<>();
}

@Entity @Table(name="sales_invoice_items")
class SalesInvoiceItem {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) SalesInvoice invoice;
 Long medicineId;
 @Column(nullable=false) String medicineName="";
 @Column(nullable=false) String brand="";
 @Column(nullable=false) Integer quantity=0;
 @Column(nullable=false) Double purchasePriceSnapshot=0.0;
 @Column(nullable=false) Double sellingPriceSnapshot=0.0;
 @Column(nullable=false) Double lineTotal=0.0;
 @Column(nullable=false) Double lineProfit=0.0;
}
