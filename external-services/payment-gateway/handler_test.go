package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestPaymentMethodHTTPFlow(t *testing.T) {
	service, _ := newTestService(t)
	handler := NewHandler(service, "token")

	mux := http.NewServeMux()
	mux.HandleFunc("POST /v1/payment_methods", handler.CreatePaymentMethod)
	mux.HandleFunc("GET /v1/payment_methods/{id}", handler.GetPaymentMethod)
	mux.HandleFunc("POST /v1/payment_methods/{id}/confirm", handler.ConfirmPaymentMethod)
	mux.HandleFunc("POST /v1/charges", handler.Charge)
	mux.HandleFunc("GET /v1/charges/lookup", handler.LookupCharge)
	server := httptest.NewServer(mux)
	defer server.Close()

	createBody := `{
		"customerId": "customer-http",
		"card": {"number": "4242424242424242", "expMonth": 12, "expYear": 2030, "cvv": "123", "holder": "JOHN DOE"},
		"mandate": {"type": "UNSCHEDULED", "termsVersion": "2026-12"}
	}`
	create := request(t, server.Config.Handler, http.MethodPost, server.URL+"/v1/payment_methods", createBody, map[string]string{
		"Authorization":   "Bearer token",
		"Idempotency-Key": "setup:http",
	})
	if create.Code != http.StatusAccepted {
		t.Fatalf("create status = %d, want 202; body = %s", create.Code, create.Body.String())
	}
	var method PaymentMethodRecord
	if err := json.Unmarshal(create.Body.Bytes(), &method); err != nil {
		t.Fatalf("decode method: %v", err)
	}
	if method.Status != "REQUIRES_ACTION" || method.Challenge == nil {
		t.Fatalf("unexpected method: %+v", method)
	}

	confirm := request(t, server.Config.Handler, http.MethodPost,
		server.URL+"/v1/payment_methods/"+method.PaymentMethodID+"/confirm",
		`{"challengeId":"`+method.Challenge.ChallengeID+`"}`,
		map[string]string{"Authorization": "Bearer token"})
	if confirm.Code != http.StatusOK {
		t.Fatalf("confirm status = %d, body = %s", confirm.Code, confirm.Body.String())
	}
	var confirmed PaymentMethodRecord
	if err := json.Unmarshal(confirm.Body.Bytes(), &confirmed); err != nil {
		t.Fatalf("decode confirmed method: %v", err)
	}
	if confirmed.Status != "ACTIVE" || confirmed.Challenge != nil || confirmed.MandateID == "" || confirmed.NetworkTransactionID == "" {
		t.Fatalf("unexpected confirmed method: %+v", confirmed)
	}

	get := request(t, server.Config.Handler, http.MethodGet, server.URL+"/v1/payment_methods/"+confirmed.PaymentMethodID, "", map[string]string{
		"Authorization": "Bearer token",
	})
	if get.Code != http.StatusOK {
		t.Fatalf("get status = %d, body = %s", get.Code, get.Body.String())
	}

	chargeBody := `{
		"paymentId": "payment-http",
		"orderId": "order-http",
		"customerId": "customer-http",
		"paymentMethodId": "` + confirmed.PaymentMethodID + `",
		"mandateId": "` + confirmed.MandateID + `",
		"amount": 42.50,
		"currency": "USD",
		"capture": true,
		"initiator": "MERCHANT",
		"storedCredential": {
			"reason": "UNSCHEDULED",
			"usage": "SUBSEQUENT",
			"previousTransactionId": "` + confirmed.NetworkTransactionID + `"
		}
	}`
	charge := request(t, server.Config.Handler, http.MethodPost, server.URL+"/v1/charges", chargeBody, map[string]string{
		"Authorization":   "Bearer token",
		"Idempotency-Key": "payment:http",
	})
	if charge.Code != http.StatusOK {
		t.Fatalf("charge status = %d, body = %s", charge.Code, charge.Body.String())
	}
	var outcome chargeResponse
	if err := json.Unmarshal(charge.Body.Bytes(), &outcome); err != nil {
		t.Fatalf("decode charge: %v", err)
	}
	if outcome.Status != "APPROVED" || outcome.GatewayReference == "" {
		t.Fatalf("unexpected charge: %+v", outcome)
	}

	lookup := request(t, server.Config.Handler, http.MethodGet,
		server.URL+"/v1/charges/lookup?idempotencyKey=payment%3Ahttp", "", map[string]string{
			"Authorization": "Bearer token",
		})
	if lookup.Code != http.StatusOK {
		t.Fatalf("lookup status = %d, body = %s", lookup.Code, lookup.Body.String())
	}
	var lookedUp chargeResponse
	if err := json.Unmarshal(lookup.Body.Bytes(), &lookedUp); err != nil {
		t.Fatalf("decode lookup: %v", err)
	}
	if lookedUp.Status != outcome.Status || lookedUp.GatewayReference != outcome.GatewayReference {
		t.Fatalf("lookup returned different charge: %+v", lookedUp)
	}
}

