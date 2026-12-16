package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkerManagementTest {
 private UserRepository users;
 private AttendanceRepository attendance;
 private WorkerActivityRepository activityLogs;
 private MedicineRepository medicines;
 private PasswordEncoder encoder;
 private WorkerController workers;
 private Shop shop1;
 private Shop shop2;

 @BeforeEach
 void setUp(){
  users=mock(UserRepository.class);
  attendance=mock(AttendanceRepository.class);
  activityLogs=mock(WorkerActivityRepository.class);
  medicines=mock(MedicineRepository.class);
  encoder=new BCryptPasswordEncoder();
  workers=new WorkerController(users,attendance,activityLogs,encoder);
  shop1=new Shop(); shop1.id=1L; shop1.name="HealthPlus Medicals"; shop1.verified=true;
  shop2=new Shop(); shop2.id=2L; shop2.name="CareWell Pharmacy"; shop2.verified=true;
 }

 private HttpSession session(AppUser user){
  HttpSession s=mock(HttpSession.class);
  when(s.getAttribute("user")).thenReturn(user);
  return s;
 }
 private AppUser user(String role,String permission,Shop shop,Long id){
  AppUser u=new AppUser(); u.id=id; u.username="user"+id; u.fullName="User "+id; u.role=role; u.shop=shop; u.active=true; u.workerPermission=permission; u.password=encoder.encode("password123");
  return u;
 }
 private Map<String,String> newWorkerBody(){
  Map<String,String> b=new LinkedHashMap<>();
  b.put("fullName","New Worker"); b.put("username","new.worker"); b.put("email","new.worker@medistock.local");
  b.put("password","worker123"); b.put("confirmPassword","worker123"); b.put("phone","+91 9000000000"); b.put("permission","BILLING");
  return b;
 }

 @Test
 void ownerCreatesWorkerWithHashedPasswordShopAndPermission(){
  AppUser owner=user("SHOP_OWNER",null,shop1,10L);
  when(users.findByUsername("new.worker")).thenReturn(Optional.empty());
  when(users.findByEmail("new.worker@medistock.local")).thenReturn(Optional.empty());
  when(attendance.findByUserIdOrderByLoginAtDesc(anyLong())).thenReturn(List.of());
  ArgumentCaptor<AppUser> saved=ArgumentCaptor.forClass(AppUser.class);
  when(users.save(any(AppUser.class))).thenAnswer(i->i.getArgument(0));

  Map<String,Object> result=workers.create(newWorkerBody(),session(owner));

  verify(users).save(saved.capture());
  AppUser w=saved.getValue();
  assertEquals("SHOP_WORKER",w.role);
  assertEquals(1L,w.shop.id);
  assertEquals("BILLING",w.workerPermission);
  assertNotEquals("worker123",w.password);
  assertTrue(encoder.matches("worker123",w.password));
  assertFalse(result.containsKey("password"));
  assertEquals("Billing Staff",result.get("permissionLabel"));
 }

 @Test
 void ownerCreateRejectsDuplicateUsernameEmailAndMismatchedPasswords(){
  AppUser owner=user("SHOP_OWNER",null,shop1,10L);
  when(users.findByUsername("new.worker")).thenReturn(Optional.of(user("SHOP_WORKER","BOTH",shop1,99L)));
  ResponseStatusException ex=assertThrows(ResponseStatusException.class,()->workers.create(newWorkerBody(),session(owner)));
  assertEquals(409,ex.getStatusCode().value());

  when(users.findByUsername("new.worker")).thenReturn(Optional.empty());
  when(users.findByEmail("new.worker@medistock.local")).thenReturn(Optional.of(user("SHOP_OWNER",null,shop2,98L)));
  ex=assertThrows(ResponseStatusException.class,()->workers.create(newWorkerBody(),session(owner)));
  assertEquals(409,ex.getStatusCode().value());

  when(users.findByEmail("new.worker@medistock.local")).thenReturn(Optional.empty());
  Map<String,String> bad=newWorkerBody(); bad.put("confirmPassword","different1");
  ex=assertThrows(ResponseStatusException.class,()->workers.create(bad,session(owner)));
  assertEquals(400,ex.getStatusCode().value());
  verify(users,never()).save(any(AppUser.class));
 }

 @Test
 void ownerCannotManageAnotherShopsWorker(){
  AppUser owner=user("SHOP_OWNER",null,shop1,10L);
  AppUser foreign=user("SHOP_WORKER","BOTH",shop2,77L);
  when(users.findById(77L)).thenReturn(Optional.of(foreign));
  assertEquals(403,assertThrows(ResponseStatusException.class,()->workers.update(77L,Map.of("fullName","X"),session(owner))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->workers.status(77L,Map.of("active",false),session(owner))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->workers.resetPassword(77L,Map.of("password","newpass123"),session(owner))).getStatusCode().value());
 }

 @Test
 void workerCannotListOrCreateWorkers(){
  AppUser worker=user("SHOP_WORKER","BOTH",shop1,20L);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->workers.list(session(worker))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->workers.create(newWorkerBody(),session(worker))).getStatusCode().value());
 }

 @Test
 void billingOnlyWorkerCannotAddEditOrDeleteMedicine(){
  MedicineController controller=new MedicineController(medicines,mock(ShopRepository.class),activityLogs);
  AppUser billing=user("SHOP_WORKER","BILLING",shop1,21L);
  Map<String,Object> body=Map.of("name","Paracetamol","quantity",5);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.add(body,session(billing))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.update(5L,body,session(billing))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.delete(5L,session(billing))).getStatusCode().value());
  verify(medicines,never()).save(any(Medicine.class));
  // inventory views remain readable for billing staff
  when(medicines.findByShopId(1L)).thenReturn(List.of());
  assertEquals(0,controller.mine(session(billing)).size());
 }

 @Test
 void inventoryOnlyWorkerCannotBillOrViewSalesHistory(){
  SalesInvoiceRepository invoices=mock(SalesInvoiceRepository.class);
  SalesController controller=new SalesController(invoices,mock(SalesInvoiceItemRepository.class),medicines,users,mock(ShopOrderRepository.class),activityLogs);
  AppUser inventory=user("SHOP_WORKER","INVENTORY",shop1,22L);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.create(Map.of("customerName","A","items",List.of(Map.of("medicineId",1,"quantity",1))),session(inventory))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.history(session(inventory))).getStatusCode().value());
  verify(invoices,never()).save(any(SalesInvoice.class));
 }

 @Test
 void billingWorkerCanCreateInvoice(){
  SalesInvoiceRepository invoices=mock(SalesInvoiceRepository.class);
  SalesController controller=new SalesController(invoices,mock(SalesInvoiceItemRepository.class),medicines,users,mock(ShopOrderRepository.class),activityLogs);
  AppUser billing=user("SHOP_WORKER","BILLING",shop1,23L);
  Medicine m=new Medicine(); m.id=5L; m.shop=shop1; m.name="Paracetamol"; m.quantity=10; m.purchasePrice=8.0; m.sellingPrice=12.0;
  when(medicines.findById(5L)).thenReturn(Optional.of(m));
  when(invoices.save(any(SalesInvoice.class))).thenAnswer(i->i.getArgument(0));
  Map<String,Object> result=controller.create(Map.of("customerName","Customer","items",List.of(Map.of("medicineId",5,"quantity",2))),session(billing));
  assertEquals(24.0,(Double)result.get("totalAmount"),0.001);
  assertEquals(8,m.quantity);
 }

 @Test
 void workerCannotAccessShopNetwork(){
  NetworkController network=new NetworkController(medicines,mock(ShopRepository.class),mock(NotificationRepository.class));
  AppUser worker=user("SHOP_WORKER","BOTH",shop1,24L);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->network.searchMedicines("Paracetamol","",null,session(worker))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->network.networkShops(session(worker))).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->network.notifications(session(worker))).getStatusCode().value());
 }

 @Test
 void loginCreatesOpenAttendanceAndLogoutClosesIt(){
  AuthController auth=new AuthController(users,mock(ShopRepository.class),encoder,attendance,activityLogs);
  AppUser worker=user("SHOP_WORKER","BILLING",shop1,30L);
  when(users.findByUsername("user30")).thenReturn(Optional.of(worker));
  when(users.save(any(AppUser.class))).thenAnswer(i->i.getArgument(0));
  when(attendance.findByUserIdAndStatus(30L,"OPEN")).thenReturn(new ArrayList<>());
  when(attendance.save(any(Attendance.class))).thenAnswer(i->{ Attendance a=i.getArgument(0); if(a.id==null)a.id=42L; return a; });

  HttpSession s=mock(HttpSession.class);
  when(s.getId()).thenReturn("session-1");
  Map<String,Object> login=auth.login(Map.of("username","user30","password","password123"),s);
  assertEquals("SHOP_WORKER",login.get("role"));
  assertEquals("BILLING",login.get("workerPermission"));
  assertFalse(login.containsKey("password"));
  verify(s).setAttribute("attendanceId",42L);

  Attendance open=new Attendance(); open.id=42L; open.user=worker; open.shop=shop1; open.status="OPEN"; open.loginAt=java.time.LocalDateTime.now().minusMinutes(3); open.lastSeenAt=open.loginAt;
  when(s.getAttribute("user")).thenReturn(worker);
  when(s.getAttribute("attendanceId")).thenReturn(42L);
  when(attendance.findById(42L)).thenReturn(Optional.of(open));
  auth.logout(s);
  assertEquals("CLOSED",open.status);
  assertNotNull(open.logoutAt);
 }

 @Test
 void disabledWorkerCannotLogin(){
  AuthController auth=new AuthController(users,mock(ShopRepository.class),encoder,attendance,activityLogs);
  AppUser worker=user("SHOP_WORKER","BOTH",shop1,31L); worker.active=false;
  when(users.findByUsername("user31")).thenReturn(Optional.of(worker));
  HttpSession s=mock(HttpSession.class);
  assertEquals(401,assertThrows(ResponseStatusException.class,()->auth.login(Map.of("username","user31","password","password123"),s)).getStatusCode().value());
 }

 @Test
 void ownerCanDisableAndReenableOwnWorker(){
  AppUser owner=user("SHOP_OWNER",null,shop1,10L);
  AppUser worker=user("SHOP_WORKER","INVENTORY",shop1,40L);
  when(users.findById(40L)).thenReturn(Optional.of(worker));
  when(users.save(any(AppUser.class))).thenAnswer(i->i.getArgument(0));
  when(attendance.findByUserIdAndStatus(40L,"OPEN")).thenReturn(List.of());
  when(attendance.findByUserIdOrderByLoginAtDesc(40L)).thenReturn(List.of());

  Map<String,Object> disabled=workers.status(40L,Map.of("active",false),session(owner));
  assertEquals(false,disabled.get("active"));
  Map<String,Object> enabled=workers.status(40L,Map.of("active",true),session(owner));
  assertEquals(true,enabled.get("active"));
 }

 @Test
 void permissionNormalizationAcceptsLabels(){
  assertEquals("BILLING",WorkerController.normalizePermission("Billing Staff"));
  assertEquals("INVENTORY",WorkerController.normalizePermission("inventory_manager"));
  assertEquals("BOTH",WorkerController.normalizePermission("Billing + Inventory"));
  assertEquals(null,WorkerController.normalizePermission("SUPER"));
 }
}
