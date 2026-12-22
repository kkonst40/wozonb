package main

import (
	cryptorand "crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	mathrand "math/rand/v2"
	"strconv"
	"strings"
	"sync"
	"time"
)

var (
	ErrValidation              = errors.New("validation failed")
	ErrIdempotencyConflict     = errors.New("idempotency key was reused with a different request")
	ErrGatewayUnavailable      = errors.New("temporary gateway failure")
	ErrPaymentMethodNotFound   = errors.New("payment method not found")
	ErrPaymentMethodNotActive  = errors.New("payment method is not active")
	ErrPaymentMethodCustomer   = errors.New("payment method belongs to another customer")
	ErrInvalidMandate          = errors.New("payment mandate is invalid")
	ErrInvalidStoredCredential = errors.New("stored credential is invalid")
	ErrCardExpired             = errors.New("card is expired")
)

type CardRequest struct {
	Number   string `json:"number"`
	ExpMonth int    `json:"expMonth"`
	ExpYear  int    `json:"expYear"`
	CVV      string `json:"cvv"`
	Holder   string `json:"holder"`
}

type MandateRequest struct {
	Type         string `json:"type"`
	TermsVersion string `json:"termsVersion"`
}

type PaymentMethodRequest struct {
	CustomerID string         `json:"customerId"`
	Card       CardRequest    `json:"card"`
	Mandate    MandateRequest `json:"mandate"`
}

type CardDetails struct {
	Brand          string `json:"brand"`
	Last4          string `json:"last4"`
	ExpMonth       int    `json:"expMonth"`
	ExpYear        int    `json:"expYear"`
	BillingCountry string `json:"billingCountry,omitempty"`
	Fingerprint    string `json:"fingerprint"`
}

type Challenge struct {
	ChallengeID string    `json:"challengeId"`
	ExpiresAt   time.Time `json:"expiresAt"`
}

type PaymentMethodRecord struct {
	PaymentMethodID      string      `json:"paymentMethodId"`
	CustomerID           string      `json:"customerId"`
	Card                 CardDetails `json:"card"`
	MandateID            string      `json:"mandateId,omitempty"`
	MandateType          string      `json:"mandateType"`
	TermsVersion         string      `json:"termsVersion"`
	NetworkTransactionID string      `json:"networkTransactionId,omitempty"`
	Status               string      `json:"status"`
	Challenge            *Challenge  `json:"challenge,omitempty"`
	RequestHash          string      `json:"requestHash"`
	CreatedAt            time.Time   `json:"createdAt"`
}

type StoredCredentialRequest struct {
	Reason                string `json:"reason"`
	Usage                 string `json:"usage"`
	PreviousTransactionID string `json:"previousTransactionId"`
}

type ChargeRequest struct {
	PaymentID        string                  `json:"paymentId"`
	OrderID          string                  `json:"orderId"`
	CustomerID       string                  `json:"customerId"`
	PaymentMethodID  string                  `json:"paymentMethodId"`
	MandateID        string                  `json:"mandateId"`
	Amount           json.Number             `json:"amount"`
	Currency         string                  `json:"currency"`
	Capture          bool                    `json:"capture"`
	Initiator        string                  `json:"initiator"`
	StoredCredential StoredCredentialRequest `json:"storedCredential"`
}

type ChargeOutcome struct {
	Status               string
	GatewayReference     string
	GatewayPaymentID     string
	AuthorizationCode    string
	NetworkTransactionID string
	DeclineReason        string
	Card                 CardDetails
	ThreeDSStatus        string
}

type chargeRecord struct {
	Request   ChargeRequest `json:"request"`
	Outcome   ChargeOutcome `json:"outcome"`
	CreatedAt time.Time     `json:"createdAt"`
}

type Service struct {
	mu                      sync.Mutex
	store                   *Store
	insufficientBalanceRate float64
	gatewayFailureRate      float64
}

func NewService(store *Store, insufficientBalanceRate, gatewayFailureRate float64) *Service {
	return &Service{
		store:                   store,
		insufficientBalanceRate: insufficientBalanceRate,
		gatewayFailureRate:      gatewayFailureRate,
	}
}

