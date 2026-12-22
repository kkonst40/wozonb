package main

import (
	_ "embed"
	"net/http"
	"strings"
)

//go:embed hosted.html
var hostedPageHTML []byte

type hostedPaymentMethodResponse struct {
	PaymentMethodID string           `json:"paymentMethodId"`
	Status          string           `json:"status"`
	Challenge       *hostedChallenge `json:"challenge,omitempty"`
	Card            hostedCard       `json:"card"`
}

type hostedChallenge struct {
	ChallengeID string `json:"challengeId"`
}

type hostedCard struct {
	Brand    string `json:"brand"`
	Last4    string `json:"last4"`
	ExpMonth int    `json:"expMonth"`
	ExpYear  int    `json:"expYear"`
}

func (h *Handler) HostedPage(w http.ResponseWriter, _ *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Referrer-Policy", "no-referrer")
	w.Header().Set(
		"Content-Security-Policy",
		"default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors *; base-uri 'none'; form-action 'self'",
	)
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(hostedPageHTML)
}

// HostedCreatePaymentMethod is the browser-facing tokenization endpoint used by
// the mock PSP hosted page. Unlike /v1/payment_methods it intentionally does not
// require the merchant bearer token: the card form is served by the PSP itself.
func (h *Handler) HostedCreatePaymentMethod(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	idempotencyKey := strings.TrimSpace(r.Header.Get("Idempotency-Key"))
	if idempotencyKey == "" {
		writeError(w, http.StatusBadRequest, "missing_idempotency_key", "Idempotency-Key header is required")
		return
	}
	var request PaymentMethodRequest
	if err := decodeJSON(w, r, &request); err != nil {
		writeError(w, http.StatusBadRequest, "invalid_request", err.Error())
		return
	}
	record, err := h.service.CreatePaymentMethod(idempotencyKey, request)
	if err != nil {
		writeServiceError(w, err)
		return
	}
	status := http.StatusCreated
	if record.Status == "REQUIRES_ACTION" {
		status = http.StatusAccepted
	}
	writeJSON(w, status, toHostedPaymentMethodResponse(record))
}

// HostedConfirmPaymentMethod simulates a bank/3DS challenge completed inside
// the hosted PSP page.
func (h *Handler) HostedConfirmPaymentMethod(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	var request confirmRequest
	if err := decodeOptionalJSON(w, r, &request); err != nil {
		writeError(w, http.StatusBadRequest, "invalid_request", err.Error())
		return
	}
	record, err := h.service.ConfirmPaymentMethod(r.PathValue("id"), request.ChallengeID)
	if err != nil {
		writePaymentMethodLookupError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, toHostedPaymentMethodResponse(record))
}

func toHostedPaymentMethodResponse(record PaymentMethodRecord) hostedPaymentMethodResponse {
	response := hostedPaymentMethodResponse{
		PaymentMethodID: record.PaymentMethodID,
		Status:          record.Status,
		Card: hostedCard{
			Brand:    record.Card.Brand,
			Last4:    record.Card.Last4,
			ExpMonth: record.Card.ExpMonth,
			ExpYear:  record.Card.ExpYear,
		},
	}
	if record.Challenge != nil {
		response.Challenge = &hostedChallenge{ChallengeID: record.Challenge.ChallengeID}
	}
	return response
}
