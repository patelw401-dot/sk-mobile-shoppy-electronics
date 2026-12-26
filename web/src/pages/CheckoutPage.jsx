import CustomerOrderItemThumbnail from '../components/CustomerOrderItemThumbnail.jsx';
import { deliveryChoices } from '../deliveryChoices.js';
import React, { useState, useRef, useEffect } from 'react';
import { doc, onSnapshot } from 'firebase/firestore';
import { db, customerCodAllowed } from '../firebase';
import { canPayAtDelivery } from '../codEligibility';
import {reserveDelivery, blockNewOrder} from '../deliveryRetry.js';
import { deliveryQuote, priceReviewRequired } from '../deliveryQuote';
import RazorpayPilot, {pendingPayment} from '../components/RazorpayPilot';
import { 
  createCustomerOrderInFirestore, 
  signInWithGooglePopup,
  DEFAULT_SHOP_INFO,
  formatShopInfo
} from '../firebase';
import { 
  CheckCircle2, 
  AlertCircle, 
  Lock, 
  ShieldCheck, 
  ArrowLeft, 
  ShoppingBag, 
  Phone, 
  MapPin, 
  Truck, 
  CreditCard, 
  Sparkles,
  User,
  ArrowRight
} from 'lucide-react';

export default function CheckoutPage({ 
  cart, 
  products = [],
  cataloguePending = false,
  invalidCart = false,
  currentUser, 
  onClearCart, 
  setActivePage, 
  onShowToast,
  shopInfo = DEFAULT_SHOP_INFO
}) {
  const info = formatShopInfo(shopInfo);
  const choices = deliveryChoices(info);
  const [formData, setFormData] = useState({
    customerName: currentUser?.displayName || '',
    phone: '',
    alternatePhone: '',
    address: '',
    city: 'Udgir',
    state: 'Maharashtra',
    pincode: info.pincode || '413517',
    deliveryType: choices[0] || '',
    paymentMethod: 'Cash on Delivery (COD)',
    notes: ''
  });

  const uid = currentUser?.uid;
  const [eligibility, setEligibility] = useState(null);
  const [codAttempt, setCodAttempt] = useState(0);
  const retryCod = () => { setEligibility(null); setCodAttempt(n => n + 1); };
  useEffect(() => {
    setEligibility(null);
    if (!uid || info.codEnabled !== true) return;
    let active = true;
    const timeout = setTimeout(() => {
      active = false;
      setEligibility({uid, error: true});
    }, 12000);
    customerCodAllowed(uid).then(allowed => {
      if (active) setEligibility({uid, allowed});
    }).catch(() => {
      if (active) setEligibility({uid, error: true});
    }).finally(() => clearTimeout(timeout));
    return () => { active = false; clearTimeout(timeout); };
  }, [uid, info.codEnabled, codAttempt]);
  const codEnabled = canPayAtDelivery(info.codEnabled, uid, eligibility);
  const validDelivery = choices.includes(formData.deliveryType);
  const onlineEnabled = info.onlinePaymentEnabled === true;
  const deliveryQr = codEnabled && info.upiEnabled === true;
  const deliveryPayment = deliveryQr ? formData.paymentMethod : 'Cash on Delivery (COD)';
  const [isPlacingOrder, setIsPlacingOrder] = useState(false);
  const [coupon,setCoupon]=useState('');
  const [paymentPending,setPaymentPending]=useState(()=>!!pendingPayment(currentUser?.uid));
  const [offers,setOffers]=useState([]);
  const [offersReady,setOffersReady]=useState(false);
  const [now,setNow]=useState(Date.now);
  useEffect(()=>{const stop=onSnapshot(doc(db,'settings','offer_banners'),{includeMetadataChanges:true},s=>{if(!s.metadata.fromCache&&!s.metadata.hasPendingWrites){setOffers(Array.isArray(s.data()?.banners)?s.data().banners:[]);setOffersReady(true);}},()=>{setOffers([]);setOffersReady(false);});const timer=setInterval(()=>setNow(Date.now()),1000);return()=>{stop();clearInterval(timer);};},[]);
  const sending = useRef(false);
  const unavailable = cataloguePending || invalidCart;
  const [placedOrder, setPlacedOrder] = useState(null);
  const [isSigningIn, setIsSigningIn] = useState(false);
  const [errors, setErrors] = useState({});

  useEffect(() => {
    if (currentUser?.displayName && !formData.customerName) {
      setFormData(prev => ({ ...prev, customerName: currentUser.displayName }));
    }
  }, [currentUser]);

  const subtotal = cart.reduce((sum, item) => {
    const price = typeof item.price === 'number' ? item.price : (parseFloat(item.price) || 0);
    const qty = typeof item.quantity === 'number' ? item.quantity : (parseInt(item.quantity, 10) || 1);
    return sum + (price * qty);
  }, 0);

  // Current production and staging server quote contracts both use zero delivery charge.
  const deliveryFee = 0;
  const couponCode=coupon.trim().toUpperCase();
  const matching=offers.filter(b=>b?.active===true&&Number(b.startsAt||0)<=now&&(!b.endsAt||Number(b.endsAt)>now)&&String(b.couponCode||'').toUpperCase()===couponCode&&['PRODUCT','PRODUCTS'].includes(b.action)&&Number.isInteger(b.couponPercent)&&b.couponPercent>0&&b.couponPercent<=90&&Array.isArray(b.productIds));
  const offer=couponCode&&offersReady&&/^[A-Z0-9_-]{3,40}$/.test(couponCode)&&matching.length===1?matching[0]:null;
  const eligible=offer?cart.filter(i=>offer.productIds.includes(i.id)).reduce((s,i)=>s+Number(i.price)*Number(i.quantity),0):0;
  const discount=offer?Math.floor(eligible*offer.couponPercent/100):0;
  const totalAmount = subtotal + deliveryFee - discount;
  const invalidCoupon=!!couponCode&&(!offer||discount<1||!Number.isSafeInteger(totalAmount)||totalAmount<1);
  const quote = deliveryQuote(cart, totalAmount, couponCode);
  const [reviewed, setReviewed] = useState(quote);
  const [rejectedQuote, setRejectedQuote] = useState(null);
  const changed = priceReviewRequired(reviewed, quote);
  const reviewRequired = !!rejectedQuote || changed;
  useEffect(() => {
    if (!reviewRequired && reviewed.coupon !== couponCode) setReviewed(quote);
  }, [reviewRequired, reviewed.coupon, couponCode, quote.lines, totalAmount]);


  const handleInputChange = (e) => {
    const { name, value } = e.target;
    setFormData(prev => ({ ...prev, [name]: value }));
    if (errors[name]) {
      setErrors(prev => ({ ...prev, [name]: null }));
    }
  };

  const handleQuickGoogleSignIn = async () => {
    setIsSigningIn(true);
    try {
      const res = await signInWithGooglePopup();
      if (res.user) {
        setFormData(prev => ({
          ...prev,
          customerName: prev.customerName || res.user.displayName || ''
        }));
        onShowToast?.(`Signed in as ${res.user.displayName || res.user.email}!`, 'success');
      }
    } catch (err) {
      console.error('Google Sign-In failed:', err);
      onShowToast?.(err.message || 'Google sign-in error.', 'error');
    } finally {
      setIsSigningIn(false);
    }
  };

  const validateForm = () => {
    const newErrors = {};
    if (!formData.customerName.trim()) {
      newErrors.customerName = 'Please enter your full name.';
    }

    if (formData.alternatePhone && !/^[0-9]{10}$/.test(formData.alternatePhone)) {
      newErrors.alternatePhone = 'Enter 10 digits or leave the alternate number blank.';
    }
    const cleanPhone = formData.phone.replace(/\D/g, '');
    if (!cleanPhone || cleanPhone.length < 10) {
      newErrors.phone = 'Please enter a valid 10-digit mobile number.';
    }

    if (!formData.address.trim()) {
      newErrors.address = 'Please provide your address or landmark.';
    }

    const cleanPin = formData.pincode.replace(/\D/g, '');
    if (!cleanPin || cleanPin.length !== 6) {
      newErrors.pincode = 'Please enter a valid 6-digit PIN code (e.g. 413517 for Udgir).';
    }

    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  };

  const preparePayload = () => {
    if (unavailable || !validDelivery || reviewRequired) return null;
    if (!currentUser || !cart.length || invalidCoupon || !validateForm()) { onShowToast?.('Complete checkout details and use a valid coupon.','error'); return null; }
    return {
        customerName: formData.customerName.trim(),
        phone: formData.phone.trim(),
        alternatePhone: formData.alternatePhone.trim(),
        address: formData.address.trim(),
        city: formData.city.trim(),
        state: formData.state.trim(),
        pincode: formData.pincode.trim(),
        deliveryType: formData.deliveryType,
        paymentMethod: deliveryPayment,
        notes: formData.notes.trim(),
        items: cart,
        total: Math.round(totalAmount),
        ...(couponCode ? {couponCode,offerExpectedTotal:totalAmount} : {})
      };
  };
  const handlePlaceOrder = async (e) => {
    e.preventDefault();
    if (unavailable || sending.current || !validDelivery || isPlacingOrder || !codEnabled || reviewRequired) return;
    if (paymentPending || pendingPayment(currentUser?.uid)) {onShowToast?.('Recover your existing payment before placing another order.','error');return;}
    if (invalidCoupon) {onShowToast?.('Coupon unavailable or expired. Remove it or enter a valid code.','error');return;}

    if (!currentUser) {
      onShowToast?.('Please sign in with Google to place and track your order securely.', 'error');
      return;
    }

    if (cart.length === 0) {
      onShowToast?.('Your cart is empty. Add products to checkout.', 'error');
      return;
    }

    if (!validateForm()) {
      onShowToast?.('Please complete all required fields.', 'error');
      return;
    }

    sending.current = true;
    let attempt;
    setIsPlacingOrder(true);
    try {
      const orderPayload = preparePayload();
      if (!orderPayload) return;

      attempt = await reserveDelivery(currentUser.uid, orderPayload);
      const result = await createCustomerOrderInFirestore(
        { ...orderPayload, orderId: attempt.id }, currentUser
      );
      setPlacedOrder(result.order);
      onClearCart?.();
      attempt.finish();
      onShowToast?.(`Order #${result.orderId} placed successfully!`, 'success');
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } catch (err) {
      console.error('Failed to place order:', err);
      if (err.code === 'CHECKOUT_CHANGED') {
        attempt?.finish();
        setRejectedQuote(quote);
      }
      retryCod();
      onShowToast?.(err.message || 'Error placing order in Firestore.', 'error');
    } finally {
      sending.current = false;
      setIsPlacingOrder(false);
    }
  };

  // -------------------------------------------------------------
  // SUCCESS SCREEN
  // -------------------------------------------------------------
  if (placedOrder) {
    return (
      <div className="container py-12">
        <div className="max-w-2xl mx-auto bg-[#141414] border border-[#2E2E2E] rounded-3xl p-6 sm:p-10 text-center space-y-8 relative overflow-hidden">
          <div className="absolute top-0 left-0 right-0 h-1.5 bg-gradient-to-r from-emerald-500 via-[#D4AF37] to-emerald-500"></div>

          <div className="w-20 h-20 rounded-full bg-emerald-500/10 border border-emerald-500/30 text-emerald-400 flex items-center justify-center mx-auto shadow-lg shadow-emerald-500/10">
            <CheckCircle2 size={40} />
          </div>

          <div className="space-y-2">
            <span className="text-[11px] font-bold uppercase tracking-widest text-emerald-400">
              Order Confirmed & Logged
            </span>
            <h1 className="text-2xl sm:text-3xl font-black text-white">
              Thank You, {placedOrder.customerName}!
            </h1>
            <p className="text-xs sm:text-sm text-gray-400 max-w-lg mx-auto leading-relaxed">
              Your order has been recorded in our store system. Our Udgir showroom team is preparing your items.
            </p>
          </div>

          {/* Order Details Ticket */}
          <div className="p-5 rounded-2xl bg-[#0D0D0D] border border-[#262626] text-left space-y-4 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#222222] pb-3">
              <div>
                <span className="text-gray-500 block text-[10px] uppercase font-bold">Order ID</span>
                <span className="text-sm font-black text-[#D4AF37] font-mono">#{placedOrder.id}</span>
              </div>
              <div>
                <span className="text-gray-500 block text-[10px] uppercase font-bold">Status</span>
                <span className="inline-block px-2.5 py-0.5 rounded-full bg-amber-500/20 text-amber-300 font-bold border border-amber-500/30">
                  {placedOrder.orderStatus}
                </span>
              </div>
              <div>
                <span className="text-gray-500 block text-[10px] uppercase font-bold">Payment</span>
                <span className="font-semibold text-white">{placedOrder.paymentMethod}</span>
              </div>
            </div>

            {/* Items Summary */}
            <div className="space-y-2">
              <span className="text-[11px] font-bold text-gray-400 uppercase tracking-wider">Ordered Items</span>
              <div className="divide-y divide-[#1F1F1F]">
                {placedOrder.items?.map((item, idx) => (
                  <div key={idx} className="py-2 flex items-center justify-between gap-2.5">
                    <div className="flex items-center gap-2.5 min-w-0">
                      <CustomerOrderItemThumbnail item={item} products={products} compact />
                      <div className="min-w-0">
                        <span className="font-bold text-white block truncate">{item.name}</span>
                        <span className="text-gray-500 text-[11px]">Qty: {item.quantity} × ₹{item.price.toLocaleString('en-IN')}</span>
                      </div>
                    </div>
                    <span className="font-black text-gray-200 shrink-0">
                      ₹{(item.price * item.quantity).toLocaleString('en-IN')}
                    </span>
                  </div>
                ))}
              </div>
            </div>

            {/* Total */}
            <div className="pt-3 border-t border-[#222222] flex justify-between items-baseline">
              <span className="font-bold text-gray-300">Total Payable</span>
              <span className="text-lg font-black text-[#D4AF37]">
                ₹{placedOrder.total?.toLocaleString('en-IN')}
              </span>
            </div>

            {/* Address */}
            <div className="pt-2 border-t border-[#1F1F1F] text-[11px] text-gray-400 space-y-1">
              <div><strong className="text-gray-300">Fulfillment:</strong> {placedOrder.deliveryType}</div>
              <div><strong className="text-gray-300">Contact Address:</strong> {placedOrder.address}, {placedOrder.city} - {placedOrder.pincode}</div>
              <div><strong className="text-gray-300">Mobile:</strong> {placedOrder.phone}</div>
            </div>
          </div>

          {/* Hotline Callout */}
          <div className="p-4 rounded-xl bg-[#1C180C] border border-[#D4AF37]/30 text-xs text-gray-300 flex flex-col sm:flex-row items-center justify-between gap-3 text-left">
            <div>
              <strong className="text-white block font-bold">Need instant pickup or have questions?</strong>
              <span className="text-gray-400 text-[11px]">{info.shopName} is open {info.openingHours}.</span>
            </div>
            <a
              href={`tel:${info.dialPhone}`}
              className="gold-btn !text-xs !py-2 !px-4 whitespace-nowrap shrink-0"
            >
              <Phone size={13} />
              <span>Call: {info.phoneNumber}</span>
            </a>
          </div>

          {/* Action CTAs */}
          <div className="flex flex-col sm:flex-row gap-3 pt-2">
            <button
              onClick={() => { setActivePage('my-orders'); window.scrollTo({ top: 0, behavior: 'smooth' }); }}
              className="gold-btn flex-1 !text-xs !py-3 font-bold"
            >
              <span>View My Orders</span>
            </button>
            <button
              onClick={() => { setActivePage('home'); window.scrollTo({ top: 0, behavior: 'smooth' }); }}
              className="outline-gold-btn flex-1 !text-xs !py-3 font-semibold"
            >
              <span>Back to Store Front</span>
            </button>
          </div>
        </div>
      </div>
    );
  }

  // -------------------------------------------------------------
  // Stock may reach zero because this very order just committed.
  if (blockNewOrder({unavailable, submitting:isPlacingOrder, paymentPending, confirmed:!!placedOrder})) {
    return <section className="p-8 text-center space-y-4">
      <p>{cataloguePending ? 'Catalogue verification unavailable.' : 'Some items are unavailable or exceed current stock.'}</p>
      <p>If you already submitted an order, check My Orders before retrying.</p>
      <button className="outline-gold-btn" onClick={()=>setActivePage('cart')}>Return to cart</button>
      <button className="outline-gold-btn" onClick={()=>setActivePage('my-orders')}>My Orders</button>
    </section>;
  }

  // EMPTY CART CHECK
  // -------------------------------------------------------------
  if (cart.length === 0) {
    return (
      <div className="container py-16 text-center space-y-4">
        <h2 className="text-2xl font-black text-white">Your cart is empty</h2>
        <p className="text-xs text-gray-400">Add products to your cart before proceeding to checkout.</p>
        <button
          onClick={() => setActivePage('products')}
          className="gold-btn !text-xs !py-2.5 !px-5 inline-flex items-center gap-2"
        >
          <ArrowLeft size={14} />
          <span>Browse Smartphones</span>
        </button>
      </div>
    );
  }

  return (
    <div className="container py-8 space-y-8">
      {/* Header */}
      <div className="flex items-center justify-between pb-4 border-b border-[#222222]">
        <div>
          <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-[#D4AF37] mb-1">
            <Lock size={14} />
            <span>Secure Store Checkout</span>
          </div>
          <h1 className="text-2xl sm:text-3xl font-black text-white">
            Complete Your Order
          </h1>
        </div>

        <button
          onClick={() => setActivePage('cart')}
          className="text-xs font-semibold text-gray-400 hover:text-white transition flex items-center gap-1.5"
        >
          <ArrowLeft size={14} />
          <span>Return to Cart</span>
        </button>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-8">
        {/* Form Column */}
        <div className="lg:col-span-2 space-y-6">
          {/* User Sign-In Banner */}
          {!currentUser ? (
            <div className="p-4 sm:p-5 rounded-2xl bg-amber-500/10 border border-amber-500/30 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4">
              <div className="space-y-1">
                <h3 className="text-sm font-bold text-amber-300 flex items-center gap-2">
                  <User size={16} />
                  <span>Google Sign-In Required to Secure Order</span>
                </h3>
                <p className="text-xs text-gray-300 leading-relaxed">
                  Sign in with 1 click to track your order history and receive live status updates.
                </p>
              </div>
              <button
                type="button"
                onClick={handleQuickGoogleSignIn}
                disabled={isSigningIn}
                className="gold-btn !text-xs !py-2.5 !px-4 whitespace-nowrap shrink-0 shadow-md"
              >
                <span>{isSigningIn ? 'Connecting...' : 'Sign In with Google'}</span>
              </button>
            </div>
          ) : (
            <div className="p-3.5 rounded-xl bg-emerald-500/10 border border-emerald-500/30 flex items-center justify-between text-xs text-emerald-300">
              <div className="flex items-center gap-2">
                <CheckCircle2 size={16} className="text-emerald-400 shrink-0" />
                <span>
                  Logged in as: <strong>{currentUser.displayName || currentUser.email}</strong>
                </span>
              </div>
              <span className="text-[10px] uppercase font-bold px-2 py-0.5 rounded bg-emerald-500/20 border border-emerald-500/40">
                Verified Account
              </span>
            </div>
          )}

          <form onSubmit={handlePlaceOrder} className="space-y-6">
            {/* 1. Customer Contact Details */}
            <div className="bg-[#141414] border border-[#262626] rounded-2xl p-6 space-y-4">
              <h2 className="text-sm font-bold text-white uppercase tracking-wider flex items-center gap-2 border-b border-[#222222] pb-3">
                <span className="w-6 h-6 rounded-full bg-[#D4AF37]/20 text-[#D4AF37] flex items-center justify-center text-xs font-black">1</span>
                <span>Contact & Customer Details</span>
              </h2>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <div>
                  <label className="block text-xs font-semibold text-gray-300 mb-1.5">
                    Full Name <span className="text-red-400">*</span>
                  </label>
                  <input
                    type="text"
                    name="customerName"
                    value={formData.customerName}
                    onChange={handleInputChange}
                    placeholder="Enter your full name"
                    className={`w-full bg-[#0D0D0D] border ${errors.customerName ? 'border-red-500' : 'border-[#2E2E2E]'} rounded-xl px-3.5 py-2.5 text-xs text-white focus:outline-none focus:border-[#D4AF37]`}
                  />
                  {errors.customerName && (
                    <span className="text-[11px] text-red-400 mt-1 block">{errors.customerName}</span>
                  )}
                </div>

                <div>
                  <label className="block text-xs font-semibold text-gray-300 mb-1.5">
                    10-Digit Mobile Number <span className="text-red-400">*</span>
                  </label>
                  <div className="relative">
                    <span className="absolute left-3.5 top-1/2 -translate-y-1/2 text-xs text-gray-500 font-semibold">+91</span>
                    <input
                      type="tel"
                      name="phone"
                      maxLength={10}
                      value={formData.phone}
                      onChange={handleInputChange}
                      placeholder="9876543210"
                      className={`w-full bg-[#0D0D0D] border ${errors.phone ? 'border-red-500' : 'border-[#2E2E2E]'} rounded-xl pl-12 pr-3.5 py-2.5 text-xs text-white focus:outline-none focus:border-[#D4AF37]`}
                    />
                  </div>
                  {errors.phone && (
                    <span className="text-[11px] text-red-400 mt-1 block">{errors.phone}</span>
                  )}
                </div>

                <div>
                  <label className="block text-xs font-semibold text-gray-300 mb-1.5">
                    Alternate Mobile Number (Optional)
                  </label>
                  <input
                    type="tel"
                    name="alternatePhone"
                    inputMode="numeric" pattern="[0-9]{10}"
                    maxLength={10}
                    value={formData.alternatePhone}
                    onChange={handleInputChange}
                    placeholder="Optional backup phone"
                    className="w-full bg-[#0D0D0D] border border-[#2E2E2E] rounded-xl px-3.5 py-2.5 text-xs text-white focus:outline-none focus:border-[#D4AF37]"
                  />
                  {errors.alternatePhone && <span role="alert" className="text-xs text-red-400">{errors.alternatePhone}</span>}
                </div>

                <div>
                  <label className="block text-xs font-semibold text-gray-300 mb-1.5">
                    PIN Code <span className="text-red-400">*</span>
                  </label>
                  <input
                    type="text"
                    name="pincode"
                    maxLength={6}
                    value={formData.pincode}
                    onChange={handleInputChange}
                    placeholder="413517"
                    className={`w-full bg-[#0D0D0D] border ${errors.pincode ? 'border-red-500' : 'border-[#2E2E2E]'} rounded-xl px-3.5 py-2.5 text-xs text-white focus:outline-none focus:border-[#D4AF37]`}
                  />
                  {errors.pincode && (
                    <span className="text-[11px] text-red-400 mt-1 block">{errors.pincode}</span>
                  )}
                </div>
              </div>

              <div>
                <label className="block text-xs font-semibold text-gray-300 mb-1.5">
                  Complete Address & Landmark <span className="text-red-400">*</span>
                </label>
                <textarea
                  rows={2}
                  name="address"
                  value={formData.address}
                  onChange={handleInputChange}
                  placeholder="House / Shop No., Street, Colony, Near Nagar Parishad / Bus Stand, Udgir"
                  className={`w-full bg-[#0D0D0D] border ${errors.address ? 'border-red-500' : 'border-[#2E2E2E]'} rounded-xl p-3 text-xs text-white focus:outline-none focus:border-[#D4AF37]`}
                />
                {errors.address && (
                  <span className="text-[11px] text-red-400 mt-1 block">{errors.address}</span>
                )}
              </div>
            </div>

            {/* 2. Fulfillment Preference */}
            <div className="bg-[#141414] border border-[#262626] rounded-2xl p-6 space-y-4">
              <h2 className="text-sm font-bold text-white uppercase tracking-wider flex items-center gap-2 border-b border-[#222222] pb-3">
                <span className="w-6 h-6 rounded-full bg-[#D4AF37]/20 text-[#D4AF37] flex items-center justify-center text-xs font-black">2</span>
                <span>Fulfillment Method</span>
              </h2>

              <div className="grid grid-cols-1 gap-3">
                {!validDelivery && <p role="status">{choices.length ? 'Select an available delivery or pickup option.' : 'Delivery and pickup are currently unavailable.'}</p>}
                {choices.map(option=><label key={option} className={'flex gap-3 p-4 rounded-xl border '+(formData.deliveryType===option?'border-[#D4AF37]':'border-[#333]')}><input type="radio" name="deliveryType" value={option} checked={formData.deliveryType===option} onChange={handleInputChange}/><span>{option}<span className="block text-xs text-gray-400">Current delivery fee ₹0; availability and timing confirmed by shop.</span></span></label>)}
              </div>
            </div>

            {/* 3. Payment Mode */}
            <div className="bg-[#141414] border border-[#262626] rounded-2xl p-6 space-y-4">
              <h2 className="text-sm font-bold text-white uppercase tracking-wider flex items-center gap-2 border-b border-[#222222] pb-3">
                <span className="w-6 h-6 rounded-full bg-[#D4AF37]/20 text-[#D4AF37] flex items-center justify-center text-xs font-black">3</span>
                <span>Payment Method</span>
              </h2>

              {!codEnabled && <div role="status" className="text-sm text-gray-300">
                {!uid ? 'Sign in to see payment options.'
                  : info.codEnabled && eligibility?.uid !== uid ? 'Checking payment options…'
                  : info.codEnabled && eligibility?.error ? <>Could not check payment on delivery. <button type="button" className="underline" onClick={retryCod}>Retry</button></>
                  : info.codEnabled && eligibility?.allowed === false
                    ? (onlineEnabled ? 'After a pay-on-delivery cancellation, this account can only pay online.' : 'This account requires online payment, which is currently off.')
                    : onlineEnabled ? 'Online payment only. Pay with Razorpay below.' : 'Orders are paused. Please try again later.'}
              </div>}
              {codEnabled && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <label 
                  className={`p-4 rounded-xl border cursor-pointer transition flex items-start gap-3 ${
                    deliveryPayment === 'Cash on Delivery (COD)'
                      ? 'border-[#D4AF37] bg-[#D4AF37]/10' 
                      : 'border-[#2E2E2E] bg-[#0E0E0E] hover:border-gray-500'
                  }`}
                >
                  <input
                    type="radio"
                    name="paymentMethod"
                    value="Cash on Delivery (COD)"
                    checked={deliveryPayment === 'Cash on Delivery (COD)'}
                    onChange={handleInputChange}
                    className="mt-0.5 accent-[#D4AF37]"
                  />
                  <div>
                    <strong className="text-xs font-bold text-white block">Cash on Delivery / Pickup</strong>
                    <p className="text-[11px] text-gray-400 mt-0.5">
                      Pay cash at the shop counter or upon delivery after checking device seal.
                    </p>
                  </div>
                </label>

                {deliveryQr && <label
                  className={`p-4 rounded-xl border cursor-pointer transition flex items-start gap-3 ${
                    deliveryPayment === 'UPI / QR Code on Delivery'
                      ? 'border-[#D4AF37] bg-[#D4AF37]/10' 
                      : 'border-[#2E2E2E] bg-[#0E0E0E] hover:border-gray-500'
                  }`}
                >
                  <input
                    type="radio"
                    name="paymentMethod"
                    value="UPI / QR Code on Delivery"
                    checked={deliveryPayment === 'UPI / QR Code on Delivery'}
                    onChange={handleInputChange}
                    className="mt-0.5 accent-[#D4AF37]"
                  />
                  <div>
                    <strong className="text-xs font-bold text-white block">UPI / Scan & Pay on Delivery</strong>
                    <p className="text-[11px] text-gray-400 mt-0.5">
                      Google Pay, PhonePe, Paytm, or BHIM QR code when you receive your order.
                    </p>
                  </div>
                </label>}
              </div>
              )}

              <div>
                <label className="block text-xs font-semibold text-gray-300 mb-1.5">
                  Order Instructions / Color Preference (Optional)
                </label>
                <input
                  type="text"
                  name="notes"
                  value={formData.notes}
                  onChange={handleInputChange}
                  placeholder="e.g. Call before coming, prefer Black color"
                  className="w-full bg-[#0D0D0D] border border-[#2E2E2E] rounded-xl px-3.5 py-2.5 text-xs text-white focus:outline-none focus:border-[#D4AF37]"
                />
              </div>
            </div>

            <section className="border border-[#333] rounded-xl p-4 space-y-2"><label className="block text-sm font-bold">Offer coupon<input className="mt-2 block w-full bg-[#222] border border-[#444] p-2 rounded" value={coupon} maxLength={40} disabled={isPlacingOrder} onChange={e=>setCoupon(e.target.value)} placeholder="Enter coupon code"/></label>{couponCode&&<p role="status" className="text-xs">{invalidCoupon?(offersReady?'Coupon unavailable, expired or not eligible.':'Checking offers…'):'Estimated coupon discount ₹'+discount.toLocaleString('en-IN')+'; confirmed by server.'}</p>}</section>
            <RazorpayPilot key={currentUser?.uid} uid={currentUser?.uid} onlineEnabled={onlineEnabled} codEnabled={codEnabled} prepare={!unavailable && !isPlacingOrder && onlineEnabled && validDelivery && !reviewRequired ? preparePayload : null} onQuoteChanged={()=>setRejectedQuote(quote)} onPending={setPaymentPending} onComplete={(id,fresh)=>{if(fresh)onClearCart?.();onShowToast?.('Verified paid order '+id,'success');setActivePage('my-orders');}} />
            {/* Delivery orders only. Online checkout has its own button. */}
            {(codEnabled || onlineEnabled) && reviewRequired && <div role="alert" className="rounded-xl border border-amber-500/40 p-4 space-y-2 text-sm">
              <strong className="text-amber-300">Review updated prices</strong>
              <p>Check your items and coupon before confirming the new prices.</p>
              <p>Previous total ₹{(rejectedQuote || reviewed).total.toLocaleString('en-IN')}</p>
              <p className="font-bold">Current total ₹{totalAmount.toLocaleString('en-IN')}</p>
              <button type="button" disabled={invalidCoupon || isPlacingOrder}
                className="outline-gold-btn disabled:opacity-50"
                onClick={() => { setReviewed(quote); setRejectedQuote(null); }}>
                Accept updated prices
              </button>
            </div>}
            {codEnabled && <button
              type="submit"
              disabled={unavailable || !validDelivery || isPlacingOrder || invalidCoupon || paymentPending || reviewRequired}
              className="gold-btn w-full !py-4 !text-sm flex items-center justify-center gap-2 shadow-xl shadow-[#D4AF37]/20 font-black cursor-pointer disabled:opacity-50"
            >
              <Lock size={16} />
              <span>{isPlacingOrder ? 'Confirming & Placing Order...' : `Confirm & Place Order (₹${totalAmount.toLocaleString('en-IN')})`}</span>
            </button>}
          </form>
        </div>

        {/* Order Summary Column */}
        <div className="space-y-4">
          <div className="p-6 rounded-2xl bg-[#141414] border border-[#2E2E2E] space-y-6 sticky top-24">
            <h2 className="text-base font-black text-white border-b border-[#222222] pb-3">
              Order Items ({cart.length})
            </h2>

            {/* List */}
            <div className="space-y-3 max-h-72 overflow-y-auto divide-y divide-[#1F1F1F] pr-1">
              {cart.map((item) => {
                const p = typeof item.price === 'number' ? item.price : (parseFloat(item.price) || 0);
                const q = typeof item.quantity === 'number' ? item.quantity : 1;
                const thumb = item.imageUrl || item.primaryImage || item.image || '';
                return (
                  <div key={item.id} className="pt-3 first:pt-0 flex items-center justify-between gap-3 text-xs">
                    <div className="flex items-center gap-2.5 flex-1 min-w-0">
                      {thumb ? (
                        <img
                          src={thumb}
                          alt={item.name}
                          className="w-9 h-9 rounded-lg object-cover bg-[#181818] border border-[#262626] shrink-0"
                        />
                      ) : (
                        <div className="w-9 h-9 rounded-lg bg-[#181818] border border-[#262626] flex items-center justify-center text-[#D4AF37] shrink-0">
                          <ShoppingBag size={14} />
                        </div>
                      )}
                      <div className="min-w-0">
                        <h4 className="font-bold text-white truncate">{item.name}</h4>
                        <span className="text-[11px] text-gray-500">Qty: {q} × ₹{p.toLocaleString('en-IN')}</span>
                      </div>
                    </div>
                    <span className="font-black text-[#D4AF37] shrink-0">
                      ₹{(p * q).toLocaleString('en-IN')}
                    </span>
                  </div>
                );
              })}
            </div>

            {/* Price Calculations */}
            <div className="space-y-2.5 pt-3 border-t border-[#262626] text-xs">
              <div className="flex justify-between text-gray-400">
                <span>Subtotal</span>
                <span className="text-white font-semibold">₹{subtotal.toLocaleString('en-IN')}</span>
              </div>
              <div className="flex justify-between text-gray-400">
                <span>Shipping / Pickup</span>
                <span className="text-emerald-400 font-bold">FREE</span>
              </div>
              <div className="flex justify-between text-gray-400">
                <span>Taxes & GST</span>
                <span className="text-gray-400">Included</span>
              </div>

              {discount>0&&<div className="flex justify-between text-emerald-300"><span>Coupon discount</span><span>−₹{discount.toLocaleString('en-IN')}</span></div>}
              <div className="pt-3 border-t border-[#262626] flex justify-between items-baseline">
                <span className="text-sm font-bold text-white">Final Total</span>
                <span className="text-2xl font-black text-[#D4AF37]">
                  ₹{totalAmount.toLocaleString('en-IN')}
                </span>
              </div>
            </div>

            {/* Guarantee Callout */}
            <div className="p-3.5 rounded-xl bg-[#0E0E0E] border border-[#222222] space-y-2 text-[11px] text-gray-400">
              <div className="flex items-center gap-2 text-white font-semibold">
                <ShieldCheck size={15} className="text-[#D4AF37]" />
                <span>{info.shopName} Verified Showroom</span>
              </div>
              <p>
                {info.fullAddress}. All orders verified by phone ({info.phoneNumber}) prior to delivery.
              </p>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
