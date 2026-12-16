package com.medistock;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/workers")
class WorkerController {
 private final UserRepository users;
 private final AttendanceRepository attendance;
 private final WorkerActivityRepository activityLogs;
 private final PasswordEncoder encoder;

 WorkerController(UserRepository u, AttendanceRepository a, WorkerActivityRepository l, PasswordEncoder e) {
  users = u; attendance = a; activityLogs = l; encoder = e;
 }

 // ---------------- owner worker list / CRUD ----------------

 @GetMapping
 List<Map<String,Object>> list(HttpSession s) {
  AppUser actor = owner(s);
  return ownWorkers(actor).stream().map(w -> workerView(w, LocalDateTime.now())).toList();
 }

 @GetMapping("/{id}")
 Map<String,Object> one(@PathVariable Long id, HttpSession s) {
  AppUser actor = SessionUser.get(s);
  AppUser w = access(actor, id);
  return workerView(w, LocalDateTime.now());
 }

 @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional
 Map<String,Object> create(@RequestBody Map<String,String> b, HttpSession s) {
  AppUser actor = owner(s);
  String fullName = str(b, "fullName").trim();
  String username = str(b, "username").trim();
  String email = str(b, "email").trim().toLowerCase(Locale.ROOT);
  String password = str(b, "password");
  String confirm = str(b, "confirmPassword");
  String phone = str(b, "phone").trim();
  String permission = normalizePermission(str(b, "permission"));
  if (fullName.isBlank()) throw bad("Full name is required");
  if (username.isBlank()) throw bad("Username is required");
  if (email.isBlank() || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw bad("Enter a valid email address");
  if (password.length() < 8) throw bad("Password must be at least 8 characters");
  if (!confirm.isBlank() && !password.equals(confirm)) throw bad("Passwords do not match");
  if (permission == null) throw bad("Select a worker permission: Billing Staff, Inventory Manager or Billing + Inventory");
  if (users.findByUsername(username).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists. Choose a different username.");
  if (users.findByEmail(email).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Email address is already in use by another account.");

  AppUser w = new AppUser();
  w.fullName = fullName; w.username = username; w.email = email; w.phone = phone.isBlank() ? null : phone;
  w.password = encoder.encode(password); w.role = "SHOP_WORKER"; w.shop = actor.shop;
  w.workerPermission = permission; w.active = true;
  users.save(w);
  ActivityLog.record(activityLogs, actor, "CREATE_WORKER", "Created worker account " + username + " (" + SessionUser.permissionLabel(permission) + ")");
  return workerView(w, LocalDateTime.now());
 }

 @PutMapping("/{id}") @Transactional
 Map<String,Object> update(@PathVariable Long id, @RequestBody Map<String,String> b, HttpSession s) {
  AppUser actor = owner(s);
  AppUser w = ownWorker(actor, id);
  String fullName = str(b, "fullName").trim();
  if (!fullName.isBlank()) w.fullName = fullName;
  String username = str(b, "username").trim();
  if (!username.isBlank() && !username.equals(w.username)) {
   if (users.findByUsername(username).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists. Choose a different username.");
   w.username = username;
  }
  String email = str(b, "email").trim().toLowerCase(Locale.ROOT);
  if (!email.isBlank()) {
   if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw bad("Enter a valid email address");
   Optional<AppUser> existing = users.findByEmail(email);
   if (existing.isPresent() && !existing.get().id.equals(w.id)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Email address is already in use by another account.");
   w.email = email;
  }
  if (b.containsKey("phone")) { String phone = str(b, "phone").trim(); w.phone = phone.isBlank() ? null : phone; }
  if (b.containsKey("permission") && !str(b, "permission").isBlank()) {
   String permission = normalizePermission(str(b, "permission"));
   if (permission == null) throw bad("Select a worker permission: Billing Staff, Inventory Manager or Billing + Inventory");
   w.workerPermission = permission;
  }
  users.save(w);
  ActivityLog.record(activityLogs, actor, "EDIT_WORKER", "Updated worker " + w.username);
  return workerView(w, LocalDateTime.now());
 }

 @PatchMapping("/{id}/status") @Transactional
 Map<String,Object> status(@PathVariable Long id, @RequestBody Map<String,Object> b, HttpSession s) {
  AppUser actor = owner(s);
  AppUser w = ownWorker(actor, id);
  boolean active = Boolean.TRUE.equals(b.get("active"));
  w.active = active;
  users.save(w);
  if (!active) {
   LocalDateTime now = LocalDateTime.now();
   for (Attendance a : attendance.findByUserIdAndStatus(w.id, "OPEN")) {
    a.status = "CLOSED"; a.logoutAt = now; a.lastSeenAt = now; attendance.save(a);
   }
  }
  ActivityLog.record(activityLogs, w, active ? "ACCOUNT_ENABLED" : "ACCOUNT_DISABLED",
    (active ? "Account enabled" : "Account disabled") + " by " + (actor.fullName == null ? actor.username : actor.fullName));
  return workerView(w, LocalDateTime.now());
 }

 @PostMapping("/{id}/reset-password") @Transactional
 Map<String,Object> resetPassword(@PathVariable Long id, @RequestBody Map<String,String> b, HttpSession s) {
  AppUser actor = owner(s);
  AppUser w = ownWorker(actor, id);
  String password = str(b, "password");
  if (password.isBlank()) password = str(b, "newPassword");
  String confirm = str(b, "confirmPassword");
  if (password.length() < 8) throw bad("Password must be at least 8 characters");
  if (!confirm.isBlank() && !password.equals(confirm)) throw bad("Passwords do not match");
  w.password = encoder.encode(password);
  users.save(w);
  ActivityLog.record(activityLogs, w, "PASSWORD_RESET", "Password reset by shop owner");
  return Map.of("message", "Password reset for " + w.username + ". The worker can sign in with the new password.", "username", w.username);
 }

 @GetMapping("/summary")
 Map<String,Object> summary(HttpSession s) {
  AppUser actor = owner(s);
  List<AppUser> workers = ownWorkers(actor);
  LocalDateTime now = LocalDateTime.now();
  long loggedIn = workers.stream().filter(w -> currentlyLoggedIn(w.id, now)).count();
  Map<String,Object> out = new LinkedHashMap<>();
  out.put("totalWorkers", workers.size());
  out.put("activeWorkers", workers.stream().filter(w -> w.active).count());
  out.put("disabledWorkers", workers.stream().filter(w -> !w.active).count());
  out.put("workersCurrentlyLoggedIn", loggedIn);
  return out;
 }

 // ---------------- attendance ----------------

 @GetMapping("/me/attendance")
 Map<String,Object> myAttendance(@RequestParam(defaultValue = "") String range,
                                 @RequestParam(defaultValue = "") String from,
                                 @RequestParam(defaultValue = "") String to, HttpSession s) {
  AppUser actor = SessionUser.get(s);
  SessionUser.ownerOrWorker(actor);
  return attendancePayload(actor, rangeFromTo(range, from, to));
 }

 @GetMapping("/{id}/attendance")
 Map<String,Object> workerAttendance(@PathVariable Long id,
                                     @RequestParam(defaultValue = "") String range,
                                     @RequestParam(defaultValue = "") String from,
                                     @RequestParam(defaultValue = "") String to, HttpSession s) {
  AppUser actor = SessionUser.get(s);
  AppUser w = access(actor, id);
  return attendancePayload(w, rangeFromTo(range, from, to));
 }

 @GetMapping("/attendance")
 Map<String,Object> shopAttendance(@RequestParam(defaultValue = "") String range,
                                   @RequestParam(defaultValue = "") String from,
                                   @RequestParam(defaultValue = "") String to,
                                   @RequestParam(defaultValue = "") String workerId, HttpSession s) {
  AppUser actor = owner(s);
  LocalDateTime[] bounds = rangeFromTo(range, from, to);
  LocalDateTime now = LocalDateTime.now();
  List<Attendance> sessions;
  if (!workerId.isBlank()) {
   AppUser w = ownWorker(actor, parseId(workerId));
   sessions = attendance.findByUserIdAndLoginAtBetweenOrderByLoginAtDesc(w.id, bounds[0], bounds[1]);
  } else {
   sessions = attendance.findByShopIdAndLoginAtBetweenOrderByLoginAtDesc(actor.shop.id, bounds[0], bounds[1]);
  }
  List<Map<String,Object>> items = sessions.stream().map(a -> attendanceView(a, now)).toList();
  Map<String,Object> out = new LinkedHashMap<>();
  out.put("items", items);
  out.put("totalSessions", items.size());
  out.put("totalActiveMinutes", items.stream().mapToLong(i -> ((Number) i.get("activeMinutes")).longValue()).sum());
  out.put("workersPresent", items.stream().map(i -> i.get("workerId")).distinct().count());
  return out;
 }

 // ---------------- activity ----------------

 @GetMapping("/me/activity")
 Map<String,Object> myActivity(@RequestParam(defaultValue = "") String range, HttpSession s) {
  AppUser actor = SessionUser.get(s);
  SessionUser.ownerOrWorker(actor);
  LocalDateTime[] bounds = rangeFromTo(range, "", "");
  List<Map<String,Object>> items = activityLogs.findByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(actor.id, bounds[0], bounds[1])
   .stream().map(this::activityView).toList();
  return Map.of("items", items);
 }

 @GetMapping("/{id}/activity")
 Map<String,Object> workerActivity(@PathVariable Long id, @RequestParam(defaultValue = "") String range, HttpSession s) {
  AppUser actor = SessionUser.get(s);
  AppUser w = access(actor, id);
  LocalDateTime[] bounds = rangeFromTo(range, "", "");
  List<Map<String,Object>> items = activityLogs.findByUserIdAndCreatedAtBetweenOrderByCreatedAtDesc(w.id, bounds[0], bounds[1])
   .stream().map(this::activityView).toList();
  return Map.of("items", items);
 }

 @GetMapping("/activity")
 Map<String,Object> shopActivity(@RequestParam(defaultValue = "last7") String range, HttpSession s) {
  AppUser actor = owner(s);
  LocalDateTime[] bounds = rangeFromTo(range, "", "");
  List<Map<String,Object>> items = activityLogs.findByShopIdOrderByCreatedAtDesc(actor.shop.id).stream()
   .filter(a -> a.createdAt != null && !a.createdAt.isBefore(bounds[0]) && !a.createdAt.isAfter(bounds[1]))
   .limit(100).map(this::activityView).toList();
  return Map.of("items", items);
 }

 @GetMapping("/me")
 Map<String,Object> me(HttpSession s) {
  AppUser actor = SessionUser.get(s);
  SessionUser.ownerOrWorker(actor);
  Map<String,Object> out = AuthController.view(actor);
  LocalDateTime now = LocalDateTime.now();
  if (SessionUser.isWorker(actor)) {
   var att = attendanceSummary(actor, now);
   out.put("attendance", att);
   out.put("currentlyLoggedIn", att.get("currentlyLoggedIn"));
  }
  return out;
 }

 // ---------------- helpers ----------------

 private AppUser owner(HttpSession s) {
  AppUser actor = SessionUser.get(s);
  SessionUser.requireOwner(actor);
  return actor;
 }

 private List<AppUser> ownWorkers(AppUser actor) {
  return users.findByShopIdAndRole(actor.shop.id, "SHOP_WORKER");
 }

 private AppUser ownWorker(AppUser actor, Long id) {
  AppUser w = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Worker not found"));
  if (!"SHOP_WORKER".equals(w.role) || w.shop == null || !w.shop.id.equals(actor.shop.id))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This worker does not belong to your shop");
  return w;
 }

 private AppUser access(AppUser actor, Long id) {
  if (SessionUser.isWorker(actor)) {
   if (!actor.id.equals(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only view your own records");
   return actor;
  }
  SessionUser.requireOwner(actor);
  return ownWorker(actor, id);
 }

 static String normalizePermission(String raw) {
  if (raw == null) return null;
  String p = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s\\-]+", "_");
  return switch (p) {
   case "BILLING", "BILLING_STAFF", "BILLING_ONLY" -> "BILLING";
   case "INVENTORY", "INVENTORY_MANAGER", "INVENTORY_ONLY" -> "INVENTORY";
   case "BOTH", "BILLING_INVENTORY", "BILLING_+_INVENTORY", "ALL" -> "BOTH";
   case "" -> "BILLING";
   default -> null;
  };
 }

 static LocalDateTime[] rangeFromTo(String range, String from, String to) {
  LocalDate today = LocalDate.now();
  LocalDate start;
  LocalDate endExclusive;
  String r = range == null ? "" : range.trim().toLowerCase(Locale.ROOT);
  switch (r) {
   case "today" -> { start = today; endExclusive = today.plusDays(1); }
   case "yesterday" -> { start = today.minusDays(1); endExclusive = today; }
   case "last7", "7d", "week" -> { start = today.minusDays(6); endExclusive = today.plusDays(1); }
   case "custom" -> {
    try { start = LocalDate.parse(from.trim()); } catch (Exception e) { throw bad("Enter a valid start date for the custom range"); }
    try { endExclusive = LocalDate.parse(to.trim()).plusDays(1); } catch (Exception e) { throw bad("Enter a valid end date for the custom range"); }
    if (endExclusive.isBefore(start)) throw bad("End date must be on or after the start date");
   }
   default -> { start = today.minusDays(29); endExclusive = today.plusDays(1); }
  }
  return new LocalDateTime[]{ start.atStartOfDay(), endExclusive.atStartOfDay().minusNanos(1) };
 }

 boolean currentlyLoggedIn(Long userId, LocalDateTime now) {
  return attendance.findByUserIdAndStatus(userId, "OPEN").stream().anyMatch(a -> isFresh(a, now));
 }

 static boolean isFresh(Attendance a, LocalDateTime now) {
  return "OPEN".equals(a.status) && a.lastSeenAt != null && a.lastSeenAt.isAfter(now.minusMinutes(5));
 }

 static String effectiveStatus(Attendance a, LocalDateTime now) {
  if (!"OPEN".equals(a.status)) return a.status == null ? "" : a.status;
  return isFresh(a, now) ? "OPEN" : "EXPIRED";
 }

 static long activeMinutes(Attendance a, LocalDateTime now) {
  if (a.loginAt == null) return 0;
  LocalDateTime end = a.logoutAt;
  if (end == null) end = "OPEN".equals(a.status) ? (a.lastSeenAt != null ? a.lastSeenAt : a.loginAt) : a.loginAt;
  if (end.isBefore(a.loginAt)) return 0;
  return java.time.Duration.between(a.loginAt, end).toMinutes();
 }

 private Map<String,Object> attendancePayload(AppUser w, LocalDateTime[] bounds) {
  LocalDateTime now = LocalDateTime.now();
  List<Attendance> inRange = attendance.findByUserIdAndLoginAtBetweenOrderByLoginAtDesc(w.id, bounds[0], bounds[1]);
  Map<String,Object> out = new LinkedHashMap<>();
  out.put("workerId", w.id);
  out.put("items", inRange.stream().map(a -> attendanceView(a, now)).toList());
  out.put("summary", attendanceSummary(w, now));
  return out;
 }

 private Map<String,Object> attendanceSummary(AppUser w, LocalDateTime now) {
  List<Attendance> all = attendance.findByUserIdOrderByLoginAtDesc(w.id);
  Map<String,Object> sum = new LinkedHashMap<>();
  sum.put("totalSessions", all.size());
  sum.put("firstLoginAt", all.isEmpty() ? "" : all.get(all.size() - 1).loginAt);
  sum.put("lastLoginAt", w.lastLoginAt == null ? "" : w.lastLoginAt.toString());
  sum.put("lastLogoutAt", w.lastLogoutAt == null ? "" : w.lastLogoutAt.toString());
  sum.put("currentlyLoggedIn", currentlyLoggedIn(w.id, now));
  sum.put("totalActiveMinutes", all.stream().mapToLong(a -> activeMinutes(a, now)).sum());
  sum.put("daysPresent", all.stream().filter(a -> a.loginAt != null).map(a -> a.loginAt.toLocalDate()).distinct().count());
  return sum;
 }

 private Map<String,Object> attendanceView(Attendance a, LocalDateTime now) {
  Map<String,Object> v = new LinkedHashMap<>();
  v.put("id", a.id);
  v.put("workerId", a.user == null ? 0 : a.user.id);
  v.put("workerName", a.user == null ? "" : (a.user.fullName == null ? a.user.username : a.user.fullName));
  v.put("username", a.user == null ? "" : a.user.username);
  v.put("shopId", a.shop == null ? 0 : a.shop.id);
  v.put("loginAt", a.loginAt == null ? "" : a.loginAt.toString());
  v.put("logoutAt", a.logoutAt == null ? "" : a.logoutAt.toString());
  v.put("lastSeenAt", a.lastSeenAt == null ? "" : a.lastSeenAt.toString());
  v.put("status", effectiveStatus(a, now));
  v.put("currentlyLoggedIn", isFresh(a, now));
  v.put("activeMinutes", activeMinutes(a, now));
  return v;
 }

 private Map<String,Object> activityView(WorkerActivity a) {
  Map<String,Object> v = new LinkedHashMap<>();
  v.put("id", a.id);
  v.put("workerId", a.user == null ? 0 : a.user.id);
  v.put("workerName", a.user == null ? "" : (a.user.fullName == null ? a.user.username : a.user.fullName));
  v.put("username", a.user == null ? "" : a.user.username);
  v.put("action", a.action == null ? "" : a.action);
  v.put("detail", a.detail == null ? "" : a.detail);
  v.put("createdAt", a.createdAt == null ? "" : a.createdAt.toString());
  return v;
 }

 private Map<String,Object> workerView(AppUser w, LocalDateTime now) {
  Map<String,Object> v = new LinkedHashMap<>();
  v.put("id", w.id);
  v.put("fullName", w.fullName == null ? "" : w.fullName);
  v.put("username", w.username == null ? "" : w.username);
  v.put("email", w.email == null ? "" : w.email);
  v.put("phone", w.phone == null ? "" : w.phone);
  String perm = SessionUser.permission(w);
  v.put("permission", perm);
  v.put("permissionLabel", SessionUser.permissionLabel(perm));
  v.put("active", w.active);
  v.put("passwordSet", true);
  v.put("createdAt", w.createdAt == null ? "" : w.createdAt.toString());
  v.put("lastLoginAt", w.lastLoginAt == null ? "" : w.lastLoginAt.toString());
  v.put("lastLogoutAt", w.lastLogoutAt == null ? "" : w.lastLogoutAt.toString());
  boolean loggedIn = w.active && currentlyLoggedIn(w.id, now);
  v.put("currentlyLoggedIn", loggedIn);
  v.put("currentActivity", !w.active ? "Account disabled" : loggedIn ? "Logged in now" : "Offline");
  v.put("totalSessions", attendance.findByUserIdOrderByLoginAtDesc(w.id).size());
  return v;
 }

 private Long parseId(String raw) {
  try { return Long.valueOf(raw.trim()); } catch (Exception e) { throw bad("Invalid worker id"); }
 }

 private String str(Map<String,String> b, String key) { Object v = b.get(key); return v == null ? "" : v.toString(); }
 private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
