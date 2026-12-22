export interface AppConfig {
  apiBaseUrl: string;
  paymentGatewayHostedUrl: string;
}

interface RuntimeConfig {
  __APP_CONFIG__?: Partial<AppConfig>;
}

const runtimeConfig = (globalThis as RuntimeConfig).__APP_CONFIG__ ?? {};

export const APP_CONFIG: AppConfig = {
  apiBaseUrl: (runtimeConfig.apiBaseUrl ?? '/api').replace(/\/$/, ''),
  paymentGatewayHostedUrl:
    runtimeConfig.paymentGatewayHostedUrl ?? 'http://localhost:8082/hosted',
};
