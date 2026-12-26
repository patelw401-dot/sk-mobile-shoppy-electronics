import { openCart, commitForSession } from './accountCart.js';
import React, { useState, useEffect, lazy, Suspense } from 'react';
import Navbar from './components/Navbar';
import { adjustQuantity, canCheckout, phoneComingSoon, putProduct } from './cartStock.js';
import { customerSession } from './customerSession.js';
import NotificationCenter, {useCustomerNotifications} from './components/NotificationCenter';
import Footer from './components/Footer';
import PolicyPage,{policyPages} from './pages/PolicyPage';
const policyFromHash=()=>policyPages.map(([id])=>id).find(id=>window.location.hash==='#policy-'+id);
import Toast from './components/Toast';
import ProductDetailsModal from './components/ProductDetailsModal';
import {ApprovedReviewProvider} from './components/ApprovedReviews';
import {
  subscribeToAuthChanges,
  isUserAdmin,
  subscribeToFirestoreProducts,
  DEFAULT_REPAIR_PRICING,
  subscribeToRepairPricing,
  DEFAULT_SHOP_INFO,
  formatShopInfo,
  subscribeToShopInfo
} from './firebase';

import HomePage from './pages/HomePage';
import ProductsPage from './pages/ProductsPage';
import AccessoriesPage from './pages/AccessoriesPage';
const RepairBookingPage = lazy(() => import('./pages/RepairBookingPage'));
const OldPhonePage = lazy(() => import('./pages/OldPhonePage'));
import LoginPage from './pages/LoginPage';
import ContactPage from './pages/ContactPage';
const AdminDashboardPage = lazy(() => import('./pages/AdminDashboardPage'));
import CartPage from './pages/CartPage';
import CheckoutPage from './pages/CheckoutPage';
const MyOrdersPage = lazy(() => import('./pages/MyOrdersPage'));
const ReelsPage = lazy(() => import('./pages/ReelsPage'));
const AppDownloadPage = lazy(() => import('./pages/AppDownloadPage'));

