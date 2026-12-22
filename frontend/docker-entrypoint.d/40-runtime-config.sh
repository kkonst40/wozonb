#!/bin/sh
set -eu

API_BASE_URL="${API_BASE_URL:-/api}"
PAYMENT_GATEWAY_HOSTED_URL="${PAYMENT_GATEWAY_HOSTED_URL:-http://localhost:8082/hosted}"

cat > /usr/share/nginx/html/config.js <<EOF
window.__APP_CONFIG__ = {
  apiBaseUrl: '${API_BASE_URL}',
  paymentGatewayHostedUrl: '${PAYMENT_GATEWAY_HOSTED_URL}'
};
EOF
