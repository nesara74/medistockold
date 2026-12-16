package com.medistock;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
final class SessionUser {
 static AppUser get(HttpSession s){ Object u=s.getAttribute("user"); if(u instanceof AppUser a) return a; throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Please sign in");}
 static void role(AppUser u,String... roles){ for(String r:roles) if(r.equals(u.role)) return; throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You do not have permission");}
 static void ownerOrWorker(AppUser u){ role(u,"SHOP_OWNER","SHOP_WORKER"); if(u.shop==null) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Shop account required"); }
 static void requireOwner(AppUser u){ role(u,"SHOP_OWNER"); if(u.shop==null) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Shop account required"); }
 static boolean isOwner(AppUser u){ return u!=null&&"SHOP_OWNER".equals(u.role); }
 static boolean isWorker(AppUser u){ return u!=null&&"SHOP_WORKER".equals(u.role); }
 // Legacy worker accounts created before permissions existed have no value; treat them as Billing + Inventory.
 static String permission(AppUser u){
  if(u==null) return "";
  if(isOwner(u)) return "BOTH";
  if(isWorker(u)){
   String p=u.workerPermission==null?"":u.workerPermission.trim().toUpperCase();
   return p.isEmpty()?"BOTH":p;
  }
  return "";
 }
 static String permissionLabel(String permission){
  return switch(permission==null?"":permission){
   case "BILLING"->"Billing Staff";
   case "INVENTORY"->"Inventory Manager";
   case "BOTH"->"Billing + Inventory";
   default->"";
  };
 }
 static boolean canBilling(AppUser u){ String p=permission(u); return p.equals("BILLING")||p.equals("BOTH"); }
 static boolean canInventory(AppUser u){ String p=permission(u); return p.equals("INVENTORY")||p.equals("BOTH"); }
 static void requireBilling(AppUser u){
  ownerOrWorker(u);
  if(!canBilling(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Billing permission is required for this action. Ask your shop owner to update your permissions.");
 }
 static void requireInventory(AppUser u){
  ownerOrWorker(u);
  if(!canInventory(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Inventory permission is required for this action. Ask your shop owner to update your permissions.");
 }
 static void requireVerifiedShop(AppUser u){ if(u.shop!=null&&(!u.shop.verified||!u.shop.active)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Your shop must be verified and active to use the Shop Network. Please contact the platform admin."); }
}
