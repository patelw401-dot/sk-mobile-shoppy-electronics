import React, { useState, useEffect, lazy, Suspense } from 'react';
import Navbar from './components/Navbar';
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
  const [allStoreProducts, setAllStoreProducts] = useState([]);
  const [catalogueLoading, setCatalogueLoading] = useState(true);
  const [catalogueError, setCatalogueError] = useState(null);
  const [catalogueRevision, setCatalogueRevision] = useState(0);
  const retryCatalogue = () => { if (!catalogueLoading && catalogueError) setCatalogueRevision(n => n + 1); };
  const [repairServices, setRepairServices] = useState(DEFAULT_REPAIR_PRICING);
  const [shopInfo, setShopInfo] = useState(() => formatShopInfo(DEFAULT_SHOP_INFO));

  // Cart State with LocalStorage Persistence
  const [cart, setCart] = useState(() => {
    try {
      const saved = localStorage.getItem('sk_mobile_cart');
      const parsed=saved?JSON.parse(saved):[];return Array.isArray(parsed)?parsed.filter(i=>i&&typeof i.id==='string'&&Number.isSafeInteger(i.quantity)&&i.quantity>0&&i.quantity<=99):[];
    } catch (e) {
      console.warn('Failed to load cart from storage:', e);
      return [];
    }
  });

  useEffect(() => {
    try {
      localStorage.setItem('sk_mobile_cart', JSON.stringify(cart));
    } catch (e) {
      console.warn('Failed to persist cart to storage:', e);
    }
  }, [cart]);

  useEffect(() => {
    const unsubscribe = subscribeToAuthChanges((user) => {
      setCustomer(previous => customerSession(previous, user));
      setIsAuthLoading(false);
    });
    return () => unsubscribe();
  }, []);

  useEffect(() => {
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
  }, [catalogueRevision]);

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

  const phoneComingSoon = product => {const categories=[product?.categorySlug,product?.category].filter(v=>typeof v==='string'&&v.trim()).map(v=>v.toLowerCase().replace(/[^a-z0-9]/g,''));return !categories.length||categories.some(v=>/^(new|old|used|secondhand|refurbished|preowned)?(smartphones?|mobilephones?|mobiles?|phones?)$|^preowned$/.test(v));};
  const currentCart=cart.map(item=>{const p=allStoreProducts.find(x=>x.id===item.id);return p?{...item,price:p.price,stock:p.stock,inStock:p.inStock,category:p.category,categorySlug:p.categorySlug}:item;});
  const invalidCart=cart.some(item=>{const p=allStoreProducts.find(x=>x.id===item.id);return !p||phoneComingSoon(p)||p.inStock===false||!Number.isSafeInteger(p.stock)||p.stock<item.quantity||!Number.isSafeInteger(item.quantity)||item.quantity<1||item.quantity>99;});
  const handleAddToCart = (product, qty = 1) => {
    if (!product) return;
    if (phoneComingSoon(product)) { showToast("Phone sales — Coming Soon", "info"); return; }
    if (product.inStock === false || (product.stock !== undefined && product.stock <= 0)) {
      showToast(`${product.name} is currently out of stock.`, 'error');
      return;
    }

    setCart((prev) => {
      const existingIndex = prev.findIndex((item) => item.id === product.id);
      if (existingIndex !== -1) {
        const updated = [...prev];
        updated[existingIndex] = {
          ...updated[existingIndex],
          quantity: (updated[existingIndex].quantity || 1) + qty
        };
        return updated;
      }
      return [
        ...prev,
        {
          id: product.id,
          name: product.name,
          brand: product.brand || 'SK Mobile',
          category: product.category || 'smartphones',
          price: product.price,
          originalPrice: product.originalPrice,
          imageUrl: product.imageUrl || product.primaryImage || product.image || (Array.isArray(product.images) && product.images[0]) || '',
          quantity: qty,
          stock: product.stock,
          inStock: product.inStock
        }
      ];
    });
    showToast(`Added "${product.name}" to cart!`, 'success');
  };

  const handleUpdateCartQuantity = (productId, delta) => {
    setCart((prev) => {
      return prev
        .map((item) => {
          if (item.id === productId) {
            const newQty = (item.quantity || 1) + delta;
            return newQty > 0 ? { ...item, quantity: newQty } : null;
          }
          return item;
        })
        .filter(Boolean);
    });
  };

  const handleRemoveFromCart = (productId) => {
    setCart((prev) => prev.filter((item) => item.id !== productId));
    showToast('Item removed from cart.', 'info');
  };

  const handleClearCart = () => {
    setCart([]);
  };

  const handleBuyNow = (product, qty = 1) => {
    if (!product) return;
    if (phoneComingSoon(product)) { showToast("Phone sales — Coming Soon", "info"); return; }
    if (product.inStock === false || (product.stock !== undefined && product.stock <= 0)) {
      showToast(`${product.name} is currently out of stock.`, 'error');
      return;
    }

    // Ensure the item exists in the cart
    setCart((prev) => {
      const existingIndex = prev.findIndex((item) => item.id === product.id);
      if (existingIndex !== -1) {
        return prev;
      }
      return [
        ...prev,
        {
          id: product.id,
          name: product.name,
          brand: product.brand || 'SK Mobile',
          category: product.category || 'smartphones',
          price: product.price,
          originalPrice: product.originalPrice,
          imageUrl: product.imageUrl || product.primaryImage || product.image || (Array.isArray(product.images) && product.images[0]) || '',
          quantity: qty || 1,
          stock: product.stock,
          inStock: product.inStock
        }
      ];
    });

    setActivePage('checkout');
    window.scrollTo({ top: 0, behavior: 'smooth' });
    showToast(`Proceeding to checkout for ${product.name}`, 'info');
  };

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
          product={allStoreProducts.find(p=>p.id===selectedProductForDetails.id)||selectedProductForDetails}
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