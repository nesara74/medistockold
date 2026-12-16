package com.medistock;
final class ActivityLog {
 private ActivityLog(){}
 static void record(WorkerActivityRepository repo, AppUser user, String action, String detail){
  if(repo==null||user==null) return;
  try{
   WorkerActivity a=new WorkerActivity(); a.user=user; a.shop=user.shop; a.action=action; a.detail=detail==null?"":detail;
   repo.save(a);
  }catch(Exception ignored){}
 }
}
