package com.medistock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import java.util.*;
interface ShopRepository extends JpaRepository<Shop,Long> {
 List<Shop> findByVerifiedTrueAndActiveTrue();
 Optional<Shop> findByName(String name);
}
interface UserRepository extends JpaRepository<AppUser,Long> {
 Optional<AppUser> findByUsername(String username);
 Optional<AppUser> findByEmail(String email);
 List<AppUser> findByShopIdAndRoleAndActiveTrue(Long shopId, String role);
 List<AppUser> findByShopIdAndRole(Long shopId, String role);
}
interface MedicineRepository extends JpaRepository<Medicine,Long> {
 List<Medicine> findByShopId(Long shopId);
 List<Medicine> findByNameContainingIgnoreCaseAndShopVerifiedTrueAndShopActiveTrue(String name);
 Optional<Medicine> findByIdAndShopId(Long id, Long shopId);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 Optional<Medicine> findById(Long id);
 @Query("select m from Medicine m where m.shop.verified=true and m.shop.active=true and m.quantity>0 and m.shop.id<>:excludeShopId "
  + "and (lower(m.name) like lower(concat('%',:q,'%')) or lower(coalesce(m.brand,'')) like lower(concat('%',:q,'%')) "
  + "or lower(coalesce(m.barcode,'')) like lower(concat('%',:q,'%')) or lower(coalesce(m.batchNumber,'')) like lower(concat('%',:q,'%'))) "
  + "and (:location='' or lower(coalesce(m.shop.address,'')) like lower(concat('%',:location,'%'))) "
  + "and (:maxPrice is null or m.sellingPrice<=:maxPrice) order by m.sellingPrice asc")
 List<Medicine> searchNetwork(@Param("q") String q,@Param("location") String location,@Param("maxPrice") Double maxPrice,@Param("excludeShopId") Long excludeShopId,Pageable pageable);
}
interface ShopOrderRepository extends JpaRepository<ShopOrder,Long> {
 List<ShopOrder> findByBuyerShopIdOrSellerShopIdOrderByCreatedAtDesc(Long buyer, Long seller);
 List<ShopOrder> findByBuyerShopIdOrderByCreatedAtDesc(Long buyer);
 List<ShopOrder> findBySellerShopIdOrderByCreatedAtDesc(Long seller);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("select o from ShopOrder o where o.id=:id")
 Optional<ShopOrder> findByIdForUpdate(@Param("id") Long id);
}
interface ShopOrderItemRepository extends JpaRepository<ShopOrderItem,Long> { List<ShopOrderItem> findByOrderId(Long orderId); }
interface NotificationRepository extends JpaRepository<Notification,Long> {
 List<Notification> findByShopIdOrderByCreatedAtDesc(Long shopId);
 long countByShopIdAndSeenFalse(Long shopId);
}

interface SalesInvoiceRepository extends JpaRepository<SalesInvoice,Long> {
 List<SalesInvoice> findByShopIdOrderByCreatedAtDesc(Long shopId);
 List<SalesInvoice> findByShopIdAndBilledByIdOrderByCreatedAtDesc(Long shopId, Long billedById);
}

interface SalesInvoiceItemRepository extends JpaRepository<SalesInvoiceItem,Long> {
 List<SalesInvoiceItem> findByInvoiceId(Long invoiceId);
}

interface PaymentRecordRepository extends JpaRepository<PaymentRecord,Long> {
 Optional<PaymentRecord> findByOrderId(Long orderId);
 List<PaymentRecord> findByOrderIdOrderByCreatedAtDesc(Long orderId);
}

interface AttendanceRepository extends JpaRepository<Attendance,Long> {
 List<Attendance> findByUserIdOrderByLoginAtDesc(Long userId);
 List<Attendance> findByUserIdAndStatus(Long userId, String status);
 List<Attendance> findByShopIdOrderByLoginAtDesc(Long shopId);
 List<Attendance> findByUserIdAndLoginAtBetweenOrderByLoginAtDesc(Long userId, java.time.LocalDateTime from, java.time.LocalDateTime to);
 List<Attendance> findByShopIdAndLoginAtBetweenOrderByLoginAtDesc(Long shopId, java.time.LocalDateTime from, java.time.LocalDateTime to);
}

interface WorkerActivityRepository extends JpaRepository<WorkerActivity,Long> {
 List<WorkerActivity> findByShopIdOrderByCreatedAtDesc(Long shopId);
 List<WorkerActivity> findByUserIdOrderByCreatedAtDesc(Long userId);
 List<WorkerActivity> findByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(Long userId, java.time.LocalDateTime from, java.time.LocalDateTime to);
}
