import { Routes } from '@angular/router';

import { adminGuard, customerGuard, sellerGuard } from './core/guards';

export const routes: Routes = [
  {
    path: '',
    title: 'Каталог — WozonB',
    loadComponent: () => import('./pages/catalog/catalog-page').then((m) => m.CatalogPage),
  },
  {
    path: 'products/:productId',
    title: 'Товар — WozonB',
    loadComponent: () =>
      import('./pages/product/product-detail-page').then((m) => m.ProductDetailPage),
  },
  {
    path: 'login',
    title: 'Вход — WozonB',
    loadComponent: () => import('./pages/auth/login-page').then((m) => m.LoginPage),
  },
  {
    path: 'register',
    title: 'Регистрация — WozonB',
    loadComponent: () => import('./pages/auth/register-page').then((m) => m.RegisterPage),
  },
  {
    path: 'account',
    canActivate: [customerGuard],
    loadComponent: () => import('./pages/account/account-layout').then((m) => m.AccountLayout),
    children: [
      {
        path: '',
        title: 'Личный кабинет — WozonB',
        loadComponent: () =>
          import('./pages/account/account-overview-page').then((m) => m.AccountOverviewPage),
      },
      {
        path: 'profile',
        title: 'Профиль — WozonB',
        loadComponent: () =>
          import('./pages/account/account-profile-page').then((m) => m.AccountProfilePage),
      },
      {
        path: 'orders',
        title: 'Заказы — WozonB',
        loadComponent: () => import('./pages/orders/orders-page').then((m) => m.OrdersPage),
      },
      {
        path: 'orders/:orderId',
        title: 'Заказ — WozonB',
        loadComponent: () =>
          import('./pages/orders/order-detail-page').then((m) => m.OrderDetailPage),
      },
      {
        path: 'wallet',
        title: 'Кошелёк — WozonB',
        loadComponent: () => import('./pages/wallet/wallet-page').then((m) => m.WalletPage),
      },
      {
        path: 'notifications',
        title: 'Уведомления — WozonB',
        loadComponent: () =>
          import('./pages/notifications/notifications-page').then((m) => m.NotificationsPage),
      },
    ],
  },
  {
    path: 'cart',
    title: 'Корзина — WozonB',
    loadComponent: () => import('./pages/cart/cart-page').then((m) => m.CartPage),
  },
  {
    path: 'wallet',
    redirectTo: 'account/wallet',
    pathMatch: 'full',
  },
  {
    path: 'orders',
    redirectTo: 'account/orders',
    pathMatch: 'full',
  },
  {
    path: 'orders/:orderId',
    title: 'Заказ — WozonB',
    canActivate: [customerGuard],
    loadComponent: () =>
      import('./pages/orders/order-detail-page').then((m) => m.OrderDetailPage),
  },
  {
    path: 'notifications',
    redirectTo: 'account/notifications',
    pathMatch: 'full',
  },
  {
    path: 'seller/login',
    title: 'Вход для продавца — WozonB',
    loadComponent: () =>
      import('./pages/seller/seller-login-page').then((m) => m.SellerLoginPage),
  },
  {
    path: 'seller',
    canActivate: [sellerGuard],
    loadComponent: () => import('./pages/seller/seller-layout').then((m) => m.SellerLayout),
    children: [
      {
        path: '',
        title: 'Кабинет продавца — WozonB',
        loadComponent: () =>
          import('./pages/seller/seller-overview-page').then((m) => m.SellerOverviewPage),
      },
      {
        path: 'products',
        title: 'Товары продавца — WozonB',
        loadComponent: () =>
          import('./pages/seller/seller-products-page').then((m) => m.SellerProductsPage),
      },
      {
        path: 'products/new',
        title: 'Новый товар — Кабинет продавца',
        loadComponent: () =>
          import('./pages/seller/seller-product-form-page').then((m) => m.SellerProductFormPage),
      },
      {
        path: 'products/:productId',
        title: 'Товар — Кабинет продавца',
        loadComponent: () =>
          import('./pages/seller/seller-product-form-page').then((m) => m.SellerProductFormPage),
      },
      {
        path: 'orders',
        title: 'Заказы продавца — WozonB',
        loadComponent: () =>
          import('./pages/seller/seller-orders-page').then((m) => m.SellerOrdersPage),
      },
      {
        path: 'orders/:orderId',
        title: 'Заказ продавца — WozonB',
        loadComponent: () =>
          import('./pages/seller/seller-order-detail-page').then((m) => m.SellerOrderDetailPage),
      },
      {
        path: 'profile',
        title: 'Профиль продавца — WozonB',
        loadComponent: () =>
          import('./pages/seller/seller-profile-page').then((m) => m.SellerProfilePage),
      },
    ],
  },
  {
    path: 'admin/login',
    title: 'Админка — вход',
    loadComponent: () =>
      import('./pages/admin/admin-login-page').then((m) => m.AdminLoginPage),
  },
  {
    path: 'admin',
    canActivate: [adminGuard],
    loadComponent: () => import('./pages/admin/admin-layout').then((m) => m.AdminLayout),
    children: [
      {
        path: '',
        title: 'Обзор — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-overview-page').then((m) => m.AdminOverviewPage),
      },
      {
        path: 'products',
        title: 'Товары и склад — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-products-page').then((m) => m.AdminProductsPage),
      },
      {
        path: 'products/new',
        title: 'Новый товар — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-product-form-page').then((m) => m.AdminProductFormPage),
      },
      {
        path: 'products/:productId',
        title: 'Товар — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-product-form-page').then((m) => m.AdminProductFormPage),
      },
      {
        path: 'orders',
        title: 'Заказы — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-orders-page').then((m) => m.AdminOrdersPage),
      },
      {
        path: 'orders/:orderId',
        title: 'Заказ — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-order-detail-page').then((m) => m.AdminOrderDetailPage),
      },
      {
        path: 'payments',
        title: 'Платежи — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-payments-page').then((m) => m.AdminPaymentsPage),
      },
      {
        path: 'payment-conflicts',
        title: 'Конфликты платежей — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-payment-conflicts-page').then(
            (m) => m.AdminPaymentConflictsPage,
          ),
      },
      {
        path: 'notifications',
        title: 'Уведомления — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-notifications-page').then((m) => m.AdminNotificationsPage),
      },
      {
        path: 'banners',
        title: 'Баннеры — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-banners-page').then((m) => m.AdminBannersPage),
      },
      {
        path: 'customers',
        title: 'Клиенты — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-customers-page').then((m) => m.AdminCustomersPage),
      },
      {
        path: 'sellers',
        title: 'Продавцы — Админка',
        loadComponent: () =>
          import('./pages/admin/admin-sellers-page').then((m) => m.AdminSellersPage),
      },
    ],
  },
  {
    path: '**',
    title: 'Страница не найдена — WozonB',
    loadComponent: () => import('./pages/not-found/not-found-page').then((m) => m.NotFoundPage),
  },
];
