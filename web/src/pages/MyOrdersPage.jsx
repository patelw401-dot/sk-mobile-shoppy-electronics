import React, { useState, useEffect } from 'react';
import { isPayOnDelivery } from '../codEligibility';
import RazorpayPilot from '../components/RazorpayPilot';
import {RewardHistory} from '../components/NewYearRewardSync';
const NEW_YEAR_REWARDS_CUSTOMER_VISIBLE = false;
import { collection, query, where, onSnapshot } from 'firebase/firestore';
import { db } from '../firebase';
const timestamp = v => typeof v?.toMillis === 'function' ? v.toMillis() : (typeof v === 'string' ? (Date.parse(v)||Number(v)||0) : Number(v)||0);
import { 
  fetchCustomerOrders, 
  cancelCustomerOrder, 
  signInWithGooglePopup,
  DEFAULT_SHOP_INFO,
  formatShopInfo
} from '../firebase';
import { 
  Package, 
  Clock, 
  CheckCircle2, 
  AlertCircle, 
  XCircle, 
  RefreshCw, 
  Phone, 
  MapPin, 
  ArrowLeft,
  Truck,
  User,
  ShoppingBag
} from 'lucide-react';

function CustomerOrderItemThumbnail({ src, alt }) {
  const [failed, setFailed] = useState(false);
  if (src && !failed) {
    return (
      <img
        src={src}
        alt={alt || 'Product'}
        onError={() => setFailed(true)}
        className="w-10 h-10 rounded-lg object-cover bg-[#1C1C1C] border border-[#262626] shrink-0"
      />
    );
  }
  return (
    <div className="w-10 h-10 rounded-lg bg-[#1C1C1C] border border-[#262626] flex items-center justify-center text-[#D4AF37] shrink-0">
      <ShoppingBag size={16} />
    </div>
  );
}

