package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminControllerTest {
 private ShopRepository shops;
 private UserRepository users;
 private PasswordEncoder encoder;
 private AdminController controller;

 @BeforeEach
 void setUp() {
  shops = mock(ShopRepository.class);
  users = mock(UserRepository.class);
  encoder = new BCryptPasswordEncoder();
  controller = new AdminController(shops, users, encoder);
 }

 private HttpSession sessionFor(AppUser user) {
  HttpSession session = mock(HttpSession.class);
  when(session.getAttribute("user")).thenReturn(user);
  return session;
 }

 private AppUser admin() {
  AppUser user = new AppUser();
  user.username = "root";
  user.role = "SUPER_ADMIN";
  user.fullName = "Root";
  user.active = true;
  return user;
 }

 @Test
 void rejectsUnauthenticatedAndNonAdminRequests() {
  HttpSession empty = mock(HttpSession.class);
  assertThrows(ResponseStatusException.class, () -> controller.createAdmin(
   Map.of("fullName","Test","username","test","password","StrongPass123"), empty));
  assertThrows(ResponseStatusException.class, () -> controller.createShop(Map.of(
   "shopName","Test Pharmacy","fullName","Test Owner","username","test.owner",
   "password","StrongPass123","licenseNumber","DL-TEST","phone","12345",
   "address","Test Address"), empty));

  AppUser owner = new AppUser();
  owner.role = "SHOP_OWNER";
  assertThrows(ResponseStatusException.class, () -> controller.createAdmin(
   Map.of("fullName","Test","username","test","password","StrongPass123"), sessionFor(owner)));
 }

 @Test
 void rejectsDuplicateUsernameWithConflict() {
  when(users.findByUsername("existing")).thenReturn(Optional.of(new AppUser()));
  ResponseStatusException error = assertThrows(ResponseStatusException.class, () ->
   controller.createAdmin(Map.of("fullName","Test","username","existing","password","StrongPass123"), sessionFor(admin())));
  assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
 }

 @Test
 void rejectsDuplicateUsernameWhenCreatingPendingShop() {
  when(users.findByUsername("existing.owner")).thenReturn(Optional.of(new AppUser()));
  ResponseStatusException error = assertThrows(ResponseStatusException.class, () ->
   controller.createShop(Map.of(
    "shopName","Central Pharmacy",
    "fullName","Shop Owner",
    "username","existing.owner",
    "password","StrongPass123",
    "licenseNumber","DL-123",
    "phone","+91 12345",
    "address","Main Road"), sessionFor(admin())));
  assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
  verifyNoInteractions(shops);
 }

 @Test
 void createsPendingShopWithHashedShopOwner() {
  when(users.findByUsername("shop.owner")).thenReturn(Optional.empty());
  doAnswer(invocation -> {
   Shop shop = invocation.getArgument(0);
   shop.id = 42L;
   return shop;
  }).when(shops).save(any(Shop.class));

  Map<String,Object> result = controller.createShop(Map.of(
   "shopName","Central Pharmacy",
   "fullName","Shop Owner",
   "username","shop.owner",
   "password","StrongPass123",
   "licenseNumber","DL-123",
   "phone","+91 12345",
   "address","Main Road"), sessionFor(admin()));

  ArgumentCaptor<Shop> shopCapture = ArgumentCaptor.forClass(Shop.class);
  ArgumentCaptor<AppUser> userCapture = ArgumentCaptor.forClass(AppUser.class);
  verify(shops).save(shopCapture.capture());
  verify(users).save(userCapture.capture());

  Shop savedShop = shopCapture.getValue();
  AppUser savedOwner = userCapture.getValue();
  assertFalse(savedShop.verified);
  assertTrue(savedShop.active);
  assertEquals("SHOP_OWNER", savedOwner.role);
  assertSame(savedShop, savedOwner.shop);
  assertTrue(encoder.matches("StrongPass123", savedOwner.password));
  assertNotEquals("StrongPass123", savedOwner.password);
  assertTrue(result.get("message").toString().contains("pending"));
 }

 @Test
 void createsPlatformAdminWithHashAndRole() {
  when(users.findByUsername("second.admin")).thenReturn(Optional.empty());
  controller.createAdmin(Map.of(
   "fullName","Second Admin",
   "username","second.admin",
   "password","StrongPass123"), sessionFor(admin()));

  ArgumentCaptor<AppUser> capture = ArgumentCaptor.forClass(AppUser.class);
  verify(users).save(capture.capture());
  AppUser saved = capture.getValue();
  assertEquals("SUPER_ADMIN", saved.role);
  assertTrue(saved.active);
  assertNull(saved.shop);
  assertTrue(encoder.matches("StrongPass123", saved.password));
 }
}
