package main

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"strings"
)

type Handler struct {
	service *Service
	token   string
}

type chargeResponse struct {
	Status               string         `json:"status"`
	GatewayReference     string         `json:"gatewayReference,omitempty"`
	GatewayPaymentID     string         `json:"gatewayPaymentId,omitempty"`
	AuthorizationCode    string         `json:"authorizationCode,omitempty"`
	NetworkTransactionID string         `json:"networkTransactionId,omitempty"`
	Card                 *CardDetails   `json:"card,omitempty"`
	ThreeDSStatus        string         `json:"threeDSecureStatus,omitempty"`
	Error                *apiError      `json:"error,omitempty"`
	Request              *ChargeRequest `json:"request,omitempty"`
}

type paymentMethodResponse struct {
	PaymentMethodID      string      `json:"paymentMethodId"`
	CustomerID           string      `json:"customerId"`
	MandateID            string      `json:"mandateId,omitempty"`
	MandateType          string      `json:"mandateType"`
	TermsVersion         string      `json:"termsVersion"`
	NetworkTransactionID string      `json:"networkTransactionId,omitempty"`
	Status               string      `json:"status"`
	Challenge            *Challenge  `json:"challenge,omitempty"`
	Card                 CardDetails `json:"card"`
	CreatedAt            string      `json:"createdAt"`
}

type apiError struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

type errorResponse struct {
	Error apiError `json:"error"`
}

type confirmRequest struct {
	ChallengeID string `json:"challengeId"`
}

func NewHandler(service *Service, token string) *Handler {
	return &Handler{service: service, token: token}
}

func (h *Handler) CreatePaymentMethod(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	if !h.authorized(r) {
		writeError(w, http.StatusUnauthorized, "unauthorized", "Invalid or missing bearer token")
		return
	}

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
	writeJSON(w, status, toPaymentMethodResponse(record))
}

func (h *Handler) GetPaymentMethod(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	if !h.authorized(r) {
		writeError(w, http.StatusUnauthorized, "unauthorized", "Invalid or missing bearer token")
		return
	}

	record, err := h.service.GetPaymentMethod(r.PathValue("id"))
	if err != nil {
		writePaymentMethodLookupError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, toPaymentMethodResponse(record))
}

func (h *Handler) ConfirmPaymentMethod(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	if !h.authorized(r) {
		writeError(w, http.StatusUnauthorized, "unauthorized", "Invalid or missing bearer token")
		return
	}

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
	writeJSON(w, http.StatusOK, toPaymentMethodResponse(record))
}

func (h *Handler) Charge(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	if !h.authorized(r) {
		writeError(w, http.StatusUnauthorized, "unauthorized", "Invalid or missing bearer token")
		return
	}

	idempotencyKey := strings.TrimSpace(r.Header.Get("Idempotency-Key"))
	if idempotencyKey == "" {
		writeError(w, http.StatusBadRequest, "missing_idempotency_key", "Idempotency-Key header is required")
		return
	}

	var request ChargeRequest
	if err := decodeJSON(w, r, &request); err != nil {
		writeError(w, http.StatusBadRequest, "invalid_request", err.Error())
		return
	}

	outcome, err := h.service.Charge(idempotencyKey, request)
	if err != nil {
		writeServiceError(w, err)
		return
	}

	writeJSON(w, http.StatusOK, toChargeResponse(outcome))
}

func (h *Handler) LookupCharge(w http.ResponseWriter, r *http.Request) {
	echoRequestID(w, r)
	if !h.authorized(r) {
		writeError(w, http.StatusUnauthorized, "unauthorized", "Invalid or missing bearer token")
		return
	}

	idempotencyKey := strings.TrimSpace(r.URL.Query().Get("idempotencyKey"))
	if idempotencyKey == "" {
		writeError(w, http.StatusBadRequest, "missing_idempotency_key", "idempotencyKey query parameter is required")
		return
	}
	record, found := h.service.LookupCharge(idempotencyKey)
	if !found {
		writeError(w, http.StatusNotFound, "charge_not_found", "No charge was recorded for this idempotency key")
		return
	}
	response := toChargeResponse(record.Outcome)
	response.Request = &record.Request
	writeJSON(w, http.StatusOK, response)
}