func TestPaymentMethodConfirmHTTPFlow(t *testing.T) {
	service, _ := newTestService(t)
	handler := NewHandler(service, "token")
	mux := http.NewServeMux()
	mux.HandleFunc("POST /v1/payment_methods", handler.CreatePaymentMethod)
	mux.HandleFunc("POST /v1/payment_methods/{id}/confirm", handler.ConfirmPaymentMethod)
	server := httptest.NewServer(mux)
	defer server.Close()

	create := request(t, server.Config.Handler, http.MethodPost, server.URL+"/v1/payment_methods", `{
		"customerId": "customer-3ds",
		"card": {"number": "4242424242424242", "expMonth": 12, "expYear": 2030, "cvv": "123", "holder": "JOHN DOE"},
		"mandate": {"type": "UNSCHEDULED", "termsVersion": "2026-12"}
	}`, map[string]string{
		"Authorization":   "Bearer token",
		"Idempotency-Key": "setup:3ds",
	})
	if create.Code != http.StatusAccepted {
		t.Fatalf("create status = %d, body = %s", create.Code, create.Body.String())
	}
	var method PaymentMethodRecord
	if err := json.Unmarshal(create.Body.Bytes(), &method); err != nil {
		t.Fatalf("decode method: %v", err)
	}
	if method.Status != "REQUIRES_ACTION" || method.Challenge == nil {
		t.Fatalf("unexpected method: %+v", method)
	}

	emptyConfirm := request(t, server.Config.Handler, http.MethodPost,
		server.URL+"/v1/payment_methods/"+method.PaymentMethodID+"/confirm",
		`{}`,
		map[string]string{"Authorization": "Bearer token"},
	)
	if emptyConfirm.Code != http.StatusBadRequest {
		t.Fatalf("empty confirm status = %d, want 400; body = %s", emptyConfirm.Code, emptyConfirm.Body.String())
	}

	confirm := request(t, server.Config.Handler, http.MethodPost,
		server.URL+"/v1/payment_methods/"+method.PaymentMethodID+"/confirm",
		`{"challengeId":"`+method.Challenge.ChallengeID+`"}`,
		map[string]string{"Authorization": "Bearer token"},
	)
	if confirm.Code != http.StatusOK {
		t.Fatalf("confirm status = %d, body = %s", confirm.Code, confirm.Body.String())
	}
	var confirmed PaymentMethodRecord
	if err := json.Unmarshal(confirm.Body.Bytes(), &confirmed); err != nil {
		t.Fatalf("decode confirmed: %v", err)
	}
	if confirmed.Status != "ACTIVE" || confirmed.Challenge != nil || confirmed.MandateID == "" {
		t.Fatalf("unexpected confirmed method: %+v", confirmed)
	}
}

func TestExpiredCardReturnsCardExpiredHTTPError(t *testing.T) {
	service, _ := newTestService(t)
	handler := NewHandler(service, "token")
	mux := http.NewServeMux()
	mux.HandleFunc("POST /v1/payment_methods", handler.CreatePaymentMethod)
	server := httptest.NewServer(mux)
	defer server.Close()

	create := request(t, server.Config.Handler, http.MethodPost, server.URL+"/v1/payment_methods", `{
		"customerId": "customer-expired",
		"card": {"number": "4242424242424242", "expMonth": 12, "expYear": 2000, "cvv": "123", "holder": "JOHN DOE"},
		"mandate": {"type": "UNSCHEDULED", "termsVersion": "2026-12"}
	}`, map[string]string{
		"Authorization":   "Bearer token",
		"Idempotency-Key": "setup:expired-http",
	})
	if create.Code != http.StatusBadRequest {
		t.Fatalf("create expired status = %d, want 400; body = %s", create.Code, create.Body.String())
	}
	var response errorResponse
	if err := json.Unmarshal(create.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode expired error: %v", err)
	}
	if response.Error.Code != "card_expired" {
		t.Fatalf("expired code = %s, want card_expired", response.Error.Code)
	}
}