func (s *Service) CreatePaymentMethod(idempotencyKey string, request PaymentMethodRequest) (PaymentMethodRecord, error) {
	if strings.TrimSpace(idempotencyKey) == "" {
		return PaymentMethodRecord{}, fmt.Errorf("%w: Idempotency-Key header is required", ErrValidation)
	}
	if err := request.validate(); err != nil {
		if errors.Is(err, ErrCardExpired) {
			return PaymentMethodRecord{}, ErrCardExpired
		}
		return PaymentMethodRecord{}, fmt.Errorf("%w: %v", ErrValidation, err)
	}

	requestHash := request.hash()
	s.mu.Lock()
	defer s.mu.Unlock()

	if record, ok := s.store.GetPaymentMethodByKey(idempotencyKey); ok {
		if record.RequestHash != requestHash {
			return PaymentMethodRecord{}, ErrIdempotencyConflict
		}
		return record, nil
	}

	brand, last4, err := cardMetadata(request.Card.Number)
	if err != nil {
		return PaymentMethodRecord{}, fmt.Errorf("%w: %v", ErrValidation, err)
	}

	now := time.Now().UTC()
	record := PaymentMethodRecord{
		PaymentMethodID: "pm_" + randomHex(12),
		CustomerID:      request.CustomerID,
		MandateType:     strings.ToUpper(request.Mandate.Type),
		TermsVersion:    request.Mandate.TermsVersion,
		Card: CardDetails{
			Brand:       brand,
			Last4:       last4,
			ExpMonth:    request.Card.ExpMonth,
			ExpYear:     request.Card.ExpYear,
			Fingerprint: "fp_" + hashText(request.CustomerID + "|" + request.Card.Number)[:16],
		},
		// Every card binding requires a mock 3DS challenge before the method
		// becomes active and receives a mandate and network transaction id.
		Status: "REQUIRES_ACTION",
		Challenge: &Challenge{
			ChallengeID: "ch_" + randomHex(12),
			ExpiresAt:   now.Add(10 * time.Minute),
		},
		RequestHash: requestHash,
		CreatedAt:   now,
	}

	if err := s.store.PutPaymentMethod(idempotencyKey, record); err != nil {
		return PaymentMethodRecord{}, fmt.Errorf("save payment method: %w", err)
	}
	return record, nil
}

func (s *Service) GetPaymentMethod(paymentMethodID string) (PaymentMethodRecord, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	record, ok := s.store.GetPaymentMethod(paymentMethodID)
	if !ok {
		return PaymentMethodRecord{}, ErrPaymentMethodNotFound
	}
	return record, nil
}

func (s *Service) ConfirmPaymentMethod(paymentMethodID, challengeID string) (PaymentMethodRecord, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	record, ok := s.store.GetPaymentMethod(paymentMethodID)
	if !ok {
		return PaymentMethodRecord{}, ErrPaymentMethodNotFound
	}
	if record.Status == "ACTIVE" {
		return record, nil
	}
	if record.Status != "REQUIRES_ACTION" || record.Challenge == nil {
		return PaymentMethodRecord{}, fmt.Errorf("%w: payment method is not awaiting confirmation", ErrValidation)
	}
	if cardExpired(record.Card.ExpMonth, record.Card.ExpYear) {
		return PaymentMethodRecord{}, ErrCardExpired
	}
	if challengeID == "" || challengeID != record.Challenge.ChallengeID {
		return PaymentMethodRecord{}, fmt.Errorf("%w: challenge id does not match", ErrValidation)
	}
	if time.Now().UTC().After(record.Challenge.ExpiresAt) {
		return PaymentMethodRecord{}, fmt.Errorf("%w: challenge expired", ErrValidation)
	}

	record.Status = "ACTIVE"
	record.Challenge = nil
	record.MandateID = "mandate_" + randomHex(12)
	record.NetworkTransactionID = "nti_" + randomHex(12)
	if err := s.store.PutPaymentMethodByID(record); err != nil {
		return PaymentMethodRecord{}, fmt.Errorf("save payment method: %w", err)
	}
	return record, nil
}

