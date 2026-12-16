package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/admin")
class AdminController {
 private final ShopRepository shops;
 private final UserRepository users;
 private final PasswordEncoder encoder;

 AdminController(ShopRepository shops, UserRepository users, PasswordEncoder encoder) {
  this.shops = shops;
  this.users = users;
  this.encoder = encoder;
 }

 @PostMapping("/shops")
 @ResponseStatus(HttpStatus.CREATED)
 @Transactional
 Map<String,Object> createShop(@RequestBody Map<String,String> body, HttpSession session) {
  SessionUser.role(SessionUser.get(session), "SUPER_ADMIN");
  String shopName = text(body, "shopName", "name");
  String fullName = text(body, "fullName");
  String username = text(body, "username");
  String password = text(body, "password");
  String license = text(body, "licenseNumber", "drugLicence", "license", "drugLicense");
  String phone = text(body, "phone");
  String address = text(body, "address");
  if (shopName.isBlank() || fullName.isBlank() || username.isBlank() || license.isBlank() || phone.isBlank() || address.isBlank() || password.length() < 8)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "All shop and owner fields are required; password must be at least 8 characters");
  if (users.findByUsername(username).isPresent())
   throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");

  Shop shop = new Shop();
  shop.name = shopName;
  shop.licenseNumber = license;
  shop.address = address;
  shop.phone = phone;
  shop.verified = false;
  shop.active = true;
  try {
   shops.save(shop);

   AppUser owner = new AppUser();
   owner.username = username;
   owner.password = encoder.encode(password);
   owner.fullName = fullName;
   owner.role = "SHOP_OWNER";
   owner.shop = shop;
   owner.active = true;
   users.save(owner);
   users.flush();
  } catch (DataIntegrityViolationException ex) {
   throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");
  }

  return Map.of("message", "Shop and owner account created. Shop verification is pending.", "shopId", shop.id);
 }

 @PostMapping("/admins")
 @ResponseStatus(HttpStatus.CREATED)
 Map<String,Object> createAdmin(@RequestBody Map<String,String> body, HttpSession session) {
  SessionUser.role(SessionUser.get(session), "SUPER_ADMIN");
  String fullName = text(body, "fullName");
  String username = text(body, "username");
  String password = text(body, "password");
  if (fullName.isBlank() || username.isBlank() || password.length() < 8)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Full name and username are required; password must be at least 8 characters");
  if (users.findByUsername(username).isPresent())
   throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");

  AppUser admin = new AppUser();
  admin.fullName = fullName;
  admin.username = username;
  admin.password = encoder.encode(password);
  admin.role = "SUPER_ADMIN";
  admin.shop = null;
  admin.active = true;
  try {
   users.save(admin);
   users.flush();
  } catch (DataIntegrityViolationException ex) {
   throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");
  }
  return Map.of("message", "Platform admin account created.", "username", admin.username);
 }

 private static String text(Map<String,String> body, String... keys) {
  if (body == null) return "";
  for (String key : keys) {
   String value = body.get(key);
   if (value != null) return value.trim();
  }
  return "";
 }
}