export default function MyOrdersPage({ currentUser, setActivePage, onShowToast, shopInfo = DEFAULT_SHOP_INFO, products = [], initialTab = 'orders' }) {
  const info = formatShopInfo(shopInfo);
  const [orders, setOrders] = useState([]);
  const [repairs, setRepairs] = useState([]);
  const [repairError,setRepairError]=useState(false);
  const [repairLoading,setRepairLoading]=useState(true);
  const [historyTab,setHistoryTab]=useState(initialTab);
  const [refreshKey,setRefreshKey]=useState(0);
  const [isLoading, setIsLoading] = useState(true);
  const [loadFailed, setLoadFailed] = useState(false);
  const [cancellingId, setCancellingId] = useState(null);

  const resolveItemImage = (it) => {
    const direct = (it?.imageUrl || it?.primaryImage || it?.image || (Array.isArray(it?.images) && it.images[0]) || '').trim();
    if (direct) return direct;
    if (!Array.isArray(products) || products.length === 0) return '';
    const itemId = (it?.id || '').trim();
    const itemName = (it?.name || '').trim().toLowerCase();
    const match = products.find((p) => {
      if (!p) return false;
      if (itemId && p.id === itemId) return true;
      if (itemName && (p.name || '').trim().toLowerCase() === itemName) return true;
      return false;
    });
    if (!match) return '';
    return (match.imageUrl || match.primaryImage || match.image || (Array.isArray(match.images) && match.images[0]) || '').trim();
  };

  const loadOrders = () => setRefreshKey(n=>n+1);
  useEffect(() => {
    setOrders([]);setRepairs([]);setLoadFailed(false);setRepairError(false);
    setIsLoading(true);setRepairLoading(true);
    if (!currentUser?.uid) return;
    let active=true;
    const byNewest = (a,b)=>timestamp(b.createdAt||b.timestamp||b.bookingTimestamp)-timestamp(a.createdAt||a.timestamp||a.bookingTimestamp);
    const listen=(name,receive,loading,failed)=>onSnapshot(query(collection(db,name),where('customerId','==',currentUser.uid)),s=>{
      if(active){receive(s.docs.map(d=>({...d.data(),id:d.id})).sort(byNewest));loading(false);failed(false);}
    },()=>{if(active){receive([]);loading(false);failed(true);}});
    const stop1=listen('orders',setOrders,setIsLoading,setLoadFailed);
    const stop2=listen('repairBookings',setRepairs,setRepairLoading,setRepairError);
    return()=>{active=false;stop1();stop2();};
  },[currentUser?.uid,refreshKey]);

  const handleCancelOrder = async (orderId) => {
    const warning = isPayOnDelivery(orders.find(order => order.id === orderId))
      ? ' Future orders on this account will require online payment. You will no longer be able to pay at delivery.' : '';
    if (!window.confirm(`Are you sure you want to cancel order #${orderId}?` + warning)) return;
    setCancellingId(orderId);
    try {
      await cancelCustomerOrder(orderId, currentUser, 'Cancelled by customer via portal');
      onShowToast?.(`Order #${orderId} was cancelled.`, 'info');
      loadOrders();
    } catch (err) {
      console.error('Cancellation error:', err);
      onShowToast?.(err.message || 'Failed to cancel order.', 'error');
    } finally {
      setCancellingId(null);
    }
  };

  const getStatusBadge = (status) => {
    switch (status) {
      case 'Pending':
      case 'Order Placed':
        return <span className="px-2.5 py-0.5 rounded-full bg-amber-500/20 text-amber-300 font-bold border border-amber-500/30 text-[11px]">Pending</span>;
      case 'Order Confirmed':
      case 'Confirmed':
        return <span className="px-2.5 py-0.5 rounded-full bg-blue-500/20 text-blue-300 font-bold border border-blue-500/30 text-[11px]">Confirmed</span>;
      case 'Preparing':
      case 'Packed':
      case 'Processing':
        return <span className="px-2.5 py-0.5 rounded-full bg-purple-500/20 text-purple-300 font-bold border border-purple-500/30 text-[11px]" >{status === 'Processing' ? 'Processing' : status}</span>;
      case 'Out for Delivery':
      case 'Shipped':
        return <span className="px-2.5 py-0.5 rounded-full bg-cyan-500/20 text-cyan-300 font-bold border border-cyan-500/30 text-[11px]" >{status}</span>;
      case 'Delivered':
        return <span className="px-2.5 py-0.5 rounded-full bg-emerald-500/20 text-emerald-300 font-bold border border-emerald-500/30 text-[11px]">Delivered</span>;
      case 'Cancelled':
        return <span className="px-2.5 py-0.5 rounded-full bg-red-500/20 text-red-300 font-bold border border-red-500/30 text-[11px]">Cancelled</span>;
      default:
        return <span className="px-2.5 py-0.5 rounded-full bg-gray-500/20 text-gray-300 font-bold border border-gray-500/30 text-[11px]">{status || 'Submitted'}</span>;
    }
  };

  if (!currentUser) {
    return (
      <div className="container py-16">
        <div className="max-w-md mx-auto text-center bg-[#141414] border border-[#222222] rounded-2xl p-8 sm:p-12 space-y-6">
          <div className="w-16 h-16 rounded-full bg-[#1F1F1F] text-[#D4AF37] flex items-center justify-center mx-auto">
            <User size={32} />
          </div>
          <div className="space-y-2">
            <h2 className="text-xl font-black text-white">Sign In to View Your Orders</h2>
            <p className="text-xs text-gray-400 leading-relaxed">
              Log in with your customer account to check order status, delivery progress, and past receipts.
            </p>
          </div>
          <button
            onClick={() => signInWithGooglePopup()}
            className="gold-btn w-full !py-3 !text-xs font-bold"
          >
            <span>Sign In with Google</span>
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="container py-8 space-y-8">
      <RazorpayPilot key={currentUser.uid} uid={currentUser.uid} onComplete={()=>loadOrders()}/>
      {NEW_YEAR_REWARDS_CUSTOMER_VISIBLE&&<RewardHistory key={currentUser.uid} uid={currentUser.uid} products={products}/> }
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between pb-4 border-b border-[#222222] gap-4">
        <div>
          <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-[#D4AF37] mb-1">
            <Package size={14} />
            <span>Order History</span>
          </div>
          <h1 className="text-2xl sm:text-3xl font-black text-white">
            My Orders{!isLoading && !loadFailed && ` (${orders.length})`}
          </h1>
          <p className="text-xs text-gray-400 mt-0.5">
            Account: <strong>{currentUser.email}</strong>
          </p>
        </div>

        <div className="flex items-center gap-3">
          <button
            onClick={loadOrders}
            disabled={historyTab==='repairs'?repairLoading:isLoading}
            className="py-2 px-3 rounded-xl bg-[#1C1C1C] hover:bg-[#262626] border border-[#333333] text-xs font-semibold text-gray-300 hover:text-white transition flex items-center gap-1.5"
          >
            <RefreshCw size={13} className={isLoading ? 'animate-spin text-[#D4AF37]' : ''} />
            <span>Refresh</span>
          </button>
          <button
            onClick={() => setActivePage('products')}
            className="gold-btn !text-xs !py-2 !px-3.5 flex items-center gap-1.5 font-bold"
          >
            <ShoppingBag size={14} />
            <span>Shop More</span>
          </button>
        </div>
      </div>

      <div className="flex gap-3"><button className={historyTab==='orders'?'gold-btn':'outline-gold-btn'} onClick={()=>setHistoryTab('orders')}>Orders ({orders.length})</button><button className={historyTab==='repairs'?'gold-btn':'outline-gold-btn'} onClick={()=>setHistoryTab('repairs')}>Repairs ({repairs.length})</button></div>
      {historyTab==='repairs' ? <section className="space-y-3">{repairLoading?<p>Loading repair history…</p>:repairError?<p role="alert">Could not load repair history. Use Refresh to try again.</p>:!repairs.length?<p>No repair bookings yet.</p>:repairs.map(r=><article key={r.id} className="border border-[#333] bg-[#141414] rounded-xl p-3 space-y-1"><div className="flex flex-wrap justify-between gap-2"><h2 className="font-bold">{r.brand} {r.model}</h2>{getStatusBadge(r.repairStatus||r.status)}</div><p className="text-sm">{r.problem}</p><p className="text-xs text-gray-400">Booking #{r.id}</p>{timestamp(r.createdAt||r.timestamp)>0&&<p className="text-xs text-gray-400">{new Date(timestamp(r.createdAt||r.timestamp)).toLocaleString('en-IN')}</p>}<p className="text-xs">{r.pickupRequired?'Doorstep pickup':'Store visit'} {r.preferredSlot||r.preferredDate||''}</p></article>)}</section> : isLoading ? (
        <div className="text-center py-16 text-xs text-gray-400 flex items-center justify-center gap-2">
          <RefreshCw size={16} className="animate-spin text-[#D4AF37]" />
          <span>Fetching your store orders...</span>
        </div>
      ) : loadFailed ? (
        <p role="alert">Could not load your order history. Use Refresh to try again.</p>
      ) : orders.length === 0 ? (
        <div className="text-center py-16 bg-[#141414] rounded-2xl border border-[#222222] space-y-4 max-w-lg mx-auto p-8">
          <Package size={40} className="text-gray-500 mx-auto" />
          <h3 className="text-lg font-bold text-white">No Orders Found Yet</h3>
          <p className="text-xs text-gray-400 leading-relaxed">
            You haven't placed any store orders yet. Browse our smartphones and original accessories.
          </p>
          <button
            onClick={() => setActivePage('products')}
            className="gold-btn !text-xs !py-2.5 !px-5 inline-flex items-center gap-2 font-bold"
          >
            <span>Start Shopping</span>
          </button>
        </div>
      ) : (
        <div className="space-y-3">
          {orders.map((ord) => {
            const formattedDate = timestamp(ord.createdAt||ord.timestamp) ? new Date(timestamp(ord.createdAt||ord.timestamp)).toLocaleString('en-IN') : 'Date unavailable';

            const canCancel = ['Pending','Order Placed'].includes(ord.orderStatus || ord.status);

            return (
              <div 
                key={ord.id}
                className="bg-[#141414] border border-[#262626] rounded-xl p-3 sm:p-4 space-y-2 transition hover:border-[#333333]"
              >
                {/* Top Info Bar */}
                <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#222222] pb-3">
                  <div>
                    <span className="text-[10px] text-gray-500 uppercase font-bold block">Order ID</span>
                    <span className="text-sm font-black text-[#D4AF37] font-mono">#{ord.id}</span>
                  </div>
                  <div>
                    <span className="text-[10px] text-gray-500 uppercase font-bold block">Placed On</span>
                    <span className="text-xs text-gray-300">{formattedDate}</span>
                  </div>
                  <div>
                    <span className="text-[10px] text-gray-500 uppercase font-bold block">Fulfillment</span>
                    <span className="text-xs text-gray-300">{ord.deliveryMethod || ord.deliveryType || 'Store Pickup'}</span>
                  </div>
                  <div>
                    <span className="text-[10px] text-gray-500 uppercase font-bold block">Total Amount</span>
                    <span className="text-sm font-black text-white">₹{ord.total?.toLocaleString('en-IN')}</span>
                  </div>
                  <div>
                    <span className="text-[10px] text-gray-500 uppercase font-bold block mb-0.5">Status</span>
                    {getStatusBadge(ord.orderStatus || ord.status)}
                  </div>
                </div>

                {ord.estimatedDeliveryDate && <p className="text-xs text-amber-300">Estimated delivery: {String(ord.estimatedDeliveryDate)}</p>}
                {/* Items List */}
                <div className="space-y-2">
                  <span className="text-[11px] font-bold text-gray-400 uppercase tracking-wider block">
                    Items in this Order
                  </span>
                  <div className="divide-y divide-[#1C1C1C]">
                    {ord.items?.map((it, i) => (
                      <div key={i} className="py-2 flex items-center justify-between gap-3 text-xs">
                        <div className="flex items-center gap-3 min-w-0">
                          <CustomerOrderItemThumbnail src={resolveItemImage(it)} alt={it.name} />
                          <div className="min-w-0">
                            <span className="text-white font-bold block truncate">{it.name}</span>
                            <span className="text-[11px] text-gray-500">
                              Qty: {it.quantity} × ₹{(it.price || 0).toLocaleString('en-IN')}
                            </span>
                          </div>
                        </div>
                        <span className="font-bold text-gray-200 shrink-0">
                          ₹{((it.price || 0) * (it.quantity || 1)).toLocaleString('en-IN')}
                        </span>
                      </div>
                    ))}
                  </div>
                </div>

                {/* Footer Controls & Cancellation */}
                <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-[#222222] text-xs">
                  <div className="text-gray-400 text-[11px]">
                    <strong>Delivery Address:</strong> {ord.address}, {ord.city} ({ord.pinCode || ord.pincode}) • Phone: {ord.phone}
                  </div>

                  <div className="flex items-center gap-2">
                    <a
                      href={`tel:${info.dialPhone}`}
                      className="px-3 py-1.5 rounded-lg bg-[#222222] hover:bg-[#2A2A2A] text-gray-300 hover:text-white transition flex items-center gap-1.5 text-xs"
                    >
                      <Phone size={12} />
                      <span>Inquire: {info.phoneNumber}</span>
                    </a>

                    {canCancel && (
                      <button
                        onClick={() => handleCancelOrder(ord.id)}
                        disabled={cancellingId === ord.id}
                        className="px-3 py-1.5 rounded-lg bg-red-500/10 hover:bg-red-500/20 text-red-400 border border-red-500/30 text-xs font-semibold transition"
                      >
                        {cancellingId === ord.id ? 'Cancelling...' : 'Cancel Order'}
                      </button>
                    )}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
