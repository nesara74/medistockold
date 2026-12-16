const $ = id => document.getElementById(id);
let current=null, publicShops=[], medicines=[], salesHistory=[], cart=[], activeView='overview', selectedPayment='UPI', networkResults=[], selectedRequest=null, currentOrderId=null, latestNotifications=[];

async function api(path, options={}) {
  const response=await fetch('/api'+path,{credentials:'same-origin',headers:{'Content-Type':'application/json',...(options.headers||{})},...options});
  const text=await response.text(); let data={};
  try{data=text?JSON.parse(text):{};}catch{data={message:text};}
  if(!response.ok) throw new Error(data.message||data.detail||data.error||`Request failed (${response.status})`);
  return data;
}
function esc(value){return String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
const isOwner=()=>current?.role==='SHOP_OWNER';
const isWorker=()=>current?.role==='SHOP_WORKER';
const workerPerm=()=>isOwner()?'OWNER':(current?.workerPermission||'BOTH');
const canBilling=()=>['OWNER','BILLING','BOTH'].includes(workerPerm());
const canInventory=()=>['OWNER','INVENTORY','BOTH'].includes(workerPerm());
const permLabel=()=>isOwner()?'Shop Owner':({BILLING:'Billing Staff',INVENTORY:'Inventory Manager',BOTH:'Billing + Inventory'}[workerPerm()]||'Shop Worker');
let editingMedicineId=null, editingWorkerId=null, resetWorkerId=null, workersCache=[], shopUpiQr='', shopUpiId='';
function allowedViews(){
  if(isOwner())return ['overview','billing','search','network','inventory','history','workers','attendance','activity','profile','settings'];
  if(isWorker()){const v=['overview','profile','attendance']; if(canBilling())v.push('billing','search','history'); if(canInventory())v.push('inventory'); return v;}
  if(current?.role==='SUPER_ADMIN')return ['admin','accounts'];
  return [];
}
function money(value){return `₹${Number(value||0).toLocaleString('en-IN',{minimumFractionDigits:2,maximumFractionDigits:2})}`;}
function msg(id,text){if($(id))$(id).textContent=text;}
function scrollToElement(element,block='start'){
  if(element)element.scrollIntoView({behavior:window.matchMedia('(prefers-reduced-motion: reduce)').matches?'auto':'smooth',block});
}

function openAuth(tab='login'){
  $('authBackdrop').hidden=false; switchAuthTab(tab);
  setTimeout(()=>$(tab==='login'?'username':'shopName')?.focus(),20);
}
function closeAuth(){ $('authBackdrop').hidden=true; }
function switchAuthTab(tab){
  const register=tab==='register';
  $('loginForm').hidden=register; $('registerForm').hidden=!register;
  $('signInTab').classList.toggle('active',!register); $('registerTab').classList.toggle('active',register);
  $('signInTab').setAttribute('aria-selected',String(!register)); $('registerTab').setAttribute('aria-selected',String(register));
  $('authTitle').textContent=register?'Register your shop':'Welcome back';
}
$('loginTrigger').onclick=()=>openAuth('login'); $('shopOwnerHelp').onclick=()=>openAuth('register');
$('closeAuth').onclick=closeAuth; $('authBackdrop').onclick=e=>{if(e.target===$('authBackdrop'))closeAuth();};
$('signInTab').onclick=()=>switchAuthTab('login'); $('registerTab').onclick=()=>switchAuthTab('register');
document.addEventListener('keydown',e=>{
  if(e.key==='Escape'){closeAuth();closeOrderDetail();$('medicineSuggestions')?.setAttribute('hidden','');}
});

async function loadPublicShops(){
  try{publicShops=await api('/shops/public');renderPublicShops(publicShops);}
  catch(error){$('shopDirectory').innerHTML=`<div class="empty-state">Unable to load shops. ${esc(error.message)}</div>`;$('publicShopCount').textContent='Directory temporarily unavailable';}
}
function renderPublicShops(shops){
  $('publicShopCount').textContent=`${shops.length} verified ${shops.length===1?'shop':'shops'} in the network`;
  $('directorySummary').textContent=shops.length?`${shops.length} verified pharmacies`:'No verified pharmacies yet';
  $('showAllShops').hidden=publicShops.length<=6;
  if(!shops.length){$('shopDirectory').innerHTML='<div class="empty-state"><h3>No shops found</h3><p>Try another shop name or area.</p></div>';return;}
  $('shopDirectory').innerHTML=shops.map(shop=>{
    const phone=String(shop.phone||'').trim(), address=String(shop.address||'').trim();
    const mapsUrl=`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(address||shop.name)}`;
    return `<article class="shop-card"><span class="verified">Verified</span><h3>${esc(shop.name)}</h3><address>${esc(address||'Address not listed')}</address><div class="shop-card-actions">${phone?`<a class="call-link" href="tel:${esc(phone.replace(/[^+0-9]/g,''))}">Call shop</a>`:`<a class="disabled" href="#" aria-disabled="true">Phone unavailable</a>`}<a href="${esc(mapsUrl)}" target="_blank" rel="noopener">Directions ↗</a></div></article>`;
  }).join('');
}
$('publicSearchForm').onsubmit=e=>{
  e.preventEvent?.(); e.preventDefault(); const q=$('publicShopSearch').value.trim().toLowerCase();
  const matched=q?publicShops.filter(s=>`${s.name||''} ${s.address||''}`.toLowerCase().includes(q)):publicShops;
  renderPublicShops(matched); $('directorySummary').textContent=q?`${matched.length} ${matched.length===1?'result':'results'} for “${$('publicShopSearch').value.trim()}”`:'All active shops in the network';
  scrollToElement(document.querySelector('#shops'));
};
$('showAllShops').onclick=()=>{$('publicShopSearch').value='';renderPublicShops(publicShops);};

let selectedRole='SHOP_OWNER';
const roleLabels={SHOP_OWNER:'Shop Owner',SHOP_WORKER:'Shop Worker',SUPER_ADMIN:'Platform Admin'};
document.querySelectorAll('.role-tabs button').forEach(btn=>{
  btn.onclick=()=>{
    selectedRole=btn.dataset.role;
    document.querySelectorAll('.role-tabs button').forEach(b=>b.classList.toggle('active',b===btn));
    msg('authMsg','');
    $('username').placeholder=selectedRole==='SUPER_ADMIN'?'e.g. admin@medistock.local':'Enter username';
    $('username').focus();
  };
});
$('loginForm').onsubmit=async e=>{
  e.preventDefault(); msg('authMsg','');
  try{const user=await api('/auth/login',{method:'POST',body:JSON.stringify({username:$('username').value.trim(),password:$('password').value,role:selectedRole})});setUser(user);closeAuth();openWorkspace();}
  catch(error){msg('authMsg',error.message);}
};
$('registerForm').onsubmit=async e=>{
  e.preventDefault();
  try{const data=await api('/auth/register-owner',{method:'POST',body:JSON.stringify({shopName:$('shopName').value,fullName:$('ownerName').value,username:$('newUsername').value,password:$('newPassword').value,licenseNumber:$('license').value,address:$('address').value,phone:$('phone').value})});msg('regMsg',data.message);}
  catch(error){msg('regMsg',error.message);}
};

function setUser(user){
  current=user;
  if(user){
    document.body.classList.add('dashboard-mode');
    $('loginTrigger').textContent='Dashboard'; $('loginTrigger').onclick=openWorkspace;
  }else{
    document.body.classList.remove('dashboard-mode');
    $('loginTrigger').textContent='Login'; $('loginTrigger').onclick=()=>openAuth('login');
  }
}
async function refreshMe(){
  try{
    const user=await api('/auth/me');
    setUser(user);
    if(user)openWorkspace();
  }catch{setUser(null);}
}

async function loadShopInfo(){
  if(!current || (!isOwner() && !isWorker())) return;
  try{
    const s=await api('/shops/mine');
    shopUpiQr=s.upiQr||'';
    shopUpiId=s.upiId||'';
    if($('setShopName'))$('setShopName').value=s.name||'';
    if($('setShopPhone'))$('setShopPhone').value=s.phone||'';
    if($('setShopAddress'))$('setShopAddress').value=s.address||'';
    if($('setShopLicense'))$('setShopLicense').value=s.licenseNumber||'';
    if($('setShopUpiId'))$('setShopUpiId').value=shopUpiId;
    if($('setShopBankDetails'))$('setShopBankDetails').value=s.bankDetails||'';
    if($('setShopUpiPreview')){$('setShopUpiPreview').src=s.upiQr||'';$('setShopUpiPreview').hidden=!s.upiQr;}
    updateQr();
  }catch(e){}
}

function openWorkspace(){
  if(!current){openAuth('login');return;}
  document.querySelectorAll('body > .topbar, body > main, body > footer').forEach(el=>el.hidden=true);
  $('workspace').classList.add('open'); $('workspace').setAttribute('aria-hidden','false');
  $('workspaceName').textContent=current.name||current.username;
  $('workspaceRole').textContent=`${permLabel()}${current.shopName?' · '+current.shopName:''}`;
  buildDashboard();
  loadShopInfo();
  refreshNotifications(true);
}
function closeWorkspace(){
  document.querySelectorAll('body > .topbar, body > main, body > footer').forEach(el=>el.hidden=false);
  $('workspace').classList.remove('open'); $('workspace').setAttribute('aria-hidden','true');
  document.body.classList.remove('dashboard-mode');
}
$('closeWorkspace').onclick=closeWorkspace;

function buildDashboard(){
  const owner=isOwner(), worker=isWorker();
  const tabs=[];
  if(owner) tabs.push(['overview','Overview'],['billing','Billing'],['search','Search Medicine'],['inventory','Inventory'],['history','Sales History'],['network','Shop Network'],['workers','Shop / Workers'],['attendance','Worker Attendance'],['activity','Worker Activity'],['profile','Profile'],['settings','Shop Settings']);
  else if(worker){
    tabs.push(['overview','Dashboard']);
    if(canBilling()) tabs.push(['billing','Billing'],['search','Search Medicine'],['history','My Billing History']);
    if(canInventory()) tabs.push(['inventory','Inventory']);
    tabs.push(['profile','My Profile'],['attendance','My Attendance']);
  }
  if(current.role==='SUPER_ADMIN') tabs.push(['admin','Verification'],['accounts','Account management']);
  $('workspaceNav').innerHTML=tabs.map(([id,label])=>`<button type="button" data-view="${id}" class="${id===activeView?'active':''}">${esc(label)}</button>`).join('');
  $('workspaceNav').querySelectorAll('button').forEach(b=>b.onclick=()=>showView(b.dataset.view));
  const content=document.querySelector('.workspace-content');
  content.innerHTML=(owner||worker)?dashboardMarkup(owner):adminMarkup();
  // Permission-based section visibility (backend enforces the same rules with 403s).
  if(!canBilling()&&worker){['billingView','searchView','historyView'].forEach(id=>{if($(id))$(id).hidden=true;}); if($('recentBillsPanel'))$('recentBillsPanel').hidden=true;}
  if(!owner&&worker){if($('networkView'))$('networkView').hidden=true;}
  if(!canInventory()&&worker){if($('inventoryView'))$('inventoryView').hidden=true;}
  const overviewTitle=document.querySelector('#overviewView .view-heading h1');
  if(overviewTitle) overviewTitle.textContent=owner?'Shop overview':(canInventory()&&!canBilling())?'Inventory overview':'My sales';
  const historyTitle=document.querySelector('#historyView h1');
  if(historyTitle&&worker) historyTitle.textContent='My Billing History';
  bindDashboardEvents(owner);
  const allowed=allowedViews();
  if(!allowed.includes(activeView)) activeView=allowed.includes('overview')?'overview':(allowed[0]||'overview');
  showView(activeView);
  refreshWorkspace();
}

function dashboardMarkup(owner){
  return `<section class="workspace-view" id="overviewView"><div class="view-heading"><div><p>${owner?'BUSINESS SNAPSHOT':'PERSONAL SUMMARY'}</p><h1>${owner?'Shop overview':'My sales'}</h1></div><button class="secondary" id="refreshOverview" type="button">Refresh</button></div><div class="metric-grid" id="metricGrid\"><div class="loading-card">Loading metrics…</div></div><div class="dashboard-grid">${owner?`<article class="panel" id="workerPanel"><div class="panel-heading"><div><p>TEAM</p><h2>Worker activity</h2></div></div><div id="workerActivity" class="activity-list"></div></article>`:''}<article class="panel" id="recentBillsPanel"><div class="panel-heading"><div><p>RECENT</p><h2>${owner?'Latest bills':'My recent sales'}</h2></div><button class="text-button" data-jump="history" type="button">View history</button></div><div id="overviewBills" class="bill-list"></div></article></div></section>
  <section class="workspace-view" id="billingView" hidden><div class="view-heading"><div><p>POINT OF SALE</p><h1>New sales bill</h1></div><span class="live-status"><i></i>Live inventory</span></div><div class="billing-layout"><article class="bill-editor"><label class="customer-field">Customer name<input id="customerName" autocomplete="off" placeholder="Customer name"></label><div class="medicine-search-wrap"><label for="medicineSearch">Add medicine</label><input id="medicineSearch" autocomplete="off" aria-autocomplete="list" aria-controls="medicineSuggestions" role="combobox\" placeholder=\"Search name or brand\"><div id="medicineSuggestions" class="suggestions\" role=\"listbox\" hidden></div></div><div class="cart-wrap"><div class="cart-header"><span>Medicine</span><span>Qty</span><span>Line total</span><span></span></div><div id="billingCart" class="cart-lines\"><div class=\"empty-state compact\">No medicines added</div></div></div></article><aside class="receipt-summary"><p class="eyebrow">BILL SUMMARY</p><div class="summary-lines"><div><span>Items</span><strong id="summaryItems">0</strong></div><div><span>Units</span><strong id="summaryUnits">0</strong></div></div><div class="grand-total"><span>Grand total</span><strong id="grandTotal">₹0.00</strong></div><div class="payment-modes" role="group" aria-label="Payment mode"><span>Payment mode</span><div class="payment-row"><button type="button" data-payment="UPI" class="active">UPI</button><button type="button" data-payment="CASH">Cash</button><button type="button" data-payment="CREDIT_CARD">Credit Card</button><button type="button" data-payment="DEBIT_CARD">Debit Card</button><button type="button" data-payment="OTHER">Other</button></div><div class="payment-panel" id="upiPanel"><img id="upiQr" alt="UPI QR code" width="170" height="170"><button type="button" id="scanUpiBtn" class="secondary" style="margin-top:8px;padding:6px 12px;font-size:12px">📷 Scan QR</button><p>Scan with any UPI app to pay <strong id="upiAmount">₹0.00</strong><br><span class=\"upi-vpa\" id=\"upiVpa\">medistock@okupi</span></p></div><div class="payment-panel" id="cardPanel" hidden><div class="card-fields"><label>Card number<input id="cardNumber" inputmode="numeric" autocomplete="off" placeholder="1234 5678 9012 3456"></label><div class="card-row"><label>Expiry<input id="cardExpiry" inputmode="numeric" autocomplete="off" placeholder="MM/YY"></label><label>CVV<input id="cardCvv" type="password" inputmode="numeric" autocomplete="off" placeholder="CVV"></label></div></div><p class="card-note">Demo only — card details are never stored.</p></div></div><button class="primary wide" id="completeSale" type="button">Complete sale →</button><p id="saleMessage" class="message" role="status\"></p></aside></div></section>
  <section class="workspace-view" id="searchView" hidden><div class="view-heading"><div><p>QUICK FIND</p><h1>Search medicine</h1></div><button class="secondary" id="refreshSearch" type="button">Refresh</button></div><div class="inventory-tools"><label for="medicineSearchPage">Search your shop stock</label><input id="medicineSearchPage" type="search" placeholder="Name, brand, batch number or barcode" autocomplete="off"></div><div id="medicineSearchResults" class="search-results"><div class="empty-state compact">Type to search medicines in your shop — results show stock, price, expiry and rack.</div></div></section><section class="workspace-view" id="networkView" hidden><div class="view-heading"><div><p>NETWORK EXCHANGE</p><h1>Shop Network</h1></div><button class="secondary" id="refreshNetwork" type="button">Refresh</button></div><p class="message" id="networkMsg" role="status"></p><article class="panel"><div class="panel-heading"><div><p>FIND MEDICINES</p><h2>Stock available at other pharmacies</h2></div></div><div class="net-filters"><input id="netQuery" placeholder="Medicine name, brand, batch or barcode" autocomplete="off"><input id="netLocation" placeholder="Location (area / address)" autocomplete="off"><input id="netMaxPrice" type="number" min="0" step="0.01" placeholder="Max price ₹"><button class="primary" id="netSearchBtn" type="button">Search network</button></div><div id="netResults" class="net-grid"><div class="empty-state compact">Loading network stock…</div></div><div id="netRequestPanel" class="req-panel" hidden><h3>Send stock request</h3><p id="reqInfo"></p><div class="form-grid"><label>Quantity <input id="reqQty" type="number" min="1" value="1"></label><label>Total payable <input id="reqTotal" readonly></label><label>Payment preference <select id="reqPayment"><option value="UPI">UPI</option><option value="ONLINE">Online Payment</option><option value="BANK_TRANSFER">Bank Transfer</option><option value="CASH_ON_DELIVERY">Cash on Delivery</option></select></label><label class="full">Note (optional) <input id="reqNote" placeholder="e.g. Urgent delivery please"></label></div><div class="req-actions"><button class="primary" id="reqSendBtn" type="button">Send Request</button><button class="secondary" id="reqCancelBtn" type="button">Cancel</button></div><p class="message" id="reqMsg"></p></div></article><article class="panel"><div class="panel-heading"><div><p>INCOMING REQUESTS</p><h2>Requests from other shops</h2></div></div><div id="incomingRequestsList"><div class="empty-state compact">No incoming requests</div></div></article><div class="dashboard-grid"><article class="panel"><div class="panel-heading"><div><p>OUTGOING</p><h2>Orders I placed</h2></div></div><div id="outgoingOrdersList"><div class="empty-state compact">No outgoing orders yet</div></div></article><article class="panel"><div class="panel-heading"><div><p>INCOMING</p><h2>Orders received</h2></div></div><div id="incomingOrdersList"><div class="empty-state compact">No incoming orders yet</div></div></article></div></section><div id="orderDetail" class="order-detail-backdrop" hidden><section class="order-detail-card" role="dialog" aria-modal="true" aria-label="Order details"><div class="order-detail-head"><div><p id="odRef">ORDER</p><h3 id="odTitle"></h3></div><button class="close-button" id="odClose" type="button" aria-label="Close">×</button></div><div id="odTimeline"></div><div id="odMeta" class="od-meta"></div><div id="odItems" class="od-items"></div><div id="odActions" class="od-actions"></div><p class="message" id="odMsg"></p></section></div><section class="workspace-view" id="inventoryView" hidden><div class="view-heading"><div><p>YOUR SHOP</p><h1>Inventory</h1></div><button class="secondary" id="refreshMeds" type="button">Refresh</button></div><div class="inventory-tools"><label for=\"inventorySearch\">Search inventory</label><input id=\"inventorySearch\" type=\"search\" placeholder=\"Medicine or brand\"><div id=\"inventorySearchResults\" class=\"inventory-results\" hidden></div></div>${canInventory()?`<div class=\"inventory-editor\"><div class=\"form-grid inventory-form\"><label>Medicine name<input id=\"medName\"></label><label>Brand<input id=\"medBrand\"></label><label>Batch number<input id=\"batch\"></label><label>Barcode<input id=\"barcode\"></label><label>Quantity<input id=\"qty\" type=\"number\" min=\"0\" value=\"0\"></label><label>Reorder level<input id=\"reorder\" type=\"number\" min=\"0\" value=\"5\"></label><label>Purchase price<input id=\"purchasePrice\" type=\"number\" min=\"0\" step=\".01\" value=\"0\"></label><label>Selling price<input id=\"price\" type=\"number\" min=\"0\" step=\".01\" value=\"0\"></label><label>Expiry date<input id=\"expiry\" type=\"date\"></label><label>Rack / shelf<input id=\"rack\"></label><label><input id=\"medRx\" type=\"checkbox\"> Prescription required (Rx)</label></div><button class=\"primary\" id=\"addMed\" type=\"button\">Add medicine</button> <button class=\"secondary\" id=\"cancelMedEdit\" type=\"button\" hidden>Cancel edit</button><p id=\"medMsg\" class=\"message\"></p></div>`:''}<div class="table-wrap"><table><thead><tr><th>Medicine</th><th>Brand</th><th>On hand</th><th>Expiry</th><th>Rack</th><th>Price</th><th>Actions</th></tr></thead><tbody id="medicineRows\"><tr><td colspan=\"6\" class=\"empty\">Loading inventory…</td></tr></tbody></table></div></section>
  <section class="workspace-view" id="historyView" hidden><div class=\"view-heading\"><div><p>TRANSACTIONS</p><h1>Sales history</h1></div><button class=\"secondary\" id=\"refreshHistory\" type=\"button\">Refresh</button></div><div id=\"salesHistory\" class=\"history-list\"><div class=\"empty-state compact\">Loading sales…</div></div></section>
  ${owner?`<section class=\"workspace-view\" id=\"workersView\" hidden><div class=\"view-heading\"><div><p>SHOP TEAM</p><h1>Shop / Workers</h1></div><button class=\"secondary\" id=\"refreshWorkers\" type=\"button\">Refresh</button></div><div class=\"metric-grid\" id=\"workerSummaryCards\"></div><article class=\"panel worker-form\"><div class=\"panel-heading\"><div><p>WORKER ACCOUNT</p><h2 id=\"workerFormTitle\">Add worker</h2></div></div><form id=\"workerForm\"><div class=\"form-grid\"><label>Full name *<input id=\"workerName\" required></label><label>Username *<input id=\"workerUsername\" required></label><label>Email address *<input id=\"workerEmail\" type=\"email\" required></label><label>Phone number<input id=\"workerPhone\"></label><label id=\"workerPasswordLabel\">Password *<input id=\"workerPassword\" type=\"password\" autocomplete=\"new-password\"></label><label id=\"workerConfirmLabel\">Confirm password *<input id=\"workerConfirm\" type=\"password\" autocomplete=\"new-password\"></label><label>Worker permissions<select id=\"workerPermission\"><option value=\"BILLING\">Billing Staff</option><option value=\"INVENTORY\">Inventory Manager</option><option value=\"BOTH\">Billing + Inventory</option></select></label></div><p class=\"form-note\">The worker signs in using only the username and password. The email address is stored for account management and is not asked for at login.</p><button class=\"primary\" id=\"workerSubmitBtn\" type=\"submit\">Create worker</button> <button class=\"secondary\" id=\"workerCancelEdit\" type=\"button\" hidden>Cancel edit</button><p id=\"workerMsg\" class=\"message\"></p></form></article><article class=\"panel\" id=\"workerResetPanel\" hidden><div class=\"panel-heading\"><div><p>PASSWORD</p><h2>Reset password for <span id=\"resetWorkerName\"></span></h2></div></div><div class=\"form-grid\"><label>New password<input id=\"resetPassword\" type=\"password\" autocomplete=\"new-password\"></label><label>Confirm new password<input id=\"resetConfirm\" type=\"password\" autocomplete=\"new-password\"></label></div><button class=\"primary\" id=\"resetPasswordBtn\" type=\"button\">Reset password</button> <button class=\"secondary\" id=\"resetCancelBtn\" type=\"button\">Cancel</button><p id=\"resetMsg\" class=\"message\"></p></article><div class=\"table-wrap\"><table><thead><tr><th>Worker</th><th>Username</th><th>Email</th><th>Phone</th><th>Permissions</th><th>Status</th><th>Last login</th><th>Last logout</th><th>Current activity</th><th>Sessions</th><th>Actions</th></tr></thead><tbody id=\"workerRows\"><tr><td colspan=\"11\" class=\"empty\">Loading workers...</td></tr></tbody></table></div></section><section class=\"workspace-view\" id=\"activityView\" hidden><div class=\"view-heading\"><div><p>TEAM ACTIVITY</p><h1>Worker Activity</h1></div></div><div class=\"net-filters\"><label>Worker <select id=\"actWorker\"><option value=\"\">All workers</option></select></label><label>Period <select id=\"actRange\"><option value=\"today\">Today</option><option value=\"yesterday\">Yesterday</option><option value=\"last7\" selected>Last 7 days</option><option value=\"last30\">Last 30 days</option></select></label><button class=\"secondary\" id=\"actApply\" type=\"button\">Apply</button></div><div id=\"activityList\" class=\"history-list\"><div class=\"empty-state compact\">Loading activity...</div></div></section>`:''}<section class=\"workspace-view\" id=\"attendanceView\" hidden><div class=\"view-heading\"><div><p id=\"attEyebrow\">ATTENDANCE</p><h1 id=\"attHeading\">Worker Attendance</h1></div><button class=\"secondary\" id=\"attRefresh\" type=\"button\">Refresh</button></div><div class=\"net-filters\">${owner?`<label>Worker <select id=\"attWorker\"><option value=\"\">All workers</option></select></label>`:''}<label>Period <select id=\"attRange\"><option value=\"today\">Today</option><option value=\"yesterday\">Yesterday</option><option value=\"last7\">Last 7 days</option><option value=\"last30\" selected>Last 30 days</option><option value=\"custom\">Custom range</option></select></label><span id=\"attCustom\" hidden><label>From <input id=\"attFrom\" type=\"date\"></label> <label>To <input id=\"attTo\" type=\"date\"></label></span><button class=\"secondary\" id=\"attApply\" type=\"button\">Apply</button></div><div id=\"attSummary\" class=\"metric-grid\"></div><div id=\"attendanceList\" class=\"history-list\"><div class=\"empty-state compact\">Loading attendance...</div></div></section><section class=\"workspace-view\" id=\"profileView\" hidden><div class=\"view-heading\"><div><p>ACCOUNT</p><h1 id=\"profileHeading\">Profile</h1></div><button class=\"secondary\" id=\"refreshProfile\" type=\"button\">Refresh</button></div><article class=\"panel\"><div id=\"profilePanel\" class=\"detail-list\"><div class=\"empty-state compact\">Loading profile...</div></div></article><p class=\"eyebrow\">ATTENDANCE SUMMARY - LAST 30 DAYS</p><div id=\"profileAttendance\" class=\"metric-grid\"></div><article class=\"panel\"><div class=\"panel-heading\"><div><p>RECENT</p><h2>My recent activity</h2></div></div><div id=\"profileActivityList\" class=\"history-list\"></div></article></section>${owner?`<section class=\"workspace-view\" id=\"settingsView\" hidden><div class=\"view-heading\"><div><p>SHOP ACCOUNT</p><h1>Shop Settings</h1></div></div><form id=\"shopSettingsForm\" class=\"panel worker-form\"><div class=\"form-grid\"><label>Shop name<input id=\"setShopName\"></label><label>Phone number<input id=\"setShopPhone\"></label><label>Licence number<input id=\"setShopLicense\" readonly></label><label class=\"full\">Shop address<input id=\"setShopAddress\"></label><label>UPI payment QR image (optional)<input id=\"setShopUpiQr\" type=\"file\" accept=\"image/*\"></label><label>UPI ID / VPA (e.g. name@okupi)<input id=\"setShopUpiId\" placeholder=\"yourname@upi\"></label><label class=\"full\">Bank details (Account number, IFSC, bank name)<textarea id=\"setShopBankDetails\" rows=\"3\" placeholder=\"e.g. Account: 1234567890, IFSC: ABCD0001234, Bank: HDFC Bank\"></textarea></label><img id=\"setShopUpiPreview\" hidden style=\"margin-top:8px;border:1px solid #ccc;border-radius:8px;width:140px;height:140px;object-fit:cover\"></div><button class=\"primary\" id=\"saveShopBtn\" type=\"submit\">Save shop settings</button><p id=\"shopSettingsMsg\" class=\"message\"></p></form></section>`:''}`;
}
function adminMarkup(){
  return `<section class=\"workspace-view\" id=\"adminView\"><div class=\"view-heading\"><div><p>PLATFORM CONTROL</p><h1>Shop verification</h1></div><button class=\"secondary\" id=\"refreshShops\" type=\"button\">Refresh</button></div><div class=\"table-wrap\"><table><thead><tr><th>Shop</th><th>Licence</th><th>Address</th><th>Phone</th><th>Status</th><th>Action</th></tr></thead><tbody id=\"shopRows\"></tbody></table></div></section><section class=\"workspace-view\" id=\"accountsView\" hidden><div class=\"view-heading\"><div><p>PLATFORM CONTROL</p><h1>Account management</h1></div></div><div class=\"account-panels\"><article class=\"account-panel\"><form id=\"adminShopForm\"><div class=\"form-grid\"><label>Shop name<input id=\"adminShopName\" required></label><label>Owner name<input id=\"adminOwnerName\" required></label><label>Username<input id=\"adminOwnerUsername\" required></label><label>Password<input id=\"adminOwnerPassword\" type=\"password\" minlength=\"8\" required></label><label>Licence<input id=\"adminLicense\" required></label><label>Phone<input id=\"adminPhone\" required></label><label class=\"full\">Address<input id=\"adminAddress\" required></label></div><button class=\"primary wide\" type=\"submit\">Create shop account</button><p id=\"adminShopMsg\" class=\"message\"></p></form></article><article class=\"account-panel\"><form id=\"adminAccountForm\"><div class=\"form-grid\"><label>Full name<input id=\"adminFullName\" required></label><label>Username<input id=\"adminUsername\" required></label><label class=\"full\">Password<input id=\"adminPassword\" type=\"password\" minlength=\"8\" required></label></div><button class=\"primary wide\" type=\"submit\">Create admin account</button><p id=\"adminAccountMsg\" class=\"message\"></p></form></article></div></section>`;
}

function payLabel(m){return ({UPI:'UPI',CASH:'Cash',CREDIT_CARD:'Credit Card',DEBIT_CARD:'Debit Card',OTHER:'Other'})[m]||'UPI';}
function selectPayment(mode){
  selectedPayment=mode;
  document.querySelectorAll('[data-payment]').forEach(x=>x.classList.toggle('active',x.dataset.payment===mode));
  if($('upiPanel'))$('upiPanel').hidden=mode!=='UPI';
  if($('cardPanel'))$('cardPanel').hidden=!(mode==='CREDIT_CARD'||mode==='DEBIT_CARD');
  updateQr();
}
function updateQr(){
  const total=cart.reduce((n,x)=>n+x.price*x.quantity,0);
  if($('upiAmount'))$('upiAmount').textContent=money(total);
  const img=$('upiQr'); if(!img)return;
  if(shopUpiQr){ img.src=shopUpiQr; img.style.display='block'; if($('upiVpa'))$('upiVpa').hidden=true; return; }
  if($('upiVpa'))$('upiVpa').hidden=false;
  const upi=shopUpiId||'medistock@okupi';
  const uri=`upi://pay?pa=${encodeURIComponent(upi)}&pn=MediStock Pharmacy&am=${total.toFixed(2)}&cu=INR&tn=MediStock bill payment`;
  img.src=`https://api.qrserver.com/v1/create-qr-code/?size=180x180&margin=8&data=${encodeURIComponent(uri)}`;
  if($('upiVpa'))$('upiVpa').textContent=upi;
}
let qrScanner=null;
function scanUPI(){
  if($('scanModal')){$('scanModal').hidden=false;startScan();return;}
  const modal=document.createElement('div');
  modal.id='scanModal';
  modal.style.cssText='position:fixed;inset:0;background:rgba(0,0,0,0.85);z-index:1000;display:flex;flex-direction:column;align-items:center;justify-content:center;font-family:sans-serif;color:#fff';
  modal.innerHTML=`<div style=\"background:#fff;color:#111;border-radius:12px;padding:20px;width:90vw;max-width:420px;box-shadow:0 20px 60px rgba(0,0,0,0.4)\"><div style=\"display:flex;justify-content:space-between;align-items:center;margin-bottom:12px\"><h3 style=\"margin:0;font-size:16px\">Scan UPI QR</h3><button type=\"button\" id=\"closeScan\" style=\"background:none;border:none;font-size:18px;cursor:pointer\">×</button></div><div id=\"qrReader\" style=\"width:320px;height:320px;background:#000;border-radius:8px;margin:0 auto\"></div><div style=\"margin-top:12px;font-size:14px;color:#666\">Point camera at a UPI QR code</div><button type=\"button\" id=\"stopScanBtn\" style=\"margin-top:12px;padding:8px 16px;background:#dc2626;color:#fff;border:none;border-radius:6px;cursor:pointer\">Stop scanning</button></div>`;
  document.body.appendChild(modal);
  const cs=$('closeScan');if(cs)cs.onclick=stopScan;const ss=$('stopScanBtn');if(ss)ss.onclick=stopScan;startScan();
}
function startScan(){
  if(qrScanner)return;
  if(!window.Html5Qrcode){msg('saleMessage','QR scanner library not loaded.');return;}
  qrScanner=new window.Html5Qrcode('qrReader');
  qrScanner.start({facingMode:'environment'},{fps:10,qrbox:250},(decodedText)=>{
    stopScan();
    handleScannedUpI(decodedText);
  },(errorMessage)=>{});
}
function stopScan(){
  if(qrScanner){qrScanner.stop().then(()=>{qrScanner=null;}).catch(()=>{qrScanner=null;});}
  const m=$('scanModal');if(m)m.hidden=true;
}
function handleScannedUpI(text){
  if(!text){msg('saleMessage','No QR data found.');return;}
  let upiId='';
  try{
    const u=new URL(text);
    if(u.protocol==='upi:'||u.hostname==='pay'){upiId=u.searchParams.get('pa')||'';}
  }catch{}
  if(!upiId){
    const m=text.match(/pa=([^&]+)/);
    if(m)upiId=decodeURIComponent(m[1]);
  }
  if(!upiId){msg('saleMessage','Scanned code is not a valid UPI payment QR.');return;}
  shopUpiId=upiId;
  if($('setShopUpiId'))$('setShopUpiId').value=upiId;
  updateQr();
  msg('saleMessage','UPI ID scanned: '+esc(upiId));
}
function renderSearchResults(){
  const box=$('medicineSearchResults'); if(!box)return;
  const q=($('medicineSearchPage')?.value||'').trim().toLowerCase();
  if(!q){box.innerHTML='<div class="empty-state compact">Type to search medicines in your shop — results show stock, price, expiry and rack.</div>';return;}
  const rows=medicines.filter(m=>`${m.name||''} ${m.brand||''} ${m.batchNumber||''} ${m.barcode||''}`.toLowerCase().includes(q));
  box.innerHTML=rows.length?rows.map(m=>`<div class="med-result"><div><strong>${esc(m.name)}</strong>${m.prescriptionRequired?'<span class="rx-badge">Rx</span>':''}<small>${esc(m.brand||'No brand')} · Batch ${esc(m.batchNumber||'—')} · Expiry ${esc(m.expiryDate||'—')} · Rack ${esc(m.rack||'—')}</small></div><div class="med-result-right"><strong>${m.quantity} in stock</strong><small>${money(m.sellingPrice)}</small>${canBilling()?`<button type="button" class="secondary" data-add-med="${m.id}">Add to bill</button>`:''}</div></div>`).join(''):'<div class="empty-state compact">No medicines match your search</div>';
  box.querySelectorAll('[data-add-med]').forEach(b=>b.onclick=()=>{addToCart(Number(b.dataset.addMed));showView('billing');$('customerName')?.focus();});
}
function fmtDate(s){return s?String(s).replace('T',' ').slice(0,16):'—';}
function orderPayLabel(m){return ({UPI:'UPI',ONLINE:'Online Payment',BANK_TRANSFER:'Bank Transfer',CASH_ON_DELIVERY:'Cash on Delivery'})[m]||m||'UPI';}
function statusBadge(s){return `<span class="status-badge st-${esc(s)}">${esc(String(s||'').replaceAll('_',' '))}</span>`;}
async function loadNetwork(){await Promise.all([searchNetwork(),loadNetworkOrders()]);}
async function searchNetwork(){
  const q=($('netQuery')?.value||'').trim(), loc=($('netLocation')?.value||'').trim(), mp=($('netMaxPrice')?.value||'').trim();
  const qs=new URLSearchParams({q,location:loc}); if(mp)qs.set('maxPrice',mp);
  try{networkResults=await api('/network/medicines?'+qs.toString());renderNetworkResults();}
  catch(error){msg('networkMsg',error.message);}
}
function renderNetworkResults(){
  const box=$('netResults'); if(!box)return;
  box.innerHTML=networkResults.length?networkResults.map((m,i)=>`<article class="net-card"><div class="net-card-top"><span class="stock-badge">${m.quantity} available</span><strong>${money(m.price)}</strong></div><h3>${esc(m.name)}${m.prescriptionRequired?'<span class="rx-badge">Rx</span>':''}</h3><p>${esc(m.brand||'No brand')}${m.batchNumber?' · Batch '+esc(m.batchNumber):''}${m.expiryDate?' · Exp '+esc(m.expiryDate):''}</p><p class="net-shop">${esc(m.shopName)}</p><p>${esc(m.shopAddress||'Address not listed')}</p><div class="net-card-actions">${m.shopPhone?`<a class="call-link" href="tel:${esc(String(m.shopPhone).replace(/[^+0-9]/g,''))}">Call shop</a>`:'<span></span>'}<button type="button" class="primary" data-request="${i}">Request stock</button></div></article>`).join(''):'<div class="empty-state compact">No medicines found in other verified shops. Try a different search.</div>';
  box.querySelectorAll('[data-request]').forEach(b=>b.onclick=()=>openRequestPanel(networkResults[Number(b.dataset.request)]));
}
function openRequestPanel(m){
  selectedRequest=m; $('netRequestPanel').hidden=false;
  $('reqInfo').innerHTML=`Seller: <strong>${esc(m.shopName)}</strong>${m.shopAddress?' · '+esc(m.shopAddress):''} &nbsp;|&nbsp; Medicine: <strong>${esc(m.name)}</strong> &nbsp;|&nbsp; Available: ${m.quantity} &nbsp;|&nbsp; Price: ${money(m.price)}`;
  $('reqQty').value=1; $('reqQty').max=m.quantity; $('reqNote').value=''; updateReqTotal(); msg('reqMsg','');
  scrollToElement($('netRequestPanel'));
}
function updateReqTotal(){if(!selectedRequest)return;const q=Math.max(0,Number($('reqQty').value)||0);$('reqTotal').value=money(q*selectedRequest.price);}
async function sendStockRequest(){
  if(!selectedRequest)return;
  const qty=Number($('reqQty').value);
  if(!qty||qty<1){msg('reqMsg','Enter a valid quantity.');return;}
  if(qty>selectedRequest.quantity){msg('reqMsg',`Only ${selectedRequest.quantity} available at ${selectedRequest.shopName}.`);return;}
  try{
    const o=await api('/orders',{method:'POST',body:JSON.stringify({sellerShopId:selectedRequest.shopId,paymentMethod:$('reqPayment').value,notes:$('reqNote').value,items:[{medicineId:selectedRequest.medicineId,quantity:qty}]})});
    msg('networkMsg',`Request ${o.orderReference||('#'+o.id)} sent to ${selectedRequest.shopName}. The seller shop can now accept or reject it.`);
    $('netRequestPanel').hidden=true; selectedRequest=null;
    await Promise.all([loadNetworkOrders(),searchNetwork(),refreshNotifications(true)]);
  }catch(error){msg('reqMsg',error.message);}
}
function orderItemsText(o){return (o.items||[]).map(i=>`${esc(i.name)} ×${i.quantity}`).join(', ')||'No items';}
function orderCard(o){
  const payStatus = o.paymentRecordStatus || o.paymentStatus || 'UNPAID';
  const payLabelMap = {SUBMITTED:'Payment Submitted',VERIFIED:'Payment Verified',REJECTED:'Payment Rejected',COD_PENDING:'COD Pending',COD_COLLECTED:'Payment Collected',UNPAID:'Payment Pending',NONE:'Payment Pending'};
  const payBadge = payLabelMap[payStatus] || 'Payment Pending';
  return `<article class="order-card" data-track="${o.id}" tabindex="0" role="button" aria-label="View order ${esc(o.orderReference||o.id)}"><div class="order-card-main"><div><strong>${esc(o.orderReference||('#'+o.id))}</strong>${statusBadge(o.status)}<span class="status-badge st-pay" style="margin-left:6px;font-size:10px">${payBadge}</span><small>${esc(o.buyerShop)} → ${esc(o.sellerShop)} · ${esc(fmtDate(o.createdAt))}</small><small>${orderItemsText(o)}</small></div><div class="order-card-side"><strong>${money(o.totalAmount)}</strong><small>${esc(orderPayLabel(o.paymentMethod))} · ${payBadge}</small></div></div></article>`;
}
function incomingRequestCard(o){
  const payStatus = o.paymentRecordStatus || o.paymentStatus || 'UNPAID';
  const payLabelMap = {SUBMITTED:'Payment Submitted',VERIFIED:'Payment Verified',REJECTED:'Payment Rejected',COD_PENDING:'COD Pending',COD_COLLECTED:'Payment Collected',UNPAID:'Payment Pending',NONE:'Payment Pending'};
  const payBadge = payLabelMap[payStatus] || 'Payment Pending';
  return `<article class="order-card"><div class="order-card-main"><div><strong>${esc(o.orderReference||('#'+o.id))}</strong>${statusBadge(o.status)}<span class="status-badge st-pay" style="margin-left:6px;font-size:10px">${payBadge}</span><small>From <strong>${esc(o.buyerShop)}</strong> · ${esc(fmtDate(o.createdAt))}</small><small>${orderItemsText(o)} · ${money(o.totalAmount)} · ${esc(orderPayLabel(o.paymentMethod))} (${payBadge})</small>${o.notes?`<small>“${esc(o.notes)}”</small>`:''}</div><div class="order-actions"><button type="button" class="primary" data-accept="${o.id}">Accept</button><button type="button" class="secondary" data-reject="${o.id}">Reject</button><button type="button" class="text-button" data-track="${o.id}">Track</button></div></div></article>`;
}
async function loadNetworkOrders(){
  try{
    const [incoming,outgoing]=await Promise.all([api('/orders/incoming'),api('/orders/outgoing')]);
    const pending=incoming.filter(o=>o.status==='PENDING');
    $('incomingRequestsList').innerHTML=pending.length?pending.map(incomingRequestCard).join(''):'<div class="empty-state compact">No pending incoming requests</div>';
    $('outgoingOrdersList').innerHTML=outgoing.length?outgoing.map(orderCard).join(''):'<div class="empty-state compact">No outgoing orders yet — search the network above to request stock.</div>';
    $('incomingOrdersList').innerHTML=incoming.length?incoming.map(orderCard).join(''):'<div class="empty-state compact">No incoming orders yet</div>';
    document.querySelectorAll('#networkView [data-track]').forEach(el=>{
      el.addEventListener('click',()=>openOrderDetail(Number(el.dataset.track)));
    });
    document.querySelectorAll('#networkView [data-accept]').forEach(b=>b.onclick=()=>orderAction(Number(b.dataset.accept),'accept'));
    document.querySelectorAll('#networkView [data-reject]').forEach(b=>b.onclick=()=>orderAction(Number(b.dataset.reject),'reject'));
  }catch(error){msg('networkMsg',error.message);}
}
async function orderAction(id,action,msgId='networkMsg'){
  try{
    const o=await api(`/orders/${id}/${action}`,{method:'PUT'});
    const doneMsg=`Order ${o.orderReference||('#'+o.id)} is now ${String(o.status).replaceAll('_',' ')}.`;
    if(action==='complete')await refreshMeds(false);
    await Promise.all([loadNetworkOrders(),refreshNotifications(true)]);
    if(currentOrderId===id&&$('orderDetail')&&!$('orderDetail').hidden)await openOrderDetail(id);
    msg(msgId,doneMsg);
    if(action==='complete'||action==='cancel')searchNetwork();
  }catch(error){msg(msgId,error.message);}
}
function timelineHtml(o){
  if(o.status==='REJECTED')return `<p class="timeline-note rejected">This request was rejected by ${esc(o.sellerShop)} on ${esc(fmtDate(o.updatedAt))}.</p>`;
  if(o.status==='CANCELLED')return `<p class="timeline-note cancelled">This order was cancelled on ${esc(fmtDate(o.cancelledAt||o.updatedAt))}.</p>`;
  const cur={PENDING:0,ACCEPTED:1,PROCESSING:2,SHIPPED:3,COMPLETED:4}[o.status]??0;
  const labels=['Requested','Accepted','Processing','Shipped','Completed'];
  const dates=[o.createdAt,o.acceptedAt,o.status==='PROCESSING'?o.updatedAt:'',o.dispatchedAt,o.completedAt];
  return `<ol class="timeline">${labels.map((label,i)=>`<li class="${i<cur?'done':i===cur?'current':''}"><span class="dot"></span><strong>${label}</strong><small>${dates[i]?esc(fmtDate(dates[i])):''}</small></li>`).join('')}</ol>`;
}
function orderActionButtons(o){
  const mine=current.shopId, isBuyer=mine===o.buyerShopId, isSeller=mine===o.sellerShopId, btns=[];
  if(isSeller&&o.status==='PENDING')btns.push(['accept','Accept request','primary'],['reject','Reject','secondary']);
  if(isSeller&&o.status==='ACCEPTED')btns.push(['processing','Mark as preparing','primary']);
  if(isSeller&&o.status==='PROCESSING')btns.push(['ship','Mark as shipped','primary']);
  if(isBuyer&&o.status==='SHIPPED')btns.push(['complete','Confirm receipt','primary']);
  if((isBuyer||isSeller)&&['PENDING','ACCEPTED','PROCESSING'].includes(o.status))btns.push(['cancel',isBuyer?'Cancel request':'Cancel order','secondary']);
  return btns.length?btns.map(([a,label,cls])=>`<button type="button" class="${cls}" data-odaction="${a}">${label}</button>`).join(''):'<span class="muted-note">No actions available for your shop on this order right now.</span>';
}
async function openOrderDetail(id){
  try{
    const o=await api(`/orders/${id}`); currentOrderId=id;
    $('odRef').textContent='ORDER '+(o.orderReference||('#'+o.id));
    $('odTitle').textContent=`${o.buyerShop} → ${o.sellerShop}`;
    $('odTimeline').innerHTML=timelineHtml(o);
    const payStatus = o.paymentRecordStatus || o.paymentStatus || 'UNPAID';
    const meta=[['Status',`${o.status.replaceAll('_',' ')}`],['Payment Method',orderPayLabel(o.paymentMethod)],['Payment Status',payStatus.replaceAll('_',' ')],['Total',money(o.totalAmount)],['Placed',fmtDate(o.createdAt)],['Accepted',fmtDate(o.acceptedAt)],['Dispatched',fmtDate(o.dispatchedAt)],['Completed',fmtDate(o.completedAt)]];
    $('odMeta').innerHTML=meta.map(([k,v])=>`<div><span>${k}</span><strong>${esc(v)}</strong></div>`).join('')+(o.notes?`<div><span>Note</span><strong>${esc(o.notes)}</strong></div>`:'');
    $('odItems').innerHTML=(o.items||[]).map(i=>`<div class="od-item"><span><strong>${esc(i.name)}</strong><small>${esc(i.brand||'')} × ${i.quantity} @ ${money(i.unitPrice)}</small></span><strong>${money(i.lineTotal)}</strong></div>`).join('')||'<div class="empty-state compact">No items</div>';
    renderPaymentSection(o);
    $('odActions').innerHTML=orderActionButtons(o);
    $('odActions').querySelectorAll('[data-odaction]').forEach(b=>b.onclick=()=>orderAction(id,b.dataset.odaction,'odMsg'));
    msg('odMsg','');
    $('orderDetail').hidden=false;
  }catch(error){msg('networkMsg',error.message);}
}

function renderPaymentSection(o){
  const container=document.createElement('div');
  container.className='payment-section';
  container.style.cssText='margin-top:18px;padding:16px;border:1px solid var(--line);border-radius:10px;background:#fff';
  const mine=current.shopId, isBuyer=mine===o.buyerShopId, isSeller=mine===o.sellerShopId;
  const payStatus = o.paymentRecordStatus || o.paymentStatus || 'UNPAID';
  const method = o.paymentMethod || 'UPI';
  const amount = o.paymentAmount || o.totalAmount || 0;
  const upiId = o.sellerUpiId || '';
  const qrCode = o.sellerQrCode || '';
  const bankDetails = o.bankDetails || '';
  const txnRef = o.transactionReference || '';

  let html = `<div class="payment-header"><span class="eyebrow" style="font-size:10px">PAYMENT DETAILS</span><h3 style="margin:4px 0 0">Payment: ${payStatus.replaceAll('_',' ')}</h3></div>`;
  html += `<div><span>Method:</span><strong>${orderPayLabel(method)}</strong></div>`;
  html += `<div><span>Amount:</span><strong>${money(amount)}</strong></div>`;

  if (method === 'UPI') {
    if (upiId) {
      html += `<div><span>Seller UPI ID:</span><strong>${esc(upiId)}</strong> <button type="button" class="secondary" onclick="copyText('${esc(upiId).replace(/'/g,"\\'")}')" style="margin-left:8px;padding:4px 10px;font-size:11px">Copy</button></div>`;
    }
    if (qrCode) {
      html += `<div style="margin-top:8px"><span>QR Code:</span><br><img src="${esc(qrCode)}" alt="UPI QR" style="width:140px;height:140px;border:1px solid var(--line);border-radius:8px;background:#fff"></div>`;
    } else if (upiId) {
      const uri=`upi://pay?pa=${encodeURIComponent(upiId)}&pn=MediStock Pharmacy&am=${amount.toFixed(2)}&cu=INR&tn=MediStock order payment`;
      html += `<div style="margin-top:8px"><span>QR Code:</span><br><img src="https://api.qrserver.com/v1/create-qr-code/?size=180x180&margin=8&data=${encodeURIComponent(uri)}" alt="UPI QR" style="width:140px;height:140px;border:1px solid var(--line);border-radius:8px;background:#fff"></div>`;
    }
    if (isBuyer && payStatus === 'UNPAID') {
      html += `<div style="margin-top:10px"><button type="button" class="primary" onclick="openUpiApp('${esc(upiId).replace(/'/g,"\\'")}',${amount})" style="width:100%">Pay Using UPI</button></div>`;
      html += `<div style="margin-top:8px"><label style="font-size:11px;font-weight:800;display:block;margin-bottom:6px">Enter UTR / Transaction Reference</label><input type="text" id="upiUtrInput" placeholder="Enter UTR/reference" style="width:100%;height:40px;border:1px solid var(--line);border-radius:7px;padding:0 12px"></div>`;
      html += `<div style="margin-top:8px"><button type="button" class="primary" onclick="submitPayment(${o.id})" style="width:100%">Submit Payment Reference</button></div>`;
    } else if (isBuyer && payStatus === 'SUBMITTED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-submitted" style="font-size:11px">Payment submitted — awaiting seller verification</span></div>`;
    } else if (isBuyer && payStatus === 'VERIFIED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-verified" style="font-size:11px">Payment verified ✓</span></div>`;
    } else if (isBuyer && payStatus === 'REJECTED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-rejected" style="font-size:11px;color:#b00">Payment rejected${o.paymentRejectedReason?' — '+esc(o.paymentRejectedReason):''}</span></div>`;
      html += `<div style="margin-top:8px"><label style="font-size:11px;font-weight:800;display:block;margin-bottom:6px">Enter UTR / Transaction Reference</label><input type="text" id="upiUtrInput" placeholder="Enter UTR/reference" style="width:100%;height:40px;border:1px solid var(--line);border-radius:7px;padding:0 12px"></div>`;
      html += `<div style="margin-top:8px"><button type="button" class="primary" onclick="submitPayment(${o.id})" style="width:100%">Resubmit Payment Reference</button></div>`;
    }
    if (isSeller && payStatus === 'SUBMITTED') {
      html += `<div style="margin-top:10px"><button type="button" class="primary" onclick="verifyPayment(${o.id})" style="width:48%;margin-right:2%">Verify Payment</button><button type="button" class="secondary" onclick="rejectPayment(${o.id})" style="width:48%">Reject</button></div>`;
      html += `<div style="margin-top:6px"><label style="font-size:11px;font-weight:800;display:block;margin-bottom:6px">Rejection reason (optional)</label><input type="text" id="rejectReasonInput" placeholder="Reason for rejection" style="width:100%;height:40px;border:1px solid var(--line);border-radius:7px;padding:0 12px"></div>`;
    }
  } else if (method === 'BANK_TRANSFER') {
    if (bankDetails) {
      html += `<div><span>Bank Details:</span><div style="background:#f6faf8;border:1px solid #e3ede8;border-radius:8px;padding:12px;margin-top:6px;white-space:pre-wrap;font-size:12px">${esc(bankDetails)}</div></div>`;
    } else {
      html += `<div><span>Bank Details:</span><span style="color:var(--muted)">Not provided by seller</span></div>`;
    }
    if (isBuyer && payStatus === 'UNPAID') {
      html += `<div style="margin-top:10px"><label style="font-size:11px;font-weight:800;display:block;margin-bottom:6px">Enter Transaction Reference</label><input type="text" id="bankRefInput" placeholder="Enter reference/UTR" style="width:100%;height:40px;border:1px solid var(--line);border-radius:7px;padding:0 12px"></div>`;
      html += `<div style="margin-top:8px"><button type="button" class="primary" onclick="submitPayment(${o.id})" style="width:100%">Submit Payment Reference</button></div>`;
    } else if (isBuyer && payStatus === 'SUBMITTED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-submitted" style="font-size:11px">Payment submitted — awaiting seller verification</span></div>`;
    } else if (isBuyer && payStatus === 'VERIFIED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-verified" style="font-size:11px">Payment verified ✓</span></div>`;
    } else if (isBuyer && payStatus === 'REJECTED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-rejected" style="font-size:11px;color:#b00">Payment rejected${o.paymentRejectedReason?' — '+esc(o.paymentRejectedReason):''}</span></div>`;
      html += `<div style="margin-top:8px"><label style="font-size:11px;font-weight:800;display:block;margin-bottom:6px">Enter Transaction Reference</label><input type="text" id="bankRefInput" placeholder="Enter reference/UTR" style="width:100%;height:40px;border:1px solid var(--line);border-radius:7px;padding:0 12px"></div>`;
      html += `<div style="margin-top:8px"><button type="button" class="primary" onclick="submitPayment(${o.id})" style="width:100%">Resubmit Payment Reference</button></div>`;
    }
    if (isSeller && payStatus === 'SUBMITTED') {
      html += `<div style="margin-top:10px"><button type="button" class="primary" onclick="verifyPayment(${o.id})" style="width:48%;margin-right:2%">Verify Payment</button><button type="button" class="secondary" onclick="rejectPayment(${o.id})" style="width:48%">Reject</button></div>`;
      html += `<div style="margin-top:6px"><label style="font-size:11px;font-weight:800;display:block;margin-bottom:6px">Rejection reason (optional)</label><input type="text" id="rejectReasonInput" placeholder="Reason for rejection" style="width:100%;height:40px;border:1px solid var(--line);border-radius:7px;padding:0 12px"></div>`;
    }
  } else if (method === 'CASH_ON_DELIVERY') {
    html += `<div><span>Payable on delivery:</span><strong>${money(amount)}</strong></div>`;
    if ((isBuyer || isSeller) && payStatus === 'COD_PENDING') {
      html += `<div style="margin-top:10px"><button type="button" class="primary" onclick="collectCod(${o.id})" style="width:100%">Mark Payment Collected</button></div>`;
    } else if (payStatus === 'COD_COLLECTED') {
      html += `<div style="margin-top:10px"><span class="status-badge st-collected" style="font-size:11px">COD Payment Collected ✓</span></div>`;
    }
  }

  if (o.paymentRejectedReason && payStatus === 'REJECTED') {
    html += `<div style="margin-top:8px"><span style="font-size:11px;color:#b00">Rejection reason: ${esc(o.paymentRejectedReason)}</span></div>`;
  }
  if (o.paymentVerifiedAt && payStatus === 'VERIFIED') {
    html += `<div style="margin-top:4px"><span style="font-size:10px;color:var(--muted)">Verified at ${fmtDate(o.paymentVerifiedAt)}</span></div>`;
  }

  container.innerHTML = html;
  const odItems = $('odItems');
  if (odItems) {
    document.querySelectorAll('.payment-section').forEach(el=>el.remove());
    odItems.parentNode.insertBefore(container, odItems.nextSibling);
  }
}

function copyText(text){
  navigator.clipboard.writeText(text).then(()=>{msg('odMsg','Copied UPI ID: '+text);}).catch(()=>{msg('odMsg','Copy failed');});
}

function openUpiApp(upiId, amount){
  const uri=`upi://pay?pa=${encodeURIComponent(upiId)}&pn=MediStock Pharmacy&am=${amount.toFixed(2)}&cu=INR&tn=MediStock order payment`;
  window.location.href = uri;
  msg('odMsg','Opening UPI app…');
}

async function submitPayment(orderId){
  let reference='';
  const od = $('orderDetail');
  const methodInput = od ? od.querySelector('#upiUtrInput, #bankRefInput') : ($('upiUtrInput') || $('bankRefInput'));
  if (methodInput) reference = methodInput.value.trim();
  if (!reference){msg('odMsg','Enter transaction reference.');return;}
  try{
    const o=await api(`/orders/${orderId}/payment`,{method:'POST',body:JSON.stringify({transactionReference:reference})});
    msg('odMsg','Payment reference submitted. Awaiting seller verification.');
    await openOrderDetail(orderId);
  }catch(error){msg('odMsg',error.message);}
}

async function verifyPayment(orderId){
  if(!confirm('Verify this payment?'))return;
  try{
    const o=await api(`/orders/${orderId}/payment/verify`,{method:'PUT',body:JSON.stringify({})});
    msg('odMsg','Payment verified.');
    await openOrderDetail(orderId);
  }catch(error){msg('odMsg',error.message);}
}

async function rejectPayment(orderId){
  const reason=$('rejectReasonInput')?$('rejectReasonInput').value.trim():'';
  if(!confirm('Reject this payment?'))return;
  try{
    const o=await api(`/orders/${orderId}/payment/reject`,{method:'PUT',body:JSON.stringify({rejectedReason:reason})});
    msg('odMsg','Payment rejected.');
    await openOrderDetail(orderId);
  }catch(error){msg('odMsg',error.message);}
}

async function collectCod(orderId){
  if(!confirm('Mark COD payment as collected?'))return;
  try{
    const o=await api(`/orders/${orderId}/payment/cod-collect`,{method:'PUT',body:JSON.stringify({})});
    msg('odMsg','COD payment marked as collected.');
    await openOrderDetail(orderId);
  }catch(error){msg('odMsg',error.message);}
}
function closeOrderDetail(){if($('orderDetail'))$('orderDetail').hidden=true;currentOrderId=null;}
async function refreshNotifications(silent=false){
  const btn=$('notifBtn'); if(!btn)return;
  if(!current||current.role!=='SHOP_OWNER'){btn.hidden=true;return;}
  try{
    const d=await api('/network/notifications');
    btn.hidden=false; latestNotifications=d.items||[];
    const badge=$('notifCount'); badge.textContent=d.unread>0?d.unread:''; badge.hidden=!d.unread;
  }catch(error){if(!silent)btn.hidden=true;}
}
function renderNotifications(){
  const list=$('notifList'); if(!list)return;
  list.innerHTML=latestNotifications.length?latestNotifications.map(n=>`<button type="button" class="notif-item ${n.seen?'seen':''}" ${n.orderId?`data-notif-order="${n.orderId}"`:''}><span>${esc(n.message)}</span><small>${esc(fmtDate(n.createdAt))}</small></button>`).join(''):'<div class="empty-state compact">No notifications yet</div>';
  list.querySelectorAll('[data-notif-order]').forEach(b=>b.onclick=()=>{$('notifPanel').hidden=true;showView('network');openOrderDetail(Number(b.dataset.notifOrder));});
}
function bindDashboardEvents(owner){
  $('refreshOverview')?.addEventListener('click',refreshOverview);
  $('refreshMeds')?.addEventListener('click',refreshMeds); $('refreshHistory')?.addEventListener('click',refreshHistory);
  $('addMed')?.addEventListener('click',addMedicine); $('completeSale')?.addEventListener('click',completeSale);
  document.querySelectorAll('[data-payment]').forEach(b=>b.onclick=()=>selectPayment(b.dataset.payment));
  $('scanUpiBtn')?.addEventListener('click',scanUPI);
  selectPayment(selectedPayment);
  $('cardNumber')?.addEventListener('input',e=>{const d=e.target.value.replace(/\D/g,'').slice(0,19);e.target.value=d.replace(/(.{4})/g,'$1 ').trim();});
  $('cardExpiry')?.addEventListener('input',e=>{const d=e.target.value.replace(/\D/g,'').slice(0,4);e.target.value=d.length>2?d.slice(0,2)+'/'+d.slice(2):d;});
  $('cardCvv')?.addEventListener('input',e=>{e.target.value=e.target.value.replace(/\D/g,'').slice(0,4);});
  $('medicineSearchPage')?.addEventListener('input',renderSearchResults);
  $('refreshSearch')?.addEventListener('click',async()=>{await refreshMeds(false);renderSearchResults();});
  $('netSearchBtn')?.addEventListener('click',searchNetwork);
  ['netQuery','netLocation','netMaxPrice'].forEach(id=>$(id)?.addEventListener('keydown',e=>{if(e.key==='Enter'){e.preventDefault();searchNetwork();}}));
  $('refreshNetwork')?.addEventListener('click',loadNetwork);
  $('reqQty')?.addEventListener('input',updateReqTotal);
  $('reqSendBtn')?.addEventListener('click',sendStockRequest);
  $('reqCancelBtn')?.addEventListener('click',()=>{$('netRequestPanel').hidden=true;selectedRequest=null;});
  $('odClose')?.addEventListener('click',closeOrderDetail);
  $('orderDetail')?.addEventListener('click',e=>{if(e.target===$('orderDetail'))closeOrderDetail();});
  $('medicineSearch')?.addEventListener('input',showSuggestions); $('medicineSearch')?.addEventListener('keydown',suggestionKeys);
  $('inventorySearch')?.addEventListener('input',filterInventory);
  $('refreshWorkers')?.addEventListener('click',loadWorkers);
  $('workerForm')?.addEventListener('submit',submitWorkerForm);
  $('workerCancelEdit')?.addEventListener('click',resetWorkerForm);
  $('resetPasswordBtn')?.addEventListener('click',submitResetPassword);
  $('resetCancelBtn')?.addEventListener('click',()=>{if($('workerResetPanel'))$('workerResetPanel').hidden=true;if($('resetPassword'))$('resetPassword').value='';if($('resetConfirm'))$('resetConfirm').value='';msg('resetMsg','');});
  $('attApply')?.addEventListener('click',loadAttendance);
  $('attRefresh')?.addEventListener('click',loadAttendance);
  $('attRange')?.addEventListener('change',e=>{if($('attCustom'))$('attCustom').hidden=e.target.value!=='custom';});
  $('actApply')?.addEventListener('click',loadActivity);
  $('shopSettingsForm')?.addEventListener('submit',saveShopSettings);
  $('setShopUpiQr')?.addEventListener('change',function(){const f=this.files&&this.files[0];if(!f)return;const r=new FileReader();r.onload=()=>{shopUpiQr=r.result;if($('setShopUpiPreview')){$('setShopUpiPreview').src=r.result;$('setShopUpiPreview').hidden=false;}};r.readAsDataURL(f);});
  $('setShopUpiId')?.addEventListener('input',function(){
    shopUpiId=this.value.trim();
    shopUpiQr=''; // clear uploaded QR so billing regenerates from UPI ID
    const preview=$('setShopUpiPreview');
    if(preview){
      if(shopUpiId){
        const uri=`upi://pay?pa=${encodeURIComponent(shopUpiId)}&pn=MediStock Pharmacy&cu=INR&tn=MediStock shop payment`;
        preview.src=`https://api.qrserver.com/v1/create-qr-code/?size=180x180&margin=8&data=${encodeURIComponent(uri)}`;
        preview.hidden=false;
      } else {
        preview.hidden=true;
      }
    }
    updateQr(); // refresh billing panel immediately
  });
  $('refreshProfile')?.addEventListener('click',loadProfile);
  $('cancelMedEdit')?.addEventListener('click',()=>cancelMedicineEdit());
  document.querySelectorAll('[data-jump]').forEach(b=>b.onclick=()=>showView(b.dataset.jump));
  if(owner) $('workerPanel')?.classList.remove('worker-hidden');
  bindAdminEvents();
}
function showView(view){
  const allowed=allowedViews();
  if(!allowed.includes(view)) view=allowed.includes('overview')?'overview':(allowed[0]||'overview');
  activeView=view;
  ['overview','billing','search','network','inventory','history','workers','attendance','activity','profile','settings','admin','accounts'].forEach(v=>{if($(`${v}View`)&&v!==view)$(`${v}View`).hidden=true;});
  if($(`${view}View`))$(`${view}View`).hidden=false;
  $('workspaceNav')?.querySelectorAll('button').forEach(b=>b.classList.toggle('active',b.dataset.view===view));
  if(view==='overview')refreshOverview(); if(view==='inventory')refreshMeds(); if(view==='history')refreshHistory(); if(view==='billing')refreshMeds();
  if(view==='search'){refreshMeds(false).then(()=>renderSearchResults());$('medicineSearchPage')?.focus();}
  if(view==='network')loadNetwork();
  if(view==='workers')loadWorkers();
  if(view==='attendance')loadAttendance();
  if(view==='activity')loadActivity();
  if(view==='profile')loadProfile();
  if(view==='settings')loadSettings();
  if(view==='admin')refreshShops();
}
async function refreshWorkspace(){
  if(current.role==='SUPER_ADMIN'){await refreshShops();return;}
  await refreshMeds(false); if(canBilling())await refreshHistory(false);
  await refreshOverview(false);
}

async function refreshOverview(){
  try{
    const d=await api('/sales/dashboard');
    const owner=isOwner();
    let cards;
    if(owner){
      let ws={totalWorkers:'—',activeWorkers:'—',disabledWorkers:'—',workersCurrentlyLoggedIn:'—'};
      try{ws=await api('/workers/summary');}catch{}
      cards=[
        ['Revenue',money(d.revenue),'All sales'],['Gross profit',money(d.grossProfit),'Selling less purchase'],['Bills',d.billCount,'All invoices'],
        ['Units sold',d.unitsSold,'All items'],['Stock units',d.stockUnits,'On hand'],['Low stock',d.lowStockCount,'At or below reorder level'],
        ['Medicines in stock',d.medicineCount,'Live snapshot'],['Total workers',ws.totalWorkers,'In this shop'],['Active workers',ws.activeWorkers,'Can sign in'],
        ['Disabled workers',ws.disabledWorkers,'Sign-in disabled'],['Workers logged in now',ws.workersCurrentlyLoggedIn,'Live sessions'],
        ['Exchange orders',(d.exchangeOutgoing||0)+(d.exchangeIncoming||0),'Shop Network'],['Pending requests',d.exchangePending,'Awaiting response'],['Completed exchanges',d.exchangeCompleted,'Delivered stock']
      ];
    }else if(canBilling()&&canInventory()){
      cards=[['My sales revenue',money(d.revenue),'My invoices'],['My bills',d.billCount,'My invoices'],['Units sold',d.unitsSold,'My items'],['Medicines in stock',d.medicineCount,'Live snapshot'],['Stock units',d.stockUnits,'On hand'],['Low stock',d.lowStockCount,'Needs reorder']];
    }else if(canBilling()){
      cards=[['My sales revenue',money(d.revenue),'My invoices'],['My bills',d.billCount,'My invoices'],['Units sold',d.unitsSold,'My items'],['Medicines in stock',d.medicineCount,'Live snapshot'],['Stock units',d.stockUnits,'On hand']];
    }else{
      cards=[['Medicines in stock',d.medicineCount,'Live snapshot'],['Stock units',d.stockUnits,'On hand'],['Low stock',d.lowStockCount,'At or below reorder level']];
    }
    $('metricGrid').innerHTML=cards.map(([label,value,sub])=>`<article class=\"metric-card\"><span>${esc(label)}</span><strong>${esc(value)}</strong><small>${esc(sub||'')}</small></article>`).join('');
    if($('workerActivity')){
      $('workerActivity').innerHTML=d.workerActivity?.length?d.workerActivity.map(w=>`<div class=\"worker-row\"><div class=\"avatar\">${esc(String(w.name||'?').charAt(0).toUpperCase())}</div><div><strong>${esc(w.name)}</strong><small>${w.bills} bills · ${w.units} units</small></div><div class=\"worker-value\"><strong>${money(w.revenue)}</strong><small>${money(w.profit)} profit</small></div></div>`).join(''):`<div class=\"empty-state compact\">No worker activity yet</div>`;
    }
    if($('overviewBills')&&canBilling())$('overviewBills').innerHTML=d.recentBills?.length?d.recentBills.map(b=>`<div class=\"bill-row\"><div><strong>${esc(b.customerName)}</strong><small>${esc(b.billedBy)} · ${esc(b.billedByRole?.replaceAll('_',' '))} · ${esc(payLabel(b.paymentMethod))} · ${esc(b.createdAt?.replace('T',' ').slice(0,16))}</small></div><div><strong>${money(b.totalAmount)}</strong><small>${esc(b.items.map(i=>`${i.name} ×${i.quantity}`).join(', ')||'No items')}</small></div></div>`).join(''):'<div class="empty-state compact">No sales yet</div>';
  }catch(error){if($('metricGrid'))$('metricGrid').innerHTML=`<div class="empty-state">${esc(error.message)}</div>`;}
}

async function refreshMeds(render=true){
  try{
    medicines=await api('/medicines');
    if($('medicineRows'))$('medicineRows').innerHTML=medicines.map(m=>{
      const low=m.quantity<=m.reorderLevel;
      return `<tr id="medicine-row-${m.id}"><td><strong>${esc(m.name)}</strong>${m.prescriptionRequired?'<span class="rx-badge">Rx</span>':''}<small>${esc(m.brand||m.batchNumber||'')}</small></td><td>${esc(m.brand||'—')}</td><td>${m.quantity} ${low?' <span class="low-badge">Low</span>':''}</td><td>${esc(m.expiryDate||'—')}</td><td>${esc(m.rack||'—')}</td><td>${money(m.sellingPrice)}</td><td>${canInventory()?`<button type="button" class="secondary" data-edit-med="${m.id}">Edit</button> <button type="button" class="text-button" data-del-med="${m.id}">Delete</button>`:''}</td></tr>`;
    }).join('')||'<tr><td colspan="7" class="empty">No medicines added yet.</td></tr>';
    document.querySelectorAll('[data-edit-med]').forEach(b=>b.onclick=()=>editMedicine(Number(b.dataset.editMed)));
    document.querySelectorAll('[data-del-med]').forEach(b=>b.onclick=()=>deleteMedicine(Number(b.dataset.delMed)));
  }catch(error){if($('medMsg'))msg('medMsg',error.message);}
}
$('addMed')?.addEventListener('click',async()=>{});
async function addMedicine(){
  if(!canInventory()){msg('medMsg','Inventory permission is required to manage medicines.');return;}
  const payload={name:$('medName').value,brand:$('medBrand').value,batchNumber:$('batch').value,barcode:$('barcode').value,quantity:$('qty').value,reorderLevel:$('reorder').value,purchasePrice:$('purchasePrice').value,sellingPrice:$('price').value,expiryDate:$('expiry').value,rack:$('rack').value,prescriptionRequired:($('medRx')?.checked||false)};
  try{
    if(editingMedicineId){
      await api(`/medicines/${editingMedicineId}`,{method:'PUT',body:JSON.stringify(payload)});
      msg('medMsg','Medicine updated.');
    }else{
      await api('/medicines',{method:'POST',body:JSON.stringify(payload)});
      msg('medMsg','Medicine added.');
    }
    cancelMedicineEdit(true); await refreshMeds();
  }catch(error){msg('medMsg',error.message);}
}
function editMedicine(id){
  const m=medicines.find(x=>x.id===id); if(!m)return;
  editingMedicineId=id;
  $('medName').value=m.name||''; $('medBrand').value=m.brand||''; $('batch').value=m.batchNumber||''; $('barcode').value=m.barcode||'';
  $('qty').value=m.quantity??0; $('reorder').value=m.reorderLevel??5; $('purchasePrice').value=m.purchasePrice??0; $('price').value=m.sellingPrice??0;
  $('expiry').value=m.expiryDate||''; $('rack').value=m.rack||''; if($('medRx'))$('medRx').checked=!!m.prescriptionRequired;
  if($('addMed'))$('addMed').textContent='Update medicine';
  if($('cancelMedEdit'))$('cancelMedEdit').hidden=false;
  msg('medMsg',''); scrollToElement(document.querySelector('.inventory-editor')); $('medName')?.focus();
}
function cancelMedicineEdit(keepMsg=false){
  editingMedicineId=null;
  const vals={medName:'',medBrand:'',batch:'',barcode:'',qty:'0',reorder:'5',purchasePrice:'0',price:'0',expiry:'',rack:''};
  Object.entries(vals).forEach(([id,v])=>{if($(id))$(id).value=v;});
  if($('medRx'))$('medRx').checked=false;
  if($('addMed'))$('addMed').textContent='Add medicine';
  if($('cancelMedEdit'))$('cancelMedEdit').hidden=true;
  if(!keepMsg)msg('medMsg','');
}
async function deleteMedicine(id){
  const m=medicines.find(x=>x.id===id); if(!m)return;
  if(!confirm(`Delete ${m.name} from inventory?`))return;
  try{await api(`/medicines/${id}`,{method:'DELETE'}); msg('medMsg','Medicine deleted.'); if(editingMedicineId===id)cancelMedicineEdit(true); await refreshMeds();}
  catch(error){msg('medMsg',error.message);}
}

function showSuggestions(){
  const q=$('medicineSearch').value.trim().toLowerCase();
  const list=medicines.filter(m=>`${m.name||''} ${m.brand||''}`.toLowerCase().includes(q)).slice(0,8);
  const box=$('medicineSuggestions');
  if(!q){box.hidden=true;return;}
  box.hidden=false;
  box.innerHTML=list.length?list.map((m,i)=>`<button type="button" role="option\" class=\"suggestion\" data-id=\"${m.id}\" tabindex=\"${i===0?'0':'-1'}\"><div><strong>${esc(m.name)}</strong><small>${esc(m.brand||'No brand')}</small></div><div><strong>${m.quantity} available</strong><small>${money(m.sellingPrice)}</small></div></button>`).join(''):'<div class="suggestion empty">No medicines found in your shop</div>';
  box.querySelectorAll('[data-id]').forEach(b=>b.onclick=()=>addToCart(Number(b.dataset.id)));
}
function suggestionKeys(e){
  if(e.key==='Escape'){$('medicineSuggestions').hidden=true;return;}
  if(e.key==='ArrowDown'){$('medicineSuggestions').querySelector('[role=\"option\"]')?.focus();}
  if(e.key==='Enter'){const first=$('medicineSuggestions').querySelector('[data-id]');if(first){e.preventDefault();addToCart(Number(first.dataset.id));}}
}
function addToCart(id){
  const m=medicines.find(x=>x.id===id); if(!m)return;
  const existing=cart.find(x=>x.id===id); if(existing){if(existing.quantity<m.quantity)existing.quantity++;}else cart.push({id:m.id,name:m.name,brand:m.brand,quantity:1,available:m.quantity,price:Number(m.sellingPrice)||0});
  $('medicineSearch').value=''; $('medicineSuggestions').hidden=true; renderCart();
}
function renderCart(){
  $('billingCart').innerHTML=cart.length?cart.map((x,i)=>`<div class=\"cart-line\"><div><strong>${esc(x.name)}</strong><small>${esc(x.brand||'')}</small></div><div><input type=\"number\" min=\"1\" max=\"${x.available}\" value=\"${x.quantity}\" data-index=\"${i}\" aria-label=\"Quantity for ${esc(x.name)}\"></div><strong>${money(x.price*x.quantity)}</strong><button type=\"button\" data-remove=\"${i}\" aria-label=\"Remove ${esc(x.name)}\">×</button></div>`).join(''):'<div class=\"empty-state compact\">No medicines added</div>';
  $('billingCart').querySelectorAll('[data-index]').forEach(input=>input.onchange=()=>{const i=Number(input.dataset.index);const v=Math.max(1,Math.min(Number(input.value)||1,cart[i].available));cart[i].quantity=v;renderCart();});
  $('billingCart').querySelectorAll('[data-remove]').forEach(b=>b.onclick=()=>{cart.splice(Number(b.dataset.remove),1);renderCart();});
  const units=cart.reduce((n,x)=>n+x.quantity,0), total=cart.reduce((n,x)=>n+x.price*x.quantity,0);
  $('summaryItems').textContent=cart.length;$('summaryUnits').textContent=units;$('grandTotal').textContent=money(total);updateQr();
}
async function completeSale(){
  const customer=$('customerName').value.trim();
  if(!customer){msg('saleMessage','Enter customer name.');$('customerName').focus();return;}
  if(!cart.length){msg('saleMessage','Add at least one medicine.');return;}
  const button=$('completeSale');button.disabled=true;
  try{
    const receipt=await api('/sales/invoices',{method:'POST',body:JSON.stringify({customerName:customer,paymentMethod:selectedPayment,items:cart.map(x=>({medicineId:x.id,quantity:x.quantity}))})});
    msg('saleMessage',`Sale #${receipt.id} complete · ${money(receipt.totalAmount)} · ${payLabel(receipt.paymentMethod)}`);
    cart=[];$('customerName').value='';['cardNumber','cardExpiry','cardCvv'].forEach(id=>{if($(id))$(id).value='';});renderCart();await Promise.all([refreshMeds(false),refreshHistory(false),refreshOverview(false)]);
  }catch(error){msg('saleMessage',error.message);}finally{button.disabled=false;}
}

function filterInventory(){
  const q=$('inventorySearch').value.trim().toLowerCase(), rows=medicines.filter(m=>`${m.name||''} ${m.brand||''}`.toLowerCase().includes(q));
  const box=$('inventorySearchResults');
  if(!$('inventorySearch').value.trim()){box.hidden=true;return;}
  box.hidden=false;box.innerHTML=rows.length?rows.map(m=>`<button type=\"button\" data-med=\"${m.id}\"><strong>${esc(m.name)}</strong><small>${esc(m.brand||'')} · ${m.quantity} available · ${money(m.sellingPrice)}</small></button>`).join(''):'<div class="empty-state compact">No matching medicines</div>';
  box.querySelectorAll('[data-med]').forEach(b=>b.onclick=()=>{$('inventorySearch').value='';box.hidden=true;scrollToElement($(`medicine-row-${b.dataset.med}`),'center');});
}
async function refreshHistory(){
  try{
    salesHistory=await api('/sales/invoices');
    $('salesHistory').innerHTML=salesHistory.length?salesHistory.map(b=>`<article class=\"history-card\"><div class=\"history-top\"><div><span>INVOICE #${b.id}</span><h2>${esc(b.customerName)}</h2></div><div class=\"history-total\"><strong>${money(b.totalAmount)}</strong><small>${esc(b.createdAt?.replace('T',' ').slice(0,16))}</small></div></div><div class=\"history-meta\"><span>Billed by ${esc(b.billedBy)}</span><span>Paid via ${esc(payLabel(b.paymentMethod))}</span>${current.role==='SHOP_OWNER'?`<span>${esc(b.billedByRole?.replaceAll('_',' '))}</span>`:''}</div><div class=\"history-items\">${b.items.map(i=>`<div><strong>${esc(i.name)}</strong><small>${esc(i.brand||'')} × ${i.quantity}</small></div><strong>${money(i.lineTotal)}</strong>`).join('')}</div></article>`).join(''):'<div class="empty-state">No sales recorded yet</div>';
  }catch(error){if($('salesHistory'))$('salesHistory').innerHTML=`<div class="empty-state">${esc(error.message)}</div>`;}
}

function fmtMinutes(m){m=Number(m||0); if(m<60)return m+' min'; const h=Math.floor(m/60),min=m%60; return h+'h'+(min?' '+min+'m':'');}
function activityLabel(a){return ({LOGIN:'Signed in',LOGOUT:'Signed out',CREATE_INVOICE:'Created invoice',ADD_MEDICINE:'Added medicine',UPDATE_MEDICINE:'Updated medicine',DELETE_MEDICINE:'Deleted medicine',CREATE_WORKER:'Created worker',EDIT_WORKER:'Edited worker',ACCOUNT_ENABLED:'Account enabled',ACCOUNT_DISABLED:'Account disabled',PASSWORD_RESET:'Password reset'})[a]||String(a||'').replaceAll('_',' ');}
function metricCards(elId,cards){const el=$(elId); if(!el)return; el.innerHTML=cards.map(([l,v])=>`<article class="metric-card"><span>${esc(l)}</span><strong>${esc(v)}</strong></article>`).join('');}

async function loadWorkers(){
  if(!isOwner())return;
  try{
    workersCache=await api('/workers');
    renderWorkers();
    await loadWorkerSummary();
    ['attWorker','actWorker'].forEach(id=>{
      const sel=$(id); if(!sel)return; const cur=sel.value;
      sel.innerHTML=`<option value="">All workers</option>`+workersCache.map(w=>`<option value="${w.id}">${esc(w.fullName)} (${esc(w.username)})</option>`).join('');
      sel.value=cur;
    });
  }catch(error){if($('workerRows'))$('workerRows').innerHTML=`<tr><td colspan="11" class="empty">${esc(error.message)}</td></tr>`;}
}
async function loadWorkerSummary(){
  try{const s=await api('/workers/summary'); metricCards('workerSummaryCards',[['Total workers',s.totalWorkers],['Active workers',s.activeWorkers],['Disabled workers',s.disabledWorkers],['Workers logged in now',s.workersCurrentlyLoggedIn]]);}catch{}
}
function renderWorkers(){
  const box=$('workerRows'); if(!box)return;
  box.innerHTML=workersCache.length?workersCache.map(w=>`<tr><td><strong>${esc(w.fullName)}</strong><small>${w.currentlyLoggedIn?'<span class="online-dot"></span> Online now':esc(w.currentActivity||'')}</small></td><td>${esc(w.username)}</td><td>${esc(w.email||'—')}</td><td>${esc(w.phone||'—')}</td><td>${esc(w.permissionLabel||w.permission||'—')}</td><td><span class="status-pill ${w.active?'on':'off'}">${w.active?'Active':'Disabled'}</span></td><td>${esc(fmtDate(w.lastLoginAt))}</td><td>${esc(fmtDate(w.lastLogoutAt))}</td><td>${esc(w.currentActivity||'—')}</td><td>${w.totalSessions??0}</td><td class="worker-actions"><button type="button" class="secondary" data-wedit="${w.id}">Edit</button><button type="button" class="secondary" data-wtoggle="${w.id}" data-active="${!w.active}">${w.active?'Disable':'Enable'}</button><button type="button" class="secondary" data-wreset="${w.id}">Reset password</button><button type="button" class="text-button" data-watt="${w.id}">Attendance</button><button type="button" class="text-button" data-wact="${w.id}">Activity</button></td></tr>`).join(''):'<tr><td colspan="11" class="empty">No workers yet. Add your first worker using the form above.</td></tr>';
  box.querySelectorAll('[data-wedit]').forEach(b=>b.onclick=()=>fillWorkerForm(workersCache.find(w=>String(w.id)===b.dataset.wedit)));
  box.querySelectorAll('[data-wtoggle]').forEach(b=>b.onclick=()=>toggleWorker(Number(b.dataset.wtoggle),b.dataset.active==='true'));
  box.querySelectorAll('[data-wreset]').forEach(b=>b.onclick=()=>{const w=workersCache.find(x=>String(x.id)===b.dataset.wreset); if(w)openResetPanel(w);});
  box.querySelectorAll('[data-watt]').forEach(b=>b.onclick=()=>{if($('attWorker'))$('attWorker').value=b.dataset.watt; showView('attendance');});
  box.querySelectorAll('[data-wact]').forEach(b=>b.onclick=()=>{if($('actWorker'))$('actWorker').value=b.dataset.wact; showView('activity');});
}
function setWorkerPasswordLabels(editing){
  const pl=$('workerPasswordLabel'),cl=$('workerConfirmLabel');
  if(pl&&pl.firstChild)pl.firstChild.textContent=editing?'Password (leave blank to keep current) ':'Password * ';
  if(cl&&cl.firstChild)cl.firstChild.textContent=editing?'Confirm new password (if changing) ':'Confirm password * ';
}
function fillWorkerForm(w){
  if(!w)return;
  editingWorkerId=w.id;
  $('workerName').value=w.fullName||''; $('workerUsername').value=w.username||''; $('workerEmail').value=w.email||''; $('workerPhone').value=w.phone||'';
  $('workerPermission').value=w.permission||'BILLING';
  $('workerPassword').value=''; $('workerConfirm').value=''; $('workerPassword').required=false; $('workerConfirm').required=false;
  setWorkerPasswordLabels(true);
  $('workerFormTitle').textContent='Edit worker';
  $('workerSubmitBtn').textContent='Save changes';
  $('workerCancelEdit').hidden=false;
  msg('workerMsg','');
  scrollToElement($('workerForm')); $('workerName')?.focus();
}
function resetWorkerForm(){
  editingWorkerId=null;
  if($('workerForm'))$('workerForm').reset();
  if($('workerPermission'))$('workerPermission').value='BILLING';
  if($('workerPassword')){$('workerPassword').value='';$('workerPassword').required=true;}
  if($('workerConfirm')){$('workerConfirm').value='';$('workerConfirm').required=true;}
  setWorkerPasswordLabels(false);
  if($('workerFormTitle'))$('workerFormTitle').textContent='Add worker';
  if($('workerSubmitBtn'))$('workerSubmitBtn').textContent='Create worker';
  if($('workerCancelEdit'))$('workerCancelEdit').hidden=true;
  msg('workerMsg','');
}
async function submitWorkerForm(e){
  e.preventDefault();
  if(!isOwner())return;
  const body={fullName:$('workerName').value.trim(),username:$('workerUsername').value.trim(),email:$('workerEmail').value.trim(),phone:$('workerPhone').value.trim(),permission:$('workerPermission').value};
  const pw=$('workerPassword').value, cf=$('workerConfirm').value;
  try{
    let doneMessage;
    if(editingWorkerId){
      if(pw||cf){
        if(pw.length<8)throw new Error('Password must be at least 8 characters');
        if(pw!==cf)throw new Error('Passwords do not match');
        await api(`/workers/${editingWorkerId}/reset-password`,{method:'POST',body:JSON.stringify({password:pw,confirmPassword:cf})});
      }
      await api(`/workers/${editingWorkerId}`,{method:'PUT',body:JSON.stringify(body)});
      doneMessage='Worker updated.';
    }else{
      if(pw.length<8)throw new Error('Password must be at least 8 characters');
      if(pw!==cf)throw new Error('Passwords do not match');
      body.password=pw; body.confirmPassword=cf;
      await api('/workers',{method:'POST',body:JSON.stringify(body)});
      doneMessage='Worker created. They can now sign in with their username and password.';
    }
    resetWorkerForm(); msg('workerMsg',doneMessage);
    await loadWorkers();
  }catch(error){msg('workerMsg',error.message);}
}
async function toggleWorker(id,active){
  const w=workersCache.find(x=>x.id===id);
  if(!confirm(`${active?'Enable':'Disable'} ${w?w.fullName:'this worker'}?`))return;
  try{await api(`/workers/${id}/status`,{method:'PATCH',body:JSON.stringify({active})}); msg('workerMsg',active?'Worker enabled.':'Worker disabled. They can no longer sign in.'); await loadWorkers();}
  catch(error){msg('workerMsg',error.message);}
}
function openResetPanel(w){
  resetWorkerId=w.id;
  $('resetWorkerName').textContent=`${w.fullName} (${w.username})`;
  $('workerResetPanel').hidden=false;
  $('resetPassword').value=''; $('resetConfirm').value=''; msg('resetMsg','');
  scrollToElement($('workerResetPanel')); $('resetPassword')?.focus();
}
async function submitResetPassword(){
  if(!resetWorkerId)return;
  const pw=$('resetPassword').value, cf=$('resetConfirm').value;
  if(pw.length<8){msg('resetMsg','Password must be at least 8 characters');return;}
  if(pw!==cf){msg('resetMsg','Passwords do not match');return;}
  try{const d=await api(`/workers/${resetWorkerId}/reset-password`,{method:'POST',body:JSON.stringify({password:pw,confirmPassword:cf})}); msg('resetMsg',d.message); $('resetPassword').value=''; $('resetConfirm').value=''; await loadWorkers();}
  catch(error){msg('resetMsg',error.message);}
}

async function loadAttendance(){
  try{
    const range=$('attRange')?.value||'last30';
    const qs=new URLSearchParams({range});
    if(range==='custom'){qs.set('from',$('attFrom')?.value||''); qs.set('to',$('attTo')?.value||'');}
    let sessions=[];
    if(isOwner()){
      const wid=$('attWorker')?.value||'';
      if(wid)qs.set('workerId',wid);
      const d=await api('/workers/attendance?'+qs.toString());
      sessions=d.items||[];
      metricCards('attSummary',[['Sessions in period',d.totalSessions],['Total active time',fmtMinutes(d.totalActiveMinutes)],['Workers present',d.workersPresent||0]]);
    }else{
      const d=await api('/workers/me/attendance?'+qs.toString());
      sessions=d.items||[];
      const s=d.summary||{};
      metricCards('attSummary',[['Total sessions',s.totalSessions??0],['Days present',s.daysPresent??0],['Active time',fmtMinutes(s.totalActiveMinutes)],['Logged in now',s.currentlyLoggedIn?'Yes':'No']]);
    }
    $('attendanceList').innerHTML=sessions.length?sessions.map(a=>`<article class="history-card"><div class="history-top"><div><span>${esc(a.workerName||'')}</span><h2>${esc(fmtDate(a.loginAt))}</h2></div><div class="history-total"><strong>${statusBadge(a.status)}</strong><small>${a.currentlyLoggedIn?'Currently logged in':''}</small></div></div><div class="history-meta"><span>Logout ${esc(fmtDate(a.logoutAt))}</span><span>Active ${fmtMinutes(a.activeMinutes)}</span></div></article>`).join(''):'<div class="empty-state compact">No attendance records in this period</div>';
  }catch(error){if($('attendanceList'))$('attendanceList').innerHTML=`<div class="empty-state">${esc(error.message)}</div>`;}
}

async function loadActivity(){
  if(!isOwner())return;
  try{
    const wid=$('actWorker')?.value||'', range=$('actRange')?.value||'last7';
    const d=wid?await api(`/workers/${wid}/activity?range=${encodeURIComponent(range)}`):await api(`/workers/activity?range=${encodeURIComponent(range)}`);
    const items=d.items||[];
    $('activityList').innerHTML=items.length?items.map(a=>`<article class="history-card"><div class="history-top"><div><span>${esc(a.workerName||a.username||'')}</span><h2>${esc(activityLabel(a.action))}</h2></div><div class="history-total"><small>${esc(fmtDate(a.createdAt))}</small></div></div><div class="history-meta"><span>${esc(a.detail||'')}</span></div></article>`).join(''):'<div class="empty-state compact">No worker activity in this period</div>';
  }catch(error){if($('activityList'))$('activityList').innerHTML=`<div class="empty-state">${esc(error.message)}</div>`;}
}

async function loadProfile(){
  try{
    const me=await api('/workers/me');
    if($('profileHeading'))$('profileHeading').textContent=isOwner()?'Profile':'My Profile';
    if($('profilePanel')){
      const rows=[['Full name',me.name],['Username',me.username],['Email',me.email||'Not provided'],['Phone',me.phone||'Not provided'],['Shop',me.shopName||'—'],['Role / permissions',isOwner()?'Shop Owner':me.workerPermissionLabel],['Password','Set (hidden)'],['Last login',fmtDate(me.lastLoginAt)],['Last logout',fmtDate(me.lastLogoutAt)]];
      $('profilePanel').innerHTML=rows.map(([k,v])=>`<div><span>${esc(k)}</span><strong>${esc(v||'—')}</strong></div>`).join('');
    }
    const att=await api('/workers/me/attendance?range=last30').catch(()=>null);
    if(att){const s=att.summary||{}; metricCards('profileAttendance',[['Sessions (last 30 days)',(att.items||[]).length],['Days present',s.daysPresent??0],['Active time',fmtMinutes(s.totalActiveMinutes)],['Logged in now',s.currentlyLoggedIn?'Yes':'No']]);}
    const act=await api('/workers/me/activity?range=last30').catch(()=>({items:[]}));
    if($('profileActivityList')){
      const items=(act.items||[]).slice(0,8);
      $('profileActivityList').innerHTML=items.length?items.map(a=>`<article class="history-card"><div class="history-top"><div><span>${esc(activityLabel(a.action))}</span><h2>${esc(fmtDate(a.createdAt))}</h2></div></div><div class="history-meta"><span>${esc(a.detail||'')}</span></div></article>`).join(''):'<div class="empty-state compact">No recent activity</div>';
    }
  }catch(error){if($('profilePanel'))$('profilePanel').innerHTML=`<div class="empty-state">${esc(error.message)}</div>`;}
}

async function loadSettings(){
  if(!isOwner())return;
  await loadShopInfo();
}
async function saveShopSettings(e){
  e.preventDefault();
  try{
    const upiId=$('setShopUpiId')?$('setShopUpiId').value.trim():'';
    const bankDetails=$('setShopBankDetails')?$('setShopBankDetails').value.trim():'';
    const body={
      name:$('setShopName').value.trim(),
      phone:$('setShopPhone').value.trim(),
      address:$('setShopAddress').value.trim(),
      upiId:upiId,
      upiQr:shopUpiQr||'',
      bankDetails:bankDetails
    };
    const s=await api(`/shops/${current.shopId}`,{method:'PATCH',body:JSON.stringify(body)});
    current.shopName=s.name;
    shopUpiId=s.upiId||'';
    shopUpiQr=s.upiQr||'';
    if($('setShopUpiId'))$('setShopUpiId').value=shopUpiId;
    if($('setShopUpiPreview')){$('setShopUpiPreview').src=shopUpiQr;$('setShopUpiPreview').hidden=!shopUpiQr;}
    $('workspaceRole').textContent=`${permLabel()}${current.shopName?' · '+current.shopName:''}`;
    msg('shopSettingsMsg','Shop settings saved.');
    updateQr();
    loadPublicShops();
  }catch(error){msg('shopSettingsMsg',error.message);}
}

async function refreshShops(){
  try{const rows=await api('/shops');$('shopRows').innerHTML=rows.map(s=>`<tr><td>${esc(s.name)} (#${s.id})</td><td>${esc(s.licenseNumber)}</td><td>${esc(s.address)}</td><td>${esc(s.phone||'—')}</td><td>${s.verified?'Verified':'Pending'}</td><td><button class=\"secondary\" type=\"button\" data-verify=\"${s.id}\" data-value=\"${!s.verified}\">${s.verified?'Unverify':'Verify'}</button></td></tr>`).join('')||'<tr><td colspan=\"6\" class=\"empty\">No shops registered.</td></tr>';
    $('shopRows').querySelectorAll('[data-verify]').forEach(b=>b.onclick=()=>verifyShop(Number(b.dataset.verify),b.dataset.value==='true'));
  }catch(error){if($('shopRows'))$('shopRows').innerHTML=`<tr><td colspan=\"6\" class=\"empty\">${esc(error.message)}</td></tr>`;}
}
async function verifyShop(id,value){try{await api(`/shops/${id}/verify`,{method:'PATCH',body:JSON.stringify({verified:value})});await refreshShops();await loadPublicShops();}catch(error){alert(error.message);}}
function bindAdminEvents(){
  $('adminShopForm')?.addEventListener('submit',async e=>{e.preventDefault();try{const d=await api('/admin/shops',{method:'POST',body:JSON.stringify({shopName:$('adminShopName').value,fullName:$('adminOwnerName').value,username:$('adminOwnerUsername').value,password:$('adminOwnerPassword').value,licenseNumber:$('adminLicense').value,phone:$('adminPhone').value,address:$('adminAddress').value})});msg('adminShopMsg',d.message);e.currentTarget.reset();await refreshShops();}catch(error){msg('adminShopMsg',error.message);}});
  $('adminAccountForm')?.addEventListener('submit',async e=>{e.preventDefault();try{const d=await api('/admin/admins',{method:'POST',body:JSON.stringify({fullName:$('adminFullName').value,username:$('adminUsername').value,password:$('adminPassword').value})});msg('adminAccountMsg',d.message);e.currentTarget.reset();}catch(error){msg('adminAccountMsg',error.message);}});
  $('refreshShops')?.addEventListener('click',refreshShops);
}
$('workspaceLogout').onclick=async()=>{try{await api('/auth/logout',{method:'POST'});}catch{}setUser(null);closeWorkspace();openAuth('login');};
if($('notifBtn'))$('notifBtn').onclick=async()=>{const p=$('notifPanel');p.hidden=!p.hidden;if(!p.hidden){await refreshNotifications();renderNotifications();}};
if($('notifReadAll'))$('notifReadAll').onclick=async()=>{try{await api('/network/notifications/read-all',{method:'PUT'});}catch{}await refreshNotifications();renderNotifications();};
setInterval(()=>{if(current&&current.role==='SHOP_OWNER')refreshNotifications(true);},30000);
setInterval(()=>{if(current&&current.role==='SHOP_WORKER')api('/auth/heartbeat',{method:'POST'}).catch(()=>{});},60000);

refreshMe();loadPublicShops();
