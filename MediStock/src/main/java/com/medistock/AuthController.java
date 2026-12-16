package com.medistock;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.*;
@RestController @RequestMapping("/api/auth")
class AuthController {
 private final UserRepository users; private final ShopRepository shops; private final PasswordEncoder encoder;
 private final AttendanceRepository attendance; private final WorkerActivityRepository activityLogs;
 AuthController(UserRepository u,ShopRepository s,PasswordEncoder e,AttendanceRepository a,WorkerActivityRepository l){users=u;shops=s;encoder=e;attendance=a;activityLogs=l;}
  @PostMapping("/login") @Transactional Map<String,Object> login(@RequestBody Map<String,String> body,HttpSession session){
   AppUser u=users.findByUsername(body.getOrDefault("username","").trim()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid login"));
   if(!u.active || !encoder.matches(body.getOrDefault("password",""),u.password)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid login");
   String requestedRole=body.getOrDefault("role","").trim();
   if(!requestedRole.isBlank() && !requestedRole.equals(u.role)){
    String actual=switch(u.role==null?"":u.role){case "SHOP_OWNER"->"Shop Owner";case "SHOP_WORKER"->"Shop Worker";case "SUPER_ADMIN"->"Platform Admin";default->u.role;};
    throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This is a "+actual+" account. Please switch to the "+actual+" tab and sign in again.");
   }
   LocalDateTime now=LocalDateTime.now();
   u.lastLoginAt=now; users.save(u);
   session.setAttribute("user",u);
   if(SessionUser.isWorker(u)){
    for(Attendance a: attendance.findByUserIdAndStatus(u.id,"OPEN")){
     a.status="EXPIRED"; a.logoutAt=a.lastSeenAt!=null?a.lastSeenAt:a.loginAt; if(a.logoutAt==null||a.logoutAt.isBefore(a.loginAt))a.logoutAt=now;
     attendance.save(a);
    }
    Attendance a=new Attendance(); a.user=u; a.shop=u.shop; a.loginAt=now; a.lastSeenAt=now; a.status="OPEN";
    try{a.sessionId=session.getId();}catch(Exception ignored){}
    attendance.save(a);
    session.setAttribute("attendanceId",a.id);
    ActivityLog.record(activityLogs,u,"LOGIN","Signed in"+(u.shop!=null?" at "+u.shop.name:""));
   }
   return view(u);
  }
 @PostMapping("/register-owner") @ResponseStatus(HttpStatus.CREATED)
 @Transactional
 Map<String,Object> registerOwner(@RequestBody Map<String,String> b){
  String username=b.getOrDefault("username","").trim(), password=b.getOrDefault("password","");
  String shopName=b.getOrDefault("shopName","").trim(), fullName=b.getOrDefault("fullName","").trim();
  String license=b.getOrDefault("licenseNumber","").trim(), phone=b.getOrDefault("phone","").trim(), address=b.getOrDefault("address","").trim();
  if(username.isBlank()||fullName.isBlank()||shopName.isBlank()||license.isBlank()||phone.isBlank()||address.isBlank()||password.length()<8)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Shop name, owner name, licence, phone, address, username and an 8-character password are required");
  if(users.findByUsername(username).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Username already exists");
  Shop shop=new Shop(); shop.name=shopName; shop.licenseNumber=license; shop.address=address; shop.phone=phone; shop.verified=false; shop.active=true; shops.save(shop);
  AppUser u=new AppUser(); u.username=username; u.password=encoder.encode(password); u.fullName=fullName; u.role="SHOP_OWNER"; u.shop=shop; u.active=true; users.save(u);
  return Map.of("message","Owner account created. Shop verification is pending.","shopId",shop.id);
 }
 @GetMapping("/me") Map<String,Object> me(HttpSession s){ AppUser u=SessionUser.get(s); return view(u); }
 @PostMapping("/heartbeat") @Transactional Map<String,Object> heartbeat(HttpSession s){
  AppUser u=SessionUser.get(s);
  if(!u.active){ try{s.invalidate();}catch(Exception ignored){} throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Your account has been disabled by the shop owner."); }
  if(SessionUser.isWorker(u)){
   Object aid=s.getAttribute("attendanceId");
   if(aid instanceof Long id) attendance.findById(id).ifPresent(a->{ if("OPEN".equals(a.status)){ a.lastSeenAt=LocalDateTime.now(); attendance.save(a);} });
  }
  return Map.of("ok",true);
 }
 @PostMapping("/logout") @Transactional Map<String,String> logout(HttpSession s){
  try{
   Object o=s.getAttribute("user");
   if(o instanceof AppUser su){
     LocalDateTime now=LocalDateTime.now();
     // Reload inside this transaction: the session copy is detached and merging it can fail.
     users.findById(su.id).ifPresent(u->{ u.lastLogoutAt=now; users.save(u); });
     if(SessionUser.isWorker(su)){
      Object aid=s.getAttribute("attendanceId");
      boolean closed=false;
      if(aid instanceof Long id){ var found=attendance.findById(id); if(found.isPresent()&&"OPEN".equals(found.get().status)){ Attendance a=found.get(); a.status="CLOSED"; a.logoutAt=now; a.lastSeenAt=now; attendance.save(a); closed=true; } }
      if(!closed) for(Attendance a: attendance.findByUserIdAndStatus(su.id,"OPEN")){ a.status="CLOSED"; a.logoutAt=now; a.lastSeenAt=now; attendance.save(a); }
      ActivityLog.record(activityLogs,su,"LOGOUT","Signed out");
     }
    }
  }catch(Exception ignored){}
  try{s.invalidate();}catch(Exception ignored){}
  return Map.of("message","Signed out");
 }
 static Map<String,Object> view(AppUser u){
  Map<String,Object> v=new LinkedHashMap<>();
  v.put("id",u.id); v.put("name",u.fullName==null?"":u.fullName); v.put("username",u.username==null?"":u.username);
  v.put("role",u.role==null?"":u.role); v.put("shopId",u.shop==null?0:u.shop.id);
  v.put("shopName",u.shop==null||u.shop.name==null?"":u.shop.name);
  v.put("email",u.email==null?"":u.email); v.put("phone",u.phone==null?"":u.phone);
  String perm=SessionUser.isWorker(u)?SessionUser.permission(u):"";
  v.put("workerPermission",perm); v.put("workerPermissionLabel",SessionUser.permissionLabel(perm));
  v.put("lastLoginAt",u.lastLoginAt==null?"":u.lastLoginAt.toString());
  v.put("lastLogoutAt",u.lastLogoutAt==null?"":u.lastLogoutAt.toString());
  return v;
 }
}
