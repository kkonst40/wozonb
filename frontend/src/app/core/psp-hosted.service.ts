import { Injectable } from '@angular/core';

import { APP_CONFIG } from './config';

interface PspMessage {
  type?: string;
  providerPaymentMethodId?: unknown;
  status?: unknown;
}

@Injectable({ providedIn: 'root' })
export class PspHostedService {
  /**
   * Opens the mock PSP hosted page in a popup and waits for the token via
   * postMessage. Card data never enters this application.
   */
  bindCard(customerId: string): Promise<string> {
    return new Promise<string>((resolve, reject) => {
      const hostedUrl = new URL(APP_CONFIG.paymentGatewayHostedUrl, window.location.href);
      const pspOrigin = hostedUrl.origin;
      hostedUrl.searchParams.set('customerId', customerId);
      hostedUrl.searchParams.set('origin', window.location.origin);

      const popup = window.open(
        hostedUrl.toString(),
        'psp-hosted-card',
        'popup=yes,width=520,height=780,resizable=yes,scrollbars=yes',
      );
      if (!popup) {
        reject(new Error('Не удалось открыть окно оплаты. Разрешите всплывающие окна.'));
        return;
      }

      let settled = false;
      let closePoll: number | undefined;
      let timeoutId: number | undefined;

      const cleanup = () => {
        window.removeEventListener('message', onMessage);
        if (closePoll !== undefined) {
          window.clearInterval(closePoll);
        }
        if (timeoutId !== undefined) {
          window.clearTimeout(timeoutId);
        }
      };

      const finish = (token?: string, error?: Error) => {
        if (settled) {
          return;
        }
        settled = true;
        cleanup();
        try {
          popup.close();
        } catch {
          // Popup may already be closed by the user.
        }
        if (token) {
          resolve(token);
        } else {
          reject(error ?? new Error('Привязка карты отменена'));
        }
      };

      const onMessage = (event: MessageEvent) => {
        if (event.origin !== pspOrigin) {
          return;
        }
        const data = event.data as PspMessage | null;
        if (
          !data ||
          data.type !== 'psp.payment_method' ||
          typeof data.providerPaymentMethodId !== 'string' ||
          !data.providerPaymentMethodId
        ) {
          return;
        }
        finish(data.providerPaymentMethodId);
      };

      window.addEventListener('message', onMessage);
      closePoll = window.setInterval(() => {
        if (popup.closed) {
          finish(undefined, new Error('Окно оплаты закрыто'));
        }
      }, 500);
      timeoutId = window.setTimeout(
        () => finish(undefined, new Error('Время ожидания привязки карты истекло')),
        5 * 60 * 1000,
      );
    });
  }
}