func (h *Handler) Health(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}

func (h *Handler) authorized(r *http.Request) bool {
	if h.token == "" {
		return true
	}
	return r.Header.Get("Authorization") == "Bearer "+h.token
}

func toPaymentMethodResponse(record PaymentMethodRecord) paymentMethodResponse {
	return paymentMethodResponse{
		PaymentMethodID:      record.PaymentMethodID,
		CustomerID:           record.CustomerID,
		MandateID:            record.MandateID,
		MandateType:          record.MandateType,
		TermsVersion:         record.TermsVersion,
		NetworkTransactionID: record.NetworkTransactionID,
		Status:               record.Status,
		Challenge:            record.Challenge,
		Card:                 record.Card,
		CreatedAt:            record.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
	}
}

func writePaymentMethodLookupError(w http.ResponseWriter, err error) {
	if errors.Is(err, ErrPaymentMethodNotFound) {
		writeError(w, http.StatusNotFound, "payment_method_not_found", err.Error())
		return
	}
	writeServiceError(w, err)
}

func writeServiceError(w http.ResponseWriter, err error) {
	switch {
	case errors.Is(err, ErrValidation):
		writeError(w, http.StatusBadRequest, "validation_error", err.Error())
	case errors.Is(err, ErrIdempotencyConflict):
		writeError(w, http.StatusConflict, "idempotency_conflict", err.Error())
	case errors.Is(err, ErrGatewayUnavailable):
		writeError(w, http.StatusServiceUnavailable, "gateway_unavailable", "Temporary payment gateway failure")
	case errors.Is(err, ErrPaymentMethodNotFound):
		writeError(w, http.StatusBadRequest, "invalid_payment_method", err.Error())
	case errors.Is(err, ErrPaymentMethodNotActive):
		writeError(w, http.StatusBadRequest, "payment_method_not_active", err.Error())
	case errors.Is(err, ErrPaymentMethodCustomer):
		writeError(w, http.StatusBadRequest, "payment_method_customer_mismatch", err.Error())
	case errors.Is(err, ErrInvalidMandate):
		writeError(w, http.StatusBadRequest, "invalid_mandate", err.Error())
	case errors.Is(err, ErrInvalidStoredCredential):
		writeError(w, http.StatusBadRequest, "invalid_stored_credential", err.Error())
	case errors.Is(err, ErrCardExpired):
		writeError(w, http.StatusBadRequest, "card_expired", err.Error())
	default:
		writeError(w, http.StatusInternalServerError, "internal_error", "Could not process request")
	}
}

func toChargeResponse(outcome ChargeOutcome) chargeResponse {
	response := chargeResponse{
		Status:               outcome.Status,
		GatewayReference:     outcome.GatewayReference,
		GatewayPaymentID:     outcome.GatewayPaymentID,
		AuthorizationCode:    outcome.AuthorizationCode,
		NetworkTransactionID: outcome.NetworkTransactionID,
		Card:                 &outcome.Card,
		ThreeDSStatus:        outcome.ThreeDSStatus,
	}
	if outcome.DeclineReason != "" {
		response.Error = &apiError{
			Code:    outcome.DeclineReason,
			Message: "Insufficient balance",
		}
	}
	return response
}

func decodeJSON(w http.ResponseWriter, r *http.Request, target any) error {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if err := decoder.Decode(target); err != nil {
		return errors.New("request body must be valid JSON")
	}
	if err := decoder.Decode(&struct{}{}); err != io.EOF {
		return errors.New("request body must contain a single JSON object")
	}
	return nil
}

func decodeOptionalJSON(w http.ResponseWriter, r *http.Request, target any) error {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if err := decoder.Decode(target); err != nil {
		if errors.Is(err, io.EOF) {
			return nil
		}
		return errors.New("request body must be valid JSON")
	}
	return nil
}

func writeJSON(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(value)
}

func writeError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, errorResponse{Error: apiError{Code: code, Message: message}})
}

func echoRequestID(w http.ResponseWriter, r *http.Request) {
	if requestID := r.Header.Get("X-Request-Id"); requestID != "" {
		w.Header().Set("X-Request-Id", requestID)
	}
}
