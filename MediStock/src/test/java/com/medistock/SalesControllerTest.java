package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SalesControllerTest {
 private SalesInvoiceRepository invoices;
 private SalesInvoiceItemRepository invoiceItems;
 private MedicineRepository medicines;
 private UserRepository users;
 private SalesController controller;
 private Shop shop;

 @BeforeEach
 void setUp(){
  invoices=mock(SalesInvoiceRepository.class);
  invoiceItems=mock(SalesInvoiceItemRepository.class);
  medicines=mock(MedicineRepository.class);
   users=mock(UserRepository.class);
   controller=new SalesController(invoices,invoiceItems,medicines,users,mock(ShopOrderRepository.class),mock(WorkerActivityRepository.class));
  shop=new Shop(); shop.id=10L; shop.name="Central Pharmacy";
 }
 private HttpSession session(AppUser user){
  HttpSession session=mock(HttpSession.class);
  when(session.getAttribute("user")).thenReturn(user);
  return session;
 }
 private AppUser user(String role,String name,Long id){
  AppUser u=new AppUser(); u.id=id; u.username=name; u.fullName=name; u.role=role; u.shop=shop; u.active=true;
  return u;
 }
 private Medicine medicine(Long id,String name,int stock,double purchase,double selling){
  Medicine m=new Medicine(); m.id=id; m.shop=shop; m.name=name; m.brand="Generic"; m.quantity=stock;
  m.purchasePrice=purchase; m.sellingPrice=selling; m.reorderLevel=5;
  return m;
 }

 @Test
 void createsMultiItemInvoiceAndDecrementsStock(){
  AppUser owner=user("SHOP_OWNER","Owner",1L);
  Medicine paracetamol=medicine(100L,"Paracetamol",20,8.0,12.0);
  Medicine syrup=medicine(101L,"Cough Syrup",10,40.0,55.0);
  when(medicines.findById(100L)).thenReturn(Optional.of(paracetamol));
  when(medicines.findById(101L)).thenReturn(Optional.of(syrup));
  doAnswer(i->i.getArgument(0)).when(invoices).save(any(SalesInvoice.class));

  Map<String,Object> result=controller.create(Map.of(
   "customerName","Rahul",
   "items",List.of(Map.of("medicineId",100,"quantity",3),Map.of("medicineId",101,"quantity",2))),
   session(owner));

  assertEquals(17,paracetamol.quantity);
  assertEquals(8,syrup.quantity);
  assertEquals(146.0,(Double)result.get("totalAmount"),0.001);
  assertEquals(42.0,(Double)result.get("grossProfit"),0.001);
  verify(medicines,atLeast(2)).save(any(Medicine.class));
  verify(invoices).save(any(SalesInvoice.class));
 }

 @Test
 void rejectsEmptyCustomerEmptyCartAndNonPositiveQuantity(){
  AppUser owner=user("SHOP_OWNER","Owner",1L);
  assertThrows(ResponseStatusException.class,()->controller.create(Map.of("customerName"," ","items",List.of(Map.of("medicineId",1,"quantity",1))),session(owner)));
  assertThrows(ResponseStatusException.class,()->controller.create(Map.of("customerName","A","items",List.of()),session(owner)));
  assertThrows(ResponseStatusException.class,()->controller.create(Map.of("customerName","A","items",List.of(Map.of("medicineId",1,"quantity",0))),session(owner)));
 }

 @Test
 void rejectsOutOfShopMedicineAndOverselling(){
  AppUser worker=user("SHOP_WORKER","Worker",2L);
  Medicine local=medicine(100L,"Local",1,5.0,10.0);
  when(medicines.findById(100L)).thenReturn(Optional.of(local));
  assertThrows(ResponseStatusException.class,()->controller.create(Map.of("customerName","A","items",List.of(Map.of("medicineId",100,"quantity",2))),session(worker)));

  Shop other=new Shop(); other.id=20L;
  Medicine foreign=medicine(200L,"Foreign",10,5.0,10.0); foreign.shop=other;
  when(medicines.findById(200L)).thenReturn(Optional.of(foreign));
  assertThrows(ResponseStatusException.class,()->controller.create(Map.of("customerName","A","items",List.of(Map.of("medicineId",200,"quantity",1))),session(worker)));
  verify(invoices,never()).save(any(SalesInvoice.class));
 }

 @Test
 void workerHistoryIsScopedAndOwnerHistoryIncludesWorkerSales(){
  AppUser owner=user("SHOP_OWNER","Owner",1L);
  AppUser worker=user("SHOP_WORKER","Worker",2L);
  SalesInvoice workerInvoice=new SalesInvoice(); workerInvoice.id=7L; workerInvoice.shop=shop; workerInvoice.billedBy=worker;
  workerInvoice.customerName="Worker Customer"; workerInvoice.totalAmount=20.0; workerInvoice.grossProfit=5.0;
  SalesInvoice ownerInvoice=new SalesInvoice(); ownerInvoice.id=8L; ownerInvoice.shop=shop; ownerInvoice.billedBy=owner;
  ownerInvoice.customerName="Owner Customer"; ownerInvoice.totalAmount=30.0; ownerInvoice.grossProfit=8.0;

  when(invoices.findByShopIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(ownerInvoice,workerInvoice));
  when(invoices.findByShopIdAndBilledByIdOrderByCreatedAtDesc(10L,2L)).thenReturn(List.of(workerInvoice));
  when(invoiceItems.findByInvoiceId(anyLong())).thenReturn(List.of());

  assertEquals(1,controller.history(session(worker)).size());
  assertEquals(2,controller.history(session(owner)).size());
  assertEquals("SHOP_OWNER",controller.history(session(owner)).get(0).get("billedByRole"));
 }

 @Test
 void ownerDashboardIncludesWorkerAggregateAndAllMetrics(){
  AppUser owner=user("SHOP_OWNER","Owner",1L);
  AppUser worker=user("SHOP_WORKER","Worker",2L);
  SalesInvoice sale=new SalesInvoice(); sale.id=7L; sale.shop=shop; sale.billedBy=worker;
  sale.totalAmount=55.0; sale.grossProfit=15.0;
  SalesInvoice ownerSale=new SalesInvoice(); ownerSale.id=8L; ownerSale.shop=shop; ownerSale.billedBy=owner;
  ownerSale.totalAmount=30.0; ownerSale.grossProfit=8.0;
  when(invoices.findByShopIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(sale,ownerSale));
  SalesInvoiceItem line=new SalesInvoiceItem(); line.quantity=2;
  when(invoiceItems.findByInvoiceId(7L)).thenReturn(List.of(line));
  when(invoiceItems.findByInvoiceId(8L)).thenReturn(List.of(line));
  when(medicines.findByShopId(10L)).thenReturn(List.of(medicine(100L,"One",8,5.0,10.0),medicine(101L,"Two",3,5.0,10.0)));
  when(users.findByShopIdAndRoleAndActiveTrue(10L,"SHOP_WORKER")).thenReturn(List.of(worker));

  Map<String,Object> dashboard=controller.dashboard(session(owner));
  assertEquals(85.0,(Double)dashboard.get("revenue"),0.001);
  assertEquals(23.0,(Double)dashboard.get("grossProfit"),0.001);
  assertEquals(11,dashboard.get("stockUnits"));
  assertEquals(1,dashboard.get("workersCount"));
  List<?> workerActivity=(List<?>)dashboard.get("workerActivity");
  assertEquals(1,workerActivity.size());
  Map<?,?> row=(Map<?,?>)workerActivity.get(0);
  assertEquals(2,row.get("units"));
  assertEquals("Worker",row.get("name"));
  assertEquals(1,row.get("bills"));
  assertEquals(55.0,(Double)row.get("revenue"),0.001);
 }
}
