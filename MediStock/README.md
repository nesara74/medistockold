# MediStock — Full Project Starter (Java + MySQL)

A runnable full-stack starter for a multi-shop medical inventory network. It includes a responsive dashboard, Java Spring Boot REST backend, MySQL persistence, session-based login, shop-specific inventory, platform shop verification, worker creation, medicine search across verified shops, and shop-to-shop order creation/status updates.

> This is a development MVP/starter, not a production-ready pharmacy or payment platform. Payment choices are recorded as preferences only; no real money is collected or transferred. Verify applicable pharmacy, drug-licence, privacy, tax, and data-protection requirements before real deployment.

## Requirements
- Java 17 or newer
- Maven 3.9+
- MySQL 8+

## 1. Create the database
Open MySQL Workbench or MySQL command line and run:
```sql
CREATE DATABASE medistock;
```
The application can also create it when the configured MySQL user has permission.

## 2. Configure database
Default settings are in `src/main/resources/application.properties`:
- host: `localhost:3306`
- database: `medistock`
- username: `root`
- password: blank

Recommended: set environment variables rather than editing source:
- Windows PowerShell:
```powershell
$env:DB_URL="jdbc:mysql://localhost:3306/medistock?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USERNAME="root"
$env:DB_PASSWORD="YOUR_MYSQL_PASSWORD"
```

## 3. Run
From the extracted `MediStock` folder:
```bash
mvn spring-boot:run
```
Open http://localhost:8080

## Initial platform account
- The application creates an initial platform administrator only when no matching bootstrap account exists.
- Configure/change bootstrap credentials through a secure deployment process before production use. Never publish passwords in public documentation or interface screens.

## First-use flow
1. Register a shop using the registration form. The shop is pending verification.
2. Sign in as Super Admin and verify the new shop.
3. Sign in as the shop owner.
4. Add medicines in Inventory.
5. Register a second shop and verify it.
6. Add stock to the second shop.
7. From the first shop, search for a medicine and use the result's “Use for order” button.
8. Place the order. The seller shop can view the order and update its status through the API.

## Worker account
A Shop Owner can create a worker account using:
`POST /api/shops/{shopId}/workers`
JSON:
```json
{"fullName":"Store Worker","username":"worker1","password":"StrongPass123"}
```
The worker belongs only to that owner's shop.

## Main API endpoints
- `POST /api/auth/login`
- `POST /api/auth/register-owner`
- `GET /api/auth/me`
- `POST /api/auth/logout`
- `GET /api/shops/public`
- `GET /api/shops` (Super Admin)
- `PATCH /api/shops/{id}/verify` (Super Admin)
- `POST /api/shops/{id}/workers` (Shop Owner)
- `GET /api/medicines` (own shop only)
- `POST /api/medicines`
- `PUT /api/medicines/{id}`
- `DELETE /api/medicines/{id}`
- `GET /api/medicines/search?q=paracetamol`
- `POST /api/orders`
- `GET /api/orders`
- `PATCH /api/orders/{id}/status` (seller shop only)

## Important implementation notes / next development work
- Shop inventory queries are scoped to the signed-in user's shop.
- Search returns medicines only from verified and active shops.
- Order creation checks that the seller is verified and that the selected medicine belongs to that seller.
- This starter does not yet reserve/decrement stock on order placement; add a transactional stock reservation/fulfilment workflow before production.
- Add audit logs, password reset, stronger session controls, rate limiting, HTTPS, backups, database migrations, validation, automated tests, and proper permission rules before deployment.
- Payment values are stored as order preferences only. Integrate a licensed payment gateway separately; never store card or UPI PIN credentials.
- Customer-facing shopping, billing/invoices, barcode camera scanning, Excel/PDF reports, supplier purchase orders, notifications, and the advanced 3D dashboard are planned extensions, not implemented in this first complete MVP.
