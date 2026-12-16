package com.medistock;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
@RestController @RequestMapping("/api/medicines")
class MedicineController {
 private final MedicineRepository medicines; private final ShopRepository shops; private final WorkerActivityRepository activityLogs;
 MedicineController(MedicineRepository m,ShopRepository s,WorkerActivityRepository a){medicines=m;shops=s;activityLogs=a;}
 @GetMapping List<Map<String,Object>> mine(HttpSession s){ AppUser u=SessionUser.get(s); SessionUser.ownerOrWorker(u); return medicines.findByShopId(u.shop.id).stream().map(this::view).toList(); }
 @GetMapping("/search") List<Map<String,Object>> search(@RequestParam String q,HttpSession s){
  AppUser u=SessionUser.get(s);
  if(SessionUser.isWorker(u)){ SessionUser.ownerOrWorker(u); String needle=q.toLowerCase(); return medicines.findByShopId(u.shop.id).stream().filter(m->m.name!=null&&m.name.toLowerCase().contains(needle)).map(this::view).toList(); }
  return medicines.findByNameContainingIgnoreCaseAndShopVerifiedTrueAndShopActiveTrue(q).stream().map(this::view).toList();
 }
 @PostMapping @ResponseStatus(HttpStatus.CREATED) Map<String,Object> add(@RequestBody Map<String,Object>b,HttpSession s){
  AppUser u=SessionUser.get(s); SessionUser.requireInventory(u); Medicine m=new Medicine(); m.shop=u.shop; fill(m,b); medicines.save(m); ActivityLog.record(activityLogs,u,"ADD_MEDICINE","Added medicine "+m.name+" (stock "+m.quantity+")"); return view(m);
 }
 @PutMapping("/{id}") Map<String,Object> update(@PathVariable Long id,@RequestBody Map<String,Object>b,HttpSession s){
  AppUser u=SessionUser.get(s); SessionUser.requireInventory(u); Medicine m=medicines.findByIdAndShopId(id,u.shop.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)); fill(m,b); medicines.save(m); ActivityLog.record(activityLogs,u,"UPDATE_MEDICINE","Updated medicine "+m.name+" (stock "+m.quantity+", rack "+(m.rack==null?"":m.rack)+")"); return view(m);
 }
 @DeleteMapping("/{id}") Map<String,String> delete(@PathVariable Long id,HttpSession s){ AppUser u=SessionUser.get(s); SessionUser.requireInventory(u); Medicine m=medicines.findByIdAndShopId(id,u.shop.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)); String name=m.name; medicines.delete(m); ActivityLog.record(activityLogs,u,"DELETE_MEDICINE","Deleted medicine "+name); return Map.of("message","Medicine deleted");}
  private void fill(Medicine m,Map<String,Object>b){m.name=str(b,"name");m.brand=str(b,"brand");m.batchNumber=str(b,"batchNumber");m.barcode=str(b,"barcode");m.rack=str(b,"rack");m.quantity=num(b,"quantity",0);m.reorderLevel=num(b,"reorderLevel",5);m.purchasePrice=decimal(b,"purchasePrice");m.sellingPrice=decimal(b,"sellingPrice");m.prescriptionRequired=Boolean.TRUE.equals(b.get("prescriptionRequired"))||"true".equalsIgnoreCase(str(b,"prescriptionRequired"));try{m.expiryDate=java.time.LocalDate.parse(str(b,"expiryDate"));}catch(Exception ignored){}}
 private String str(Map<String,Object>b,String k){Object v=b.get(k);return v==null?"":v.toString();}
 private Integer num(Map<String,Object>b,String k,int d){try{return Integer.valueOf(str(b,k));}catch(Exception e){return d;}}
 private Double decimal(Map<String,Object>b,String k){try{return Double.valueOf(str(b,k));}catch(Exception e){return 0.0;}}
 private Map<String,Object> view(Medicine m){
  Map<String,Object> view=new LinkedHashMap<>();
  view.put("id",m.id);
  view.put("shopId",m.shop.id);
  view.put("shopName",m.shop.name);
  view.put("name",m.name==null?"":m.name);
  view.put("brand",m.brand==null?"":m.brand);
  view.put("batchNumber",m.batchNumber==null?"":m.batchNumber);
  view.put("barcode",m.barcode==null?"":m.barcode);
  view.put("quantity",m.quantity==null?0:m.quantity);
  view.put("reorderLevel",m.reorderLevel==null?0:m.reorderLevel);
  view.put("purchasePrice",m.purchasePrice==null?0:m.purchasePrice);
  view.put("sellingPrice",m.sellingPrice==null?0:m.sellingPrice);
  view.put("expiryDate",m.expiryDate==null?"":m.expiryDate.toString());
   view.put("rack",m.rack==null?"":m.rack);
   view.put("prescriptionRequired",m.prescriptionRequired);
  return view;
 }
}
