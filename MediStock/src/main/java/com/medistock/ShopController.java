package com.medistock;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
@RestController @RequestMapping("/api/shops")
class ShopController {
 private final ShopRepository shops; private final UserRepository users;
 ShopController(ShopRepository s,UserRepository u){shops=s;users=u;}
 @GetMapping("/public") List<Map<String,Object>> publicShops(){ return shops.findByVerifiedTrueAndActiveTrue().stream().map(x->Map.<String,Object>of("id",x.id,"name",x.name,"address",x.address==null?"":x.address,"phone",x.phone==null?"":x.phone)).toList(); }
 @GetMapping List<Map<String,Object>> all(HttpSession s){ SessionUser.role(SessionUser.get(s),"SUPER_ADMIN"); return shops.findAll().stream().map(x->Map.<String,Object>of("id",x.id,"name",x.name,"licenseNumber",x.licenseNumber==null?"":x.licenseNumber,"address",x.address==null?"":x.address,"phone",x.phone==null?"":x.phone,"verified",x.verified,"active",x.active)).toList(); }
 @PatchMapping("/{id}/verify") Map<String,Object> verify(@PathVariable Long id,@RequestBody Map<String,Boolean> b,HttpSession s){
  SessionUser.role(SessionUser.get(s),"SUPER_ADMIN"); Shop x=shops.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)); x.verified=Boolean.TRUE.equals(b.get("verified")); shops.save(x); return Map.of("id",x.id,"verified",x.verified);
 }
 @PatchMapping("/{id}") Map<String,Object> updateOwnShop(@PathVariable Long id,@RequestBody Map<String,String>b,HttpSession s){
  AppUser actor=SessionUser.get(s); SessionUser.requireOwner(actor); if(actor.shop==null||!actor.shop.id.equals(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You can only update your own shop");
  Shop x=actor.shop;
  if(b.containsKey("name")&&!b.get("name").isBlank()) x.name=b.get("name").trim();
  if(b.containsKey("address")) x.address=b.get("address");
  if(b.containsKey("phone")) x.phone=b.get("phone");
  if(b.containsKey("upiQr")) x.upiQr=b.get("upiQr");
  if(b.containsKey("upiId")) x.upiId=b.get("upiId");
  if(b.containsKey("bankDetails")) x.bankDetails=b.get("bankDetails");
  shops.save(x); return Map.of("id",x.id,"name",x.name==null?"":x.name,"address",x.address==null?"":x.address,"phone",x.phone==null?"":x.phone,"licenseNumber",x.licenseNumber==null?"":x.licenseNumber,"upiQr",x.upiQr==null?"":x.upiQr,"upiId",x.upiId==null?"":x.upiId,"bankDetails",x.bankDetails==null?"":x.bankDetails);
 }
 @GetMapping("/mine") Map<String,Object> mine(HttpSession s){
  AppUser actor=SessionUser.get(s); SessionUser.ownerOrWorker(actor); Shop x=actor.shop;
  return Map.of("id",x.id,"name",x.name==null?"":x.name,"address",x.address==null?"":x.address,"phone",x.phone==null?"":x.phone,"licenseNumber",x.licenseNumber==null?"":x.licenseNumber,"verified",x.verified,"active",x.active,"upiQr",x.upiQr==null?"":x.upiQr,"upiId",x.upiId==null?"":x.upiId,"bankDetails",x.bankDetails==null?"":x.bankDetails);
 }
 @PostMapping("/{id}/workers") Map<String,Object> addWorker(@PathVariable Long id,@RequestBody Map<String,String>b,HttpSession s){
  AppUser actor=SessionUser.get(s); SessionUser.role(actor,"SHOP_OWNER"); if(actor.shop==null||!actor.shop.id.equals(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
   String username=b.getOrDefault("username",""),password=b.getOrDefault("password","");
   if(username.isBlank()||password.length()<8) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter username and password (minimum 8 characters)");
   String confirm=b.getOrDefault("confirmPassword","");
   if(!confirm.isBlank()&&!password.equals(confirm)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Passwords do not match");
   if(users.findByUsername(username).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Username already exists");
   String email=b.getOrDefault("email","").trim().toLowerCase(java.util.Locale.ROOT);
   if(!email.isBlank()){
    if(!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a valid email address");
    if(users.findByEmail(email).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Email address is already in use by another account.");
   }
   String permission=WorkerController.normalizePermission(b.getOrDefault("permission",""));
   if(permission==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Select a worker permission: Billing Staff, Inventory Manager or Billing + Inventory");
   AppUser w=new AppUser(); w.username=username; w.password=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(password); w.fullName=b.getOrDefault("fullName","Shop Worker"); w.role="SHOP_WORKER"; w.shop=actor.shop; w.active=true; w.workerPermission=permission; if(!email.isBlank())w.email=email; String phone=b.getOrDefault("phone","").trim(); if(!phone.isBlank())w.phone=phone; users.save(w); return Map.of("message","Worker created","username",w.username,"workerPermission",permission);
 }
}