func (s *Service) Charge(idempotencyKey string, request ChargeRequest) (ChargeOutcome, error) {
	if err := request.validate(); err != nil {
		return ChargeOutcome{}, fmt.Errorf("%w: %v", ErrValidation, err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	if record, ok := s.store.Get(idempotencyKey); ok {
		if record.Request != request {
			return ChargeOutcome{}, ErrIdempotencyConflict
		}
		return record.Outcome, nil
	}

	method, ok := s.store.GetPaymentMethod(request.PaymentMethodID)
	if !ok {
		return ChargeOutcome{}, ErrPaymentMethodNotFound
	}
	if method.Status != "ACTIVE" {
		return ChargeOutcome{}, ErrPaymentMethodNotActive
	}
	if cardExpired(method.Card.ExpMonth, method.Card.ExpYear) {
		return ChargeOutcome{}, ErrCardExpired
	}
	if method.CustomerID != request.CustomerID {
		return ChargeOutcome{}, ErrPaymentMethodCustomer
	}
	if method.MandateID == "" || method.MandateID != request.MandateID {
		return ChargeOutcome{}, ErrInvalidMandate
	}
	if method.MandateType != request.StoredCredential.Reason {
		return ChargeOutcome{}, ErrInvalidMandate
	}
	if request.Initiator == "MERCHANT" {
		if request.StoredCredential.Usage != "SUBSEQUENT" ||
			request.StoredCredential.PreviousTransactionID == "" ||
			request.StoredCredential.PreviousTransactionID != method.NetworkTransactionID {
			return ChargeOutcome{}, ErrInvalidStoredCredential
		}
	}

	// A gateway failure is not cached: the caller should retry with the same key.
	if s.gatewayFailureRate > 0 && mathrand.Float64() < s.gatewayFailureRate {
		return ChargeOutcome{}, ErrGatewayUnavailable
	}

	outcome := ChargeOutcome{
		Status:               "APPROVED",
		GatewayReference:     newReference("ch_"),
		GatewayPaymentID:     newReference("pay_"),
		AuthorizationCode:    "A1B2C3",
		NetworkTransactionID: "nti_" + randomHex(12),
		Card:                 method.Card,
		ThreeDSStatus:        "NOT_REQUIRED",
	}
	if method.Card.Last4 == "0002" ||
		(s.insufficientBalanceRate > 0 && mathrand.Float64() < s.insufficientBalanceRate) {
		outcome.Status = "DECLINED"
		outcome.DeclineReason = "insufficient_funds"
	}
	record := chargeRecord{
		Request:   request,
		Outcome:   outcome,
		CreatedAt: time.Now().UTC(),
	}
	if err := s.store.Put(idempotencyKey, record); err != nil {
		return ChargeOutcome{}, fmt.Errorf("save charge: %w", err)
	}
	return outcome, nil
}

// LookupCharge returns a previously recorded result for the given idempotency key.
// The service lock makes a lookup wait for an in-flight mock charge to finish.
func (s *Service) LookupCharge(idempotencyKey string) (chargeRecord, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	record, ok := s.store.Get(idempotencyKey)
	return record, ok
}

func (r PaymentMethodRequest) validate() error {
	if strings.TrimSpace(r.CustomerID) == "" {
		return errors.New("customerId is required")
	}
	if strings.TrimSpace(r.Card.Number) == "" {
		return errors.New("card number is required")
	}
	if len(r.Card.Number) < 12 || len(r.Card.Number) > 19 || !digitsOnly(r.Card.Number) {
		return errors.New("card number must contain 12 to 19 digits")
	}
	if !luhnValid(r.Card.Number) {
		return errors.New("card number is invalid")
	}
	if r.Card.ExpMonth < 1 || r.Card.ExpMonth > 12 {
		return errors.New("card expiry month must be between 1 and 12")
	}
	if r.Card.ExpYear < 2000 || cardExpired(r.Card.ExpMonth, r.Card.ExpYear) {
		return ErrCardExpired
	}
	if len(r.Card.CVV) < 3 || len(r.Card.CVV) > 4 || !digitsOnly(r.Card.CVV) {
		return errors.New("cvv must contain 3 or 4 digits")
	}
	if strings.TrimSpace(r.Card.Holder) == "" {
		return errors.New("cardholder name is required")
	}
	if strings.ToUpper(r.Mandate.Type) != "UNSCHEDULED" {
		return errors.New("only UNSCHEDULED mandate type is supported")
	}
	if strings.TrimSpace(r.Mandate.TermsVersion) == "" {
		return errors.New("mandate termsVersion is required")
	}
	return nil
}

func (r PaymentMethodRequest) hash() string {
	return hashText(strings.Join([]string{
		r.CustomerID,
		r.Card.Number,
		strconv.Itoa(r.Card.ExpMonth),
		strconv.Itoa(r.Card.ExpYear),
		r.Card.Holder,
		strings.ToUpper(r.Mandate.Type),
		r.Mandate.TermsVersion,
	}, "|"))
}

func (r ChargeRequest) validate() error {
	if strings.TrimSpace(r.PaymentID) == "" {
		return errors.New("paymentId is required")
	}
	if strings.TrimSpace(r.OrderID) == "" {
		return errors.New("orderId is required")
	}
	if strings.TrimSpace(r.CustomerID) == "" {
		return errors.New("customerId is required")
	}
	if strings.TrimSpace(r.PaymentMethodID) == "" {
		return errors.New("paymentMethodId is required")
	}
	if strings.TrimSpace(r.MandateID) == "" {
		return errors.New("mandateId is required")
	}
	amount, err := r.Amount.Float64()
	if err != nil || amount <= 0 {
		return errors.New("amount must be a positive number")
	}
	if len(r.Currency) != 3 {
		return errors.New("currency must be a three-letter code")
	}
	if r.Initiator != "MERCHANT" && r.Initiator != "CARDHOLDER" {
		return errors.New("initiator must be MERCHANT or CARDHOLDER")
	}
	if r.Initiator == "MERCHANT" {
		if r.StoredCredential.Reason != "UNSCHEDULED" {
			return errors.New("storedCredential.reason must be UNSCHEDULED")
		}
		if r.StoredCredential.Usage != "SUBSEQUENT" {
			return errors.New("storedCredential.usage must be SUBSEQUENT")
		}
		if strings.TrimSpace(r.StoredCredential.PreviousTransactionID) == "" {
			return errors.New("storedCredential.previousTransactionId is required")
		}
	}
	return nil
}

func cardMetadata(number string) (string, string, error) {
	if !luhnValid(number) {
		return "", "", errors.New("card number is invalid")
	}
	brand := "unknown"
	switch {
	case strings.HasPrefix(number, "4"):
		brand = "visa"
	case strings.HasPrefix(number, "5"), strings.HasPrefix(number, "2"):
		brand = "mastercard"
	case strings.HasPrefix(number, "3"):
		brand = "amex"
	}
	return brand, number[len(number)-4:], nil
}

func cardExpired(month, year int) bool {
	now := time.Now().UTC()
	expiry := time.Date(year, time.Month(month), 1, 0, 0, 0, 0, time.UTC).
		AddDate(0, 1, -1)
	return expiry.Before(time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, time.UTC))
}

func digitsOnly(value string) bool {
	if value == "" {
		return false
	}
	for _, character := range value {
		if character < '0' || character > '9' {
			return false
		}
	}
	return true
}

func luhnValid(number string) bool {
	sum := 0
	double := false
	for index := len(number) - 1; index >= 0; index-- {
		digit := int(number[index] - '0')
		if double {
			digit *= 2
			if digit > 9 {
				digit -= 9
			}
		}
		sum += digit
		double = !double
	}
	return sum%10 == 0
}

func hashText(value string) string {
	sum := sha256.Sum256([]byte(value))
	return hex.EncodeToString(sum[:])
}

func randomHex(bytesCount int) string {
	bytes := make([]byte, bytesCount)
	if _, err := cryptorand.Read(bytes); err != nil {
		return fmt.Sprintf("%d", time.Now().UnixNano())
	}
	return hex.EncodeToString(bytes)
}

func newReference(prefix string) string {
	bytes := make([]byte, 12)
	if _, err := cryptorand.Read(bytes); err != nil {
		return fmt.Sprintf("%s%d", prefix, time.Now().UnixNano())
	}
	return prefix + hex.EncodeToString(bytes)
}
