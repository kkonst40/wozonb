export function orderStatusLabel(status: string): string {
  switch (status) {
    case 'CONFIRMED':
      return 'Подтверждён';
    case 'CANCELLED':
      return 'Отменён';
    case 'PENDING':
    default:
      return 'Ожидает оплаты';
  }
}

export function orderStatusClass(status: string): string {
  switch (status) {
    case 'CONFIRMED':
      return 'badge badge-success';
    case 'CANCELLED':
      return 'badge badge-danger';
    default:
      return 'badge badge-warning';
  }
}

export function paymentStatusLabel(status: string): string {
  switch (status) {
    case 'SUCCEEDED':
      return 'Оплачен';
    case 'DECLINED':
      return 'Отклонён';
    case 'FAILED':
      return 'Ошибка оплаты';
    case 'RECONCILIATION_REQUIRED':
      return 'Требует сверки';
    case 'RECONCILING':
      return 'Сверяется';
    case 'MANUAL_RECONCILIATION_REQUIRED':
      return 'Требует ручной сверки';
    case 'PROCESSING':
      return 'Обрабатывается';
    case 'TIMED_OUT':
      return 'Время оплаты истекло';
    case 'PENDING':
    default:
      return 'Ожидает обработки';
  }
}

export function paymentStatusClass(status: string): string {
  switch (status) {
    case 'SUCCEEDED':
      return 'badge badge-success';
    case 'DECLINED':
    case 'FAILED':
    case 'TIMED_OUT':
      return 'badge badge-danger';
    case 'RECONCILIATION_REQUIRED':
    case 'RECONCILING':
    case 'MANUAL_RECONCILIATION_REQUIRED':
    case 'PROCESSING':
    case 'PENDING':
    default:
      return 'badge badge-warning';
  }
}

export function notificationStatusLabel(status: string): string {
  switch (status) {
    case 'ACCEPTED':
      return 'Принято провайдером';
    case 'SENT':
      return 'Отправлено';
    case 'FAILED':
      return 'Ошибка';
    case 'PROCESSING':
      return 'Обрабатывается';
    case 'PENDING':
    default:
      return 'В очереди';
  }
}

export function notificationStatusClass(status: string): string {
  switch (status) {
    case 'ACCEPTED':
    case 'SENT':
      return 'badge badge-success';
    case 'FAILED':
      return 'badge badge-danger';
    default:
      return 'badge badge-warning';
  }
}

export function notificationTypeLabel(type: string): string {
  switch (type) {
    case 'ORDER_CREATED':
      return 'Заказ создан';
    case 'PAYMENT_SUCCEEDED':
      return 'Платёж прошёл';
    case 'PAYMENT_FAILED':
      return 'Платёж не прошёл';
    case 'PAYMENT_TIMED_OUT':
      return 'Платёж не подтверждён';
    default:
      return type;
  }
}

export function paymentConflictReasonLabel(reason: string): string {
  switch (reason) {
    case 'SUCCEEDED_AFTER_CANCELLED':
      return 'Оплата после отмены';
    case 'FAILED_AFTER_CONFIRMED':
      return 'Сбой оплаты после подтверждения';
    case 'OTHER_TERMINAL_CONFLICT':
      return 'Другое расхождение';
    default:
      return 'Расхождение результата оплаты';
  }
}

export function paymentConflictReasonClass(reason: string): string {
  switch (reason) {
    case 'SUCCEEDED_AFTER_CANCELLED':
      return 'badge badge-danger';
    case 'FAILED_AFTER_CONFIRMED':
      return 'badge badge-warning';
    default:
      return 'badge badge-warning';
  }
}

export function paymentConflictResolutionLabel(resolution: string | null): string {
  switch (resolution) {
    case 'ACKNOWLEDGED':
      return 'Принято к сведению';
    case 'REFUND_CONFIRMED':
      return 'Возврат подтверждён';
    default:
      return resolution || '—';
  }
}

export function paymentConflictResolutionClass(resolution: string | null): string {
  return resolution === 'REFUND_CONFIRMED' ? 'badge badge-success' : 'badge badge-accent';
}

export function paymentResultEventLabel(eventType: string): string {
  switch (eventType) {
    case 'PaymentSucceeded':
      return 'Оплата прошла';
    case 'PaymentFailed':
      return 'Оплата не прошла';
    case 'PaymentTimedOut':
      return 'Время оплаты истекло';
    default:
      return 'Результат оплаты';
  }
}
