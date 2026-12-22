package main

import (
	"encoding/json"
	"net/http"
	"strings"
	"testing"
)

func hostedTestMux(service *Service) http.Handler {
	handler := NewHandler(service, "token")
	mux := http.NewServeMux()
	mux.HandleFunc("GET /hosted", handler.HostedPage)
	mux.HandleFunc("POST /hosted/api/payment_methods", handler.HostedCreatePaymentMethod)
	mux.HandleFunc("POST /hosted/api/payment_methods/{id}/confirm", handler.HostedConfirmPaymentMethod)
	return mux
}

func TestHostedPageIsServedWithoutAuthentication(t *testing.T) {
	service, _ := newTestService(t)
	mux := hostedTestMux(service)

	recorder := request(t, mux, http.MethodGet, "/hosted", "", nil)
	if recorder.Code != http.StatusOK {
		t.Fatalf("hosted page status = %d, want 200", recorder.Code)
	}
	if contentType := recorder.Header().Get("Content-Type"); !strings.HasPrefix(contentType, "text/html") {
		t.Fatalf("hosted page content-type = %q", contentType)
	}
	body := recorder.Body.String()
	for _, marker := range []string{
		"id=\"card-form\"",
		"/hosted/api/payment_methods",
		"4242424242424242",
		"5555555555554444",
		"Для любой карты при привязке требуется подтверждение 3DS",
	} {
		if !strings.Contains(body, marker) {
			t.Fatalf("hosted page missing marker %q", marker)
		}
	}
}

func TestHostedPaymentMethodFlowReturnsOnlySafeFields(t *testing.T) {
	service, _ := newTestService(t)
	mux := hostedTestMux(service)

	create := request(t, mux, http.MethodPost, "/hosted/api/payment_methods", `{
		"customerId": "customer-hosted",
		"card": {"number": "4242424242424242", "expMonth": 12, "expYear": 2030, "cvv": "123", "holder": "JOHN DOE"},
		"mandate": {"type": "UNSCHEDULED", "termsVersion": "2026-12"}
	}`, map[string]string{"Idempotency-Key": "hosted:ok"})
	if create.Code != http.StatusAccepted {
		t.Fatalf("create status = %d, body = %s", create.Code, create.Body.String())
	}
	var response hostedPaymentMethodResponse
	if err := json.Unmarshal(create.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if !strings.HasPrefix(response.PaymentMethodID, "pm_") ||
		response.Status != "REQUIRES_ACTION" ||
		response.Challenge == nil ||
		response.Challenge.ChallengeID == "" {
		t.Fatalf("unexpected response: %+v", response)
	}
	if response.Card.Brand != "visa" || response.Card.Last4 != "4242" {
		t.Fatalf("unexpected card: %+v", response.Card)
	}
	assertHostedResponseSafe(t, create.Body.Bytes())

	confirm := request(t, mux, http.MethodPost,
		"/hosted/api/payment_methods/"+response.PaymentMethodID+"/confirm",
		`{"challengeId":"`+response.Challenge.ChallengeID+`"}`, nil)
	if confirm.Code != http.StatusOK {
		t.Fatalf("confirm status = %d, body = %s", confirm.Code, confirm.Body.String())
	}
	var confirmed hostedPaymentMethodResponse
	if err := json.Unmarshal(confirm.Body.Bytes(), &confirmed); err != nil {
		t.Fatalf("decode confirm response: %v", err)
	}
	if confirmed.Status != "ACTIVE" || confirmed.Challenge != nil ||
		confirmed.PaymentMethodID != response.PaymentMethodID {
		t.Fatalf("unexpected confirmed response: %+v", confirmed)
	}
	assertHostedResponseSafe(t, confirm.Body.Bytes())
}

func assertHostedResponseSafe(t *testing.T, body []byte) {
	t.Helper()
	var raw map[string]any
	if err := json.Unmarshal(body, &raw); err != nil {
		t.Fatalf("decode raw response: %v", err)
	}
	for _, forbidden := range []string{"customerId", "mandateId", "networkTransactionId", "fingerprint", "requestHash", "number", "cvv"} {
		if _, exists := raw[forbidden]; exists {
			t.Fatalf("hosted response exposes forbidden field %q: %s", forbidden, string(body))
		}
	}
	if strings.Contains(string(body), "4242424242424242") {
		t.Fatal("hosted response contains the full card number")
	}
}

func TestHostedThreeDSFlowCompletesInsideGateway(t *testing.T) {
	service, _ := newTestService(t)
	mux := hostedTestMux(service)

	create := request(t, mux, http.MethodPost, "/hosted/api/payment_methods", `{
		"customerId": "customer-hosted-3ds",
		"card": {"number": "5555555555554444", "expMonth": 12, "expYear": 2030, "cvv": "123", "holder": "JOHN DOE"},
		"mandate": {"type": "UNSCHEDULED", "termsVersion": "2026-12"}
	}`, map[string]string{"Idempotency-Key": "hosted:3ds"})
	if create.Code != http.StatusAccepted {
		t.Fatalf("create status = %d, body = %s", create.Code, create.Body.String())
	}
	var created hostedPaymentMethodResponse
	if err := json.Unmarshal(create.Body.Bytes(), &created); err != nil {
		t.Fatalf("decode create: %v", err)
	}
	if created.Status != "REQUIRES_ACTION" || created.Challenge == nil || created.Challenge.ChallengeID == "" {
		t.Fatalf("expected 3DS challenge: %+v", created)
	}

	confirm := request(t, mux, http.MethodPost,
		"/hosted/api/payment_methods/"+created.PaymentMethodID+"/confirm",
		`{"challengeId":"`+created.Challenge.ChallengeID+`"}`, nil)
	if confirm.Code != http.StatusOK {
		t.Fatalf("confirm status = %d, body = %s", confirm.Code, confirm.Body.String())
	}
	var confirmed hostedPaymentMethodResponse
	if err := json.Unmarshal(confirm.Body.Bytes(), &confirmed); err != nil {
		t.Fatalf("decode confirm: %v", err)
	}
	if confirmed.Status != "ACTIVE" || confirmed.Challenge != nil {
		t.Fatalf("expected active method after 3DS: %+v", confirmed)
	}
	if confirmed.PaymentMethodID != created.PaymentMethodID {
		t.Fatalf("payment method id changed: %s -> %s", created.PaymentMethodID, confirmed.PaymentMethodID)
	}
}

func TestHostedEndpointsRequireIdempotencyKeyAndKnownMethod(t *testing.T) {
	service, _ := newTestService(t)
	mux := hostedTestMux(service)

	missingKey := request(t, mux, http.MethodPost, "/hosted/api/payment_methods", `{
		"customerId": "customer-hosted", "card": {"number": "4242424242424242", "expMonth": 12, "expYear": 2030, "cvv": "123", "holder": "JOHN DOE"},
		"mandate": {"type": "UNSCHEDULED", "termsVersion": "2026-12"}
	}`, nil)
	if missingKey.Code != http.StatusBadRequest || !strings.Contains(missingKey.Body.String(), "missing_idempotency_key") {
		t.Fatalf("missing key response = %d %s", missingKey.Code, missingKey.Body.String())
	}

	unknown := request(t, mux, http.MethodPost, "/hosted/api/payment_methods/pm_missing/confirm",
		`{"challengeId":"ch_missing"}`, nil)
	if unknown.Code != http.StatusNotFound {
		t.Fatalf("unknown confirm status = %d, body = %s", unknown.Code, unknown.Body.String())
	}
}