func TestUnknownPaymentMethodHTTPStatusCodes(t *testing.T) {
	service, _ := newTestService(t)
	handler := NewHandler(service, "token")
	mux := http.NewServeMux()
	mux.HandleFunc("GET /v1/payment_methods/{id}", handler.GetPaymentMethod)
	mux.HandleFunc("POST /v1/payment_methods/{id}/confirm", handler.ConfirmPaymentMethod)
	mux.HandleFunc("POST /v1/charges", handler.Charge)
	server := httptest.NewServer(mux)
	defer server.Close()

	auth := map[string]string{"Authorization": "Bearer token"}

	get := request(t, server.Config.Handler, http.MethodGet,
		server.URL+"/v1/payment_methods/pm_missing", "", auth)
	if get.Code != http.StatusNotFound {
		t.Fatalf("get unknown status = %d, want 404; body = %s", get.Code, get.Body.String())
	}
	var getError errorResponse
	if err := json.Unmarshal(get.Body.Bytes(), &getError); err != nil {
		t.Fatalf("decode get error: %v", err)
	}
	if getError.Error.Code != "payment_method_not_found" {
		t.Fatalf("get unknown code = %s, want payment_method_not_found", getError.Error.Code)
	}

	confirm := request(t, server.Config.Handler, http.MethodPost,
		server.URL+"/v1/payment_methods/pm_missing/confirm",
		`{"challengeId":"ch_missing"}`, auth)
	if confirm.Code != http.StatusNotFound {
		t.Fatalf("confirm unknown status = %d, want 404; body = %s", confirm.Code, confirm.Body.String())
	}

	chargeBody := `{
		"paymentId": "payment-unknown",
		"orderId": "order-unknown",
		"customerId": "customer-unknown",
		"paymentMethodId": "pm_missing",
		"mandateId": "mandate_missing",
		"amount": 42.50,
		"currency": "USD",
		"capture": true,
		"initiator": "MERCHANT",
		"storedCredential": {
			"reason": "UNSCHEDULED",
			"usage": "SUBSEQUENT",
			"previousTransactionId": "nti_missing"
		}
	}`
	charge := request(t, server.Config.Handler, http.MethodPost,
		server.URL+"/v1/charges", chargeBody, map[string]string{
			"Authorization":   "Bearer token",
			"Idempotency-Key": "payment:unknown",
		})
	if charge.Code != http.StatusBadRequest {
		t.Fatalf("charge unknown status = %d, want 400; body = %s", charge.Code, charge.Body.String())
	}
	var chargeError errorResponse
	if err := json.Unmarshal(charge.Body.Bytes(), &chargeError); err != nil {
		t.Fatalf("decode charge error: %v", err)
	}
	if chargeError.Error.Code != "invalid_payment_method" {
		t.Fatalf("charge unknown code = %s, want invalid_payment_method", chargeError.Error.Code)
	}
}

func request(t *testing.T, handler http.Handler, method, url, body string, headers map[string]string) *httptest.ResponseRecorder {
	t.Helper()
	var buffer *bytes.Buffer
	if body == "" {
		buffer = bytes.NewBuffer(nil)
	} else {
		buffer = bytes.NewBufferString(body)
	}
	req, err := http.NewRequest(method, url, buffer)
	if err != nil {
		t.Fatalf("NewRequest: %v", err)
	}
	for key, value := range headers {
		req.Header.Set(key, value)
	}
	if body != "" {
		req.Header.Set("Content-Type", "application/json")
	}
	recorder := httptest.NewRecorder()
	handler.ServeHTTP(recorder, req)
	return recorder
}
