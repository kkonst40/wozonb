export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface MediaImage {
  id: string;
  primary: boolean;
  position: number;
  originalUrl: string;
  largeUrl: string;
  mediumUrl: string;
  thumbUrl: string;
  contentType: string;
  width: number;
  height: number;
}

export interface Customer {
  customerId: string;
  email: string;
  name: string | null;
  createdAt: string;
  updatedAt: string;
  avatar?: MediaImage | null;
}

export interface Seller {
  sellerId: string;
  name: string;
  email: string;
  createdAt: string;
  updatedAt: string;
  logo?: MediaImage | null;
}

export interface SellerOrderItem {
  lineNumber: number;
  productId: string;
  productName: string;
  quantity: number;
  unitPrice: number;
  lineTotal: number;
}

export interface SellerOrderSummary {
  orderId: string;
  status: OrderStatus;
  currency: string;
  createdAt: string;
  cancellationReason: string | null;
  itemCount: number;
  totalQuantity: number;
  sellerTotalAmount: number;
}

export interface SellerOrderDetail extends SellerOrderSummary {
  items: SellerOrderItem[];
}

export interface SellerRevenueCurrency {
  currency: string;
  confirmedRevenue: number;
  confirmedOrders: number;
  pendingAmount: number;
  pendingOrders: number;
  cancelledOrders: number;
}

export interface SellerRevenue {
  items: SellerRevenueCurrency[];
}

export interface RegisterRequest {
  email: string;
  name?: string | null;
  password: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface SellerLoginRequest {
  email: string;
  password: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export interface CustomerAuthResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  customer: Customer;
}

export interface SellerAuthResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  seller: Seller;
}

export interface Product {
  id: string;
  sku: string;
  sellerId: string;
  name: string;
  description: string | null;
  unitPrice: number;
  currency: string;
  active: boolean;
  availableQuantity: number;
  lowStock: boolean;
  images?: MediaImage[];
}

export type CartUnavailableReason =
  | 'product_not_found'
  | 'product_inactive'
  | 'out_of_stock'
  | 'insufficient_stock';

export interface CartItem {
  productId: string;
  quantity: number;
  available: boolean;
  unavailableReason: CartUnavailableReason | null;
  product: Product | null;
  lineTotal: number | null;
}

export interface Cart {
  items: CartItem[];
  totalQuantity: number;
  totalAmount: number;
  currency: string | null;
  updatedAt: string | null;
}

export interface AddCartItemRequest {
  productId: string;
  quantity: number;
}

export interface SetCartItemRequest {
  quantity: number;
}

export interface MergeCartItemRequest {
  productId: string;
  quantity: number;
}

export interface MergeCartRequest {
  items: MergeCartItemRequest[];
}

export interface PaymentMethod {
  id: string;
  brand: string;
  last4: string;
  expMonth: number;
  expYear: number;
  status: string;
  isDefault: boolean;
  createdAt: string;
  revokedAt: string | null;
}

export type PaymentStatus = 'PENDING' | 'SUCCEEDED' | 'DECLINED' | 'FAILED';

export interface Payment {
  paymentId: string;
  orderId: string;
  status: PaymentStatus;
  amount: number;
  currency: string;
  cardBrand: string | null;
  cardLast4: string | null;
  failureReason: string | null;
  createdAt: string;
  completedAt: string | null;
}

export type OrderStatus = 'PENDING' | 'CONFIRMED' | 'CANCELLED';

export interface OrderItem {
  lineNumber: number;
  productId: string;
  productName: string;
  quantity: number;
  unitPrice: number;
}

export interface Order {
  id: string;
  customerId: string;
  paymentMethodId: string;
  status: OrderStatus;
  currency: string;
  totalAmount: number;
  createdAt: string;
  cancellationReason: string | null;
  items: OrderItem[];
}

export interface OrderSummary {
  id: string;
  customerId: string;
  paymentMethodId: string;
  status: OrderStatus;
  currency: string;
  totalAmount: number;
  createdAt: string;
  cancellationReason: string | null;
}

export interface OrderDetail {
  order: Order;
  payment: Payment | null;
  notifications: Notification[];
}

export interface Notification {
  id: string;
  orderId: string;
  type: string;
  subject: string;
  body: string;
  status: string;
  createdAt: string;
  readAt: string | null;
}

export interface ReadAllResponse {
  updated: number;
}

export interface CreateOrderItemRequest {
  productId: string;
  quantity: number;
}

export interface CreateOrderRequest {
  paymentMethodId: string;
  currency: string;
  items: CreateOrderItemRequest[];
}

export interface AdminProduct extends Product {
  lowStockThreshold: number | null;
  stockVersion: number;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface AdminProductStock {
  productId: string;
  onHand: number;
  reserved: number;
  available: number;
  lowStockThreshold: number | null;
  lowStock: boolean;
  stockVersion: number;
  updatedAt: string;
}

export interface AdminPayment {
  paymentId: string;
  orderId: string;
  customerId: string;
  status: string;
  amount: number;
  currency: string;
  paymentMethodId: string | null;
  cardBrand: string | null;
  cardLast4: string | null;
  declineCode: string | null;
  lastError: string | null;
  gatewayReference: string | null;
  attemptCount: number;
  reconciliationAttemptCount: number;
  manualRetryCount: number;
  manualReconciliationSince: string | null;
  createdAt: string;
  completedAt: string | null;
}

export interface AdminNotification extends Notification {
  paymentId: string | null;
  customerId: string | null;
  channel: string;
  recipient: string;
  attemptCount: number;
  lastError: string | null;
  acceptedAt: string | null;
  sentAt: string | null;
}

export interface ManualReconciliationQueueItem {
  paymentId: string;
  orderId: string;
  status: string;
  attemptCount: number;
  reconciliationAttemptCount: number;
  manualRetryCount: number;
  manualReconciliationSince: string | null;
  amount: number;
  currency: string;
  lastError: string | null;
  createdAt: string;
}

export interface ManualReconciliationResult {
  paymentId: string;
  orderId: string;
  status: string;
  outcome: string;
  manualRetryCount: number;
  manualReconciliationSince: string | null;
  amount: number;
  currency: string;
  message: string | null;
  createdAt: string;
}

export interface AdminOrderDetail {
  order: Order;
  payment: AdminPayment | null;
  notifications: AdminNotification[];
}

export type PaymentConflictReason =
  | 'SUCCEEDED_AFTER_CANCELLED'
  | 'FAILED_AFTER_CONFIRMED'
  | 'OTHER_TERMINAL_CONFLICT';

export type PaymentConflictResolution = 'ACKNOWLEDGED' | 'REFUND_CONFIRMED';

export interface PaymentConflict {
  id: string;
  eventId: string;
  orderId: string;
  paymentId: string;
  reason: PaymentConflictReason | string;
  currentOrderStatus: OrderStatus | string;
  incomingStatus: string;
  eventType: string;
  amount: number;
  currency: string;
  detectedAt: string;
  resolvedAt: string | null;
  resolution: PaymentConflictResolution | string | null;
  resolvedBy: string | null;
  notes: string | null;
}

export interface ResolvePaymentConflictRequest {
  resolution: PaymentConflictResolution;
  operator: string;
  note: string;
}