export default function App(){return <ApprovedReviewProvider><Storefront/></ApprovedReviewProvider>;}
function Storefront() {
  const [activePage, setActivePage] = useState(()=>policyFromHash()?'policy-'+policyFromHash():'home');
  useEffect(()=>{const handle=()=>{const id=policyFromHash();if(id)setActivePage('policy-'+id);};window.addEventListener('hashchange',handle);return()=>window.removeEventListener('hashchange',handle);},[]);
  useEffect(()=>{if(!activePage.startsWith('policy-')&&policyFromHash())window.history.replaceState(null,'',window.location.pathname+window.location.search);},[activePage]);
  const [selectedCategory, setSelectedCategory] = useState('ALL');
  const [toast, setToast] = useState({ message: '', type: 'info' });
  const [{user: currentUser, revision: formSession}, setCustomer] = useState(() => customerSession(null, null));
  const notifications = useCustomerNotifications(currentUser?.uid);
  const [isAuthLoading, setIsAuthLoading] = useState(true);
  const canOpenAdmin = !isAuthLoading && isUserAdmin(currentUser);
  useEffect(()=>{if(!isAuthLoading && activePage==='admin' && !canOpenAdmin)setActivePage('home');},[activePage,isAuthLoading,canOpenAdmin]);
  const [selectedProductForDetails, setSelectedProductForDetails] = useState(null);
  // A direct policy link needs no catalogue. Keep an existing subscription on in-app navigation.
  const [catalogueRequested, requestCatalogue] = useState(() => !policyFromHash());
  useEffect(() => { if (!activePage.startsWith('policy-')) requestCatalogue(true); }, [activePage]);
  const [allStoreProducts, setAllStoreProducts] = useState([]);
  const [catalogueLoading, setCatalogueLoading] = useState(true);
  const [catalogueError, setCatalogueError] = useState(null);
  const [catalogueRevision, setCatalogueRevision] = useState(0);
  const retryCatalogue = () => { if (!catalogueLoading && catalogueError) setCatalogueRevision(n => n + 1); };
  const [repairServices, setRepairServices] = useState(DEFAULT_REPAIR_PRICING);
  const [shopInfo, setShopInfo] = useState(() => formatShopInfo(DEFAULT_SHOP_INFO));

  const [cartSession, setCartSession] = useState(() => openCart(null));
  const activeCart = React.useRef(cartSession);
  const [cart, setCart] = useState(cartSession.items);

  useEffect(() => {
    const unsubscribe = subscribeToAuthChanges((user) => {
      const uid = user?.uid ?? null;
      if (uid !== activeCart.current.uid) {
        const next = openCart(uid);
        activeCart.current = next;
        setCartSession(next);
        setCart(next.items);
        setToast({message: '', type: 'info'});
      }
      setCustomer(previous => customerSession(previous, user));
      setIsAuthLoading(false);
    });
    return () => unsubscribe();
  }, []);

  useEffect(() => {
    if (!catalogueRequested) return;
    let active = true;
    setCatalogueLoading(true);
    setCatalogueError(null);
    const timer = setTimeout(() => {
      if (active) {
        setCatalogueLoading(false);
        setCatalogueError('Catalogue sync timed out. Retry cloud sync.');
      }
    }, 20000);
    const unsubscribe = subscribeToFirestoreProducts((res) => {
      if (!active || !res?.success || !Array.isArray(res.data) || !res.isLive) return;
      clearTimeout(timer);
      setAllStoreProducts(res.data.filter(p => p?.id && p.active !== false && p.isActive !== false && Number.isSafeInteger(p.price) && p.price > 0));
      setCatalogueLoading(false);
      setCatalogueError(null);
    }, (err) => {
      if (!active) return;
      clearTimeout(timer);
      setCatalogueLoading(false);
      setCatalogueError(err?.code === 'resource-exhausted' ? 'Firestore quota temporarily exhausted. Retry after quota reset.' : 'Catalogue sync unavailable. Retry cloud sync.');
      console.warn('Real-time products subscription notice:', err);
    });
    return () => {
      active = false;
      clearTimeout(timer);
      unsubscribe?.();
    };
  }, [catalogueRevision, catalogueRequested]);

  useEffect(() => {
    const unsubscribe = subscribeToRepairPricing((services) => {
      if (Array.isArray(services)) {
        setRepairServices(services);
      }
    }, (err) => {
      console.warn('Real-time repair pricing subscription notice:', err);
    });
    return () => {
      if (unsubscribe) unsubscribe();
    };
  }, []);

  useEffect(() => {
    const unsubscribe = subscribeToShopInfo((info) => {
      if (info) {
        setShopInfo(info);
      }
    }, (err) => {
      console.warn('Real-time shop info subscription notice:', err);
    });
    return () => {
      if (unsubscribe) unsubscribe();
    };
  }, []);

  const showToast = (message, type = 'info') => {
    setToast({ message, type });
  };

  // Each click sees the last accepted cart even when React batches two taps.
  const commitCart = next => {
    if (!commitForSession(activeCart.current, cartSession, next)) return;
    setCart(next);
  };
  const productsById = React.useMemo(() => new Map(allStoreProducts.map(p => [p.id, p])), [allStoreProducts]);
  const currentCart = cart.map(item => {
    const p = productsById.get(item.id);
    return p ? {...item, price: p.price, stock: p.stock, inStock: p.inStock,
      category: p.category, categorySlug: p.categorySlug} : {...item, stock: 0, inStock: false};
  });
  const stockPending = catalogueLoading || !!catalogueError;
  const invalidCart = cart.length > 0 && !canCheckout(cart, productsById);

  const selectProduct = (product, qty, buy) => {
    if (!product) return;
    if (stockPending) {
      showToast('Stock is not confirmed. Check the catalogue and retry.', 'error');
      return;
    }
    const result = putProduct(cartSession.items, productsById, product.id, qty, buy);
    if (result.error) {
      showToast(result.error, 'error');
      if (buy && cartSession.items.length && !canCheckout(cartSession.items, productsById)) setActivePage('cart');
      return;
    }
    if (result.cart !== cartSession.items) commitCart(result.cart);
    if (buy) {
      setActivePage('checkout');
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } else {
      showToast(`Added "${product.name}" to cart!`, 'success');
    }
  };
  const handleAddToCart = (product, qty = 1) => selectProduct(product, qty, false);
  const handleBuyNow = (product, qty = 1) => selectProduct(product, qty, true);

  const handleUpdateCartQuantity = (productId, delta) => {
    if (stockPending && delta > 0) return;
    const result = adjustQuantity(cartSession.items, productsById, productId, delta);
    if (result.error) showToast(result.error, 'error');
    else if (result.cart !== cartSession.items) commitCart(result.cart);
  };

  const handleRemoveFromCart = productId => {
    commitCart(cartSession.items.filter(item => item.id !== productId));
    showToast('Item removed from cart.', 'info');
  };
  const handleClearCart = () => commitCart([]);

  const totalCartCount = cart.reduce((sum, item) => sum + (item.quantity || 1), 0);

  const renderPage = () => {
    if (activePage.startsWith('policy-')) return <PolicyPage page={activePage.slice(7)} shopInfo={shopInfo}/>;
    switch (activePage) {
      case 'home':
        return (
          <HomePage
            products={allStoreProducts}
            setActivePage={setActivePage} 
            onSelectCategory={(catSlug) => {
              setSelectedCategory(catSlug);
              setActivePage('products');
            }}
            onShowToast={showToast} 
            onAddToCart={handleAddToCart}
            onBuyNow={handleBuyNow}
            onSelectProduct={setSelectedProductForDetails}
            setSelectedProduct={setSelectedProductForDetails}
            repairServices={repairServices}
            shopInfo={shopInfo}
          />
        );
      case 'products':
        return (
          <ProductsPage
            products={allStoreProducts}
            catalogueLoading={catalogueLoading}
            catalogueError={catalogueError}
            onRetryCatalogue={retryCatalogue}
            selectedCategory={selectedCategory}
            setSelectedCategory={setSelectedCategory}
            onShowToast={showToast} 
            onAddToCart={handleAddToCart}
            onBuyNow={handleBuyNow}
            onSelectProduct={setSelectedProductForDetails}
            shopInfo={shopInfo}
          />
        );
      case 'accessories':
        return (
          <AccessoriesPage
            products={allStoreProducts}
            catalogueLoading={catalogueLoading}
            catalogueError={catalogueError}
            onRetryCatalogue={retryCatalogue}
            onShowToast={showToast} 
            onAddToCart={handleAddToCart}
            onBuyNow={handleBuyNow}
            onSelectProduct={setSelectedProductForDetails}
            shopInfo={shopInfo}
          />
        );
      case 'cart':
        return (
          <CartPage 
            cart={currentCart}
            stockPending={stockPending}
            stockError={catalogueError}
            retryCatalogue={retryCatalogue}
            checkoutDisabled={stockPending || invalidCart}
            onUpdateQuantity={handleUpdateCartQuantity}
            onRemoveItem={handleRemoveFromCart}
            onClearCart={handleClearCart}
            setActivePage={setActivePage}
            shopInfo={shopInfo}
          />
        );
      case 'checkout':
        if (catalogueLoading || catalogueError) return <section className="p-8 text-center">Catalogue verification unavailable. New checkout requires current stock and prices. <button className="outline-gold-btn" onClick={()=>setActivePage('products')}>Check catalogue</button><button className="outline-gold-btn" onClick={()=>setActivePage('my-orders')}>Recover existing payment</button></section>;
        if (invalidCart) return <section className="p-8 text-center">Some cart items are unavailable or exceed current stock. Review your cart. <button className="outline-gold-btn" onClick={()=>setActivePage('cart')}>Return to cart</button><button className="outline-gold-btn" onClick={()=>setActivePage('my-orders')}>Recover existing payment</button></section>;
        if (cart.some(phoneComingSoon)) return <section className="p-8 text-center">Phone sales — Coming Soon. Remove phones from your cart. <button onClick={() => setActivePage('cart')}>Return to cart</button></section>;
        return (
          <CheckoutPage key={formSession}
            products={allStoreProducts}
            cart={currentCart}
            currentUser={currentUser}
            onClearCart={handleClearCart}
            setActivePage={setActivePage}
            onShowToast={showToast}
            shopInfo={shopInfo}
          />
        );
      case 'reels':
        return <ReelsPage products={allStoreProducts} onSelectProduct={setSelectedProductForDetails} />;
      case 'notifications':
        return currentUser ? <NotificationCenter key={currentUser.uid} notifications={notifications} onNavigate={setActivePage} /> : <section className="container py-8"><button className="gold-btn" onClick={()=>setActivePage('login')}>Sign in to see notifications</button></section>;
      case 'my-repairs':
      case 'my-orders':
        return (
          <MyOrdersPage 
            key={formSession + ':' + activePage}
            initialTab={activePage==='my-repairs'?'repairs':'orders'}
            currentUser={currentUser} 
            setActivePage={setActivePage} 
            onShowToast={showToast} 
            shopInfo={shopInfo}
            products={allStoreProducts}
          />
        );
      case 'app-download':
        return (
          <AppDownloadPage 
            setActivePage={setActivePage}
            onShowToast={showToast}
            shopInfo={shopInfo}
          />
        );
      case 'repairs':
        return (
          <RepairBookingPage key={formSession}
            currentUser={currentUser} 
            setActivePage={setActivePage} 
            onShowToast={showToast}
            repairServices={repairServices}
            shopInfo={shopInfo}
          />
        );
      case 'old-phones':
        return <section className="py-24 px-6 text-center"><h2 className="text-2xl font-bold text-[#D4AF37]">Old Phone Sales &amp; Exchange</h2><p className="mt-4">Coming Soon</p></section>;
      case 'login':
        return (
          <LoginPage key={formSession}
            currentUser={currentUser} 
            setActivePage={setActivePage} 
            onShowToast={showToast} 
          />
        );
      case 'contact':
        return (
          <ContactPage key={formSession}
            currentUser={currentUser} 
            onShowToast={showToast} 
            shopInfo={shopInfo}
          />
        );
      case 'admin':
        if (!canOpenAdmin) return <section className="container py-8" role="status">{isAuthLoading?'Loading account…':'Return to the store.'}<button className="gold-btn ml-3" onClick={()=>setActivePage('home')}>Home</button></section>;
        return (
          <AdminDashboardPage key={currentUser.uid}
            currentUser={currentUser} 
            setActivePage={setActivePage} 
            onShowToast={showToast}
            repairServices={repairServices}
            shopInfo={shopInfo}
            products={allStoreProducts}
          />
        );
      default:
        return (
          <HomePage
            products={allStoreProducts}
            setActivePage={setActivePage} 
            onSelectCategory={(catSlug) => {
              setSelectedCategory(catSlug);
              setActivePage('products');
            }}
            onShowToast={showToast} 
            onAddToCart={handleAddToCart}
            onBuyNow={handleBuyNow}
            onSelectProduct={setSelectedProductForDetails}
            setSelectedProduct={setSelectedProductForDetails}
            repairServices={repairServices}
            shopInfo={shopInfo}
          />
        );
    }
  };

  return (
    <div className="min-h-screen flex flex-col bg-[#0A0A0A] text-[#F5F5F7] selection:bg-[#D4AF37] selection:text-black">
      {/* Navigation Header with Universal Search */}
      <Navbar
        unreadNotifications={notifications.unread} 
        activePage={activePage} 
        setActivePage={setActivePage} 
        currentUser={currentUser}
        cartCount={totalCartCount}
        onShowToast={showToast}
        allProducts={allStoreProducts}
        onSelectProduct={setSelectedProductForDetails}
        shopInfo={shopInfo}
      />

      {/* Main Page Body */}
      <main className="flex-1">
        {catalogueError && <div role="status" className="container py-2 text-sm text-amber-300">{catalogueError} Previously loaded catalogue may be outdated. <button className="underline" onClick={retryCatalogue}>Retry cloud sync</button></div>}
        <Suspense fallback={<p role="status" className="p-4">Loading…</p>}>
          {renderPage()}
        </Suspense>
      </main>

      {/* Footer */}
      <Footer setActivePage={setActivePage} shopInfo={shopInfo} currentUser={currentUser} />

      {/* Universal Product Details Modal (16-point feature set for EVERY product category) */}
      {selectedProductForDetails && (
        <ProductDetailsModal
          key={selectedProductForDetails.id}
          product={productsById.get(selectedProductForDetails.id) || {...selectedProductForDetails, stock: 0, inStock: false}}
          cart={cart}
          stockPending={stockPending}
          onClose={() => setSelectedProductForDetails(null)}
          onAddToCart={handleAddToCart}
          onBuyNow={handleBuyNow}
          onSelectProduct={setSelectedProductForDetails}
          allProducts={allStoreProducts}
          shopInfo={shopInfo}
        />
      )}

      {/* Global Toast Notification */}
      {toast.message && (
        <Toast
          message={toast.message}
          type={toast.type}
          onClose={() => setToast({ message: '', type: 'info' })}
        />
      )}
    </div>
  );
}