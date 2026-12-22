package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestPaymentMethodBindingStoresOnlyMaskedCardData(t *testing.T) {
	service, path := newTestService(t)

	record, err := service.CreatePaymentMethod("setup:1", PaymentMethodRequest{
		CustomerID: "customer-1",
		Card: CardRequest{
			Number:   "4242424242424242",
			ExpMonth: 12,
			ExpYear:  2030,
			CVV:      "123",
			Holder:   "JOHN DOE",
		},
		Mandate: MandateRequest{Type: "UNSCHEDULED", TermsVersion: "2026-12"},
	})
	if err != nil {
		t.Fatalf("CreatePaymentMethod: %v", err)
	}
	if record.Status != "REQUIRES_ACTION" || record.Challenge == nil {
		t.Fatalf("status = %s, want REQUIRES_ACTION challenge", record.Status)
	}
	if record.MandateID != "" || record.NetworkTransactionID != "" {
		t.Fatal("pending payment method already has mandate or network transaction id")
	}

	confirmed, err := service.ConfirmPaymentMethod(record.PaymentMethodID, record.Challenge.ChallengeID)
	if err != nil {
		t.Fatalf("ConfirmPaymentMethod: %v", err)
	}
	if confirmed.Status != "ACTIVE" {
		t.Fatalf("status = %s, want ACTIVE", confirmed.Status)
	}
	if confirmed.MandateID == "" || confirmed.NetworkTransactionID == "" {
		t.Fatal("active payment method has no mandate or network transaction id")
	}
	if confirmed.Card.Last4 != "4242" || confirmed.Card.Brand != "visa" {
		t.Fatalf("unexpected card metadata: %+v", confirmed.Card)
	}

	data, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read store: %v", err)
	}
	content := string(data)
	if strings.Contains(content, "4242424242424242") || strings.Contains(content, "\"cvv\"") {
		t.Fatalf("store contains sensitive card data: %s", content)
	}
}

func TestEveryCardRequiresThreeDSConfirmation(t *testing.T) {
	service, _ := newTestService(t)
	numbers := []string{
		"4242424242424242",
		"5555555555554444",
		"4000000000000002",
		"4000000000003220",
	}

	for index, number := range numbers {
		record, err := service.CreatePaymentMethod(
			fmt.Sprintf("setup:3ds:%d", index),
			PaymentMethodRequest{
				CustomerID: fmt.Sprintf("customer-3ds-%d", index),
				Card: CardRequest{
					Number:   number,
					ExpMonth: 12,
					ExpYear:  2030,
					CVV:      "123",
					Holder:   "JOHN DOE",
				},
				Mandate: MandateRequest{Type: "UNSCHEDULED", TermsVersion: "2026-12"},
			},
		)
		if err != nil {
			t.Fatalf("CreatePaymentMethod(%s): %v", number, err)
		}
		if record.Status != "REQUIRES_ACTION" || record.Challenge == nil {
			t.Fatalf("%s: expected REQUIRES_ACTION challenge, got %+v", number, record)
		}
		if record.MandateID != "" || record.NetworkTransactionID != "" {
			t.Fatalf("%s: pending method already has mandate or network transaction id: %+v", number, record)
		}

		if _, err := service.ConfirmPaymentMethod(record.PaymentMethodID, ""); !errors.Is(err, ErrValidation) {
			t.Fatalf("%s: expected empty challenge to be rejected, got %v", number, err)
		}
		if _, err := service.ConfirmPaymentMethod(record.PaymentMethodID, "wrong"); !errors.Is(err, ErrValidation) {
			t.Fatalf("%s: expected mismatched challenge to be rejected, got %v", number, err)
		}

		confirmed, err := service.ConfirmPaymentMethod(record.PaymentMethodID, record.Challenge.ChallengeID)
		if err != nil {
			t.Fatalf("%s: ConfirmPaymentMethod: %v", number, err)
		}
		if confirmed.Status != "ACTIVE" || confirmed.Challenge != nil {
			t.Fatalf("%s: expected ACTIVE without challenge, got %+v", number, confirmed)
		}
		if confirmed.MandateID == "" || confirmed.NetworkTransactionID == "" {
			t.Fatalf("%s: confirmed payment method has no mandate or network transaction id", number)
		}
	}
}

func TestRejectsExpiredCardOnCreateConfirmAndCharge(t *testing.T) {
	service, _ := newTestService(t)

	_, err := service.CreatePaymentMethod("setup:expired-create", PaymentMethodRequest{
		CustomerID: "customer-expired",
		Card: CardRequest{
			Number:   "4242424242424242",
			ExpMonth: 12,
			ExpYear:  2000,
			CVV:      "123",
			Holder:   "JOHN DOE",
		},
		Mandate: MandateRequest{Type: "UNSCHEDULED", TermsVersion: "2026-12"},
	})
	if !errors.Is(err, ErrCardExpired) {
		t.Fatalf("CreatePaymentMethod expired card error = %v, want ErrCardExpired", err)
	}

	now := time.Now().UTC()
	record, err := service.CreatePaymentMethod("setup:expired-later", PaymentMethodRequest{
		CustomerID: "customer-expired-later",
		Card: CardRequest{
			Number:   "4242424242424242",
			ExpMonth: 12,
			ExpYear:  now.Year() + 1,
			CVV:      "123",
			Holder:   "JOHN DOE",
		},
		Mandate: MandateRequest{Type: "UNSCHEDULED", TermsVersion: "2026-12"},
	})
	if err != nil {
		t.Fatalf("CreatePaymentMethod future expiry: %v", err)
	}
	record.Card.ExpMonth = 1
	record.Card.ExpYear = 2000
	if err := service.store.PutPaymentMethodByID(record); err != nil {
		t.Fatalf("PutPaymentMethodByID: %v", err)
	}
	if _, err := service.ConfirmPaymentMethod(record.PaymentMethodID, record.Challenge.ChallengeID); !errors.Is(err, ErrCardExpired) {
		t.Fatalf("ConfirmPaymentMethod expired card error = %v, want ErrCardExpired", err)
	}

	active := bindActiveMethod(t, service, "setup:expired-charge", "customer-expired-charge", "4242424242424242")
	active.Card.ExpMonth = 1
	active.Card.ExpYear = 2000
	if err := service.store.PutPaymentMethodByID(active); err != nil {
		t.Fatalf("PutPaymentMethodByID active: %v", err)
	}
	_, err = service.Charge("payment:expired", ChargeRequest{
		PaymentID:       "payment-expired",
		OrderID:         "order-expired",
		CustomerID:      "customer-expired-charge",
		PaymentMethodID: active.PaymentMethodID,
		MandateID:       active.MandateID,
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: active.NetworkTransactionID,
		},
	})
	if !errors.Is(err, ErrCardExpired) {
		t.Fatalf("Charge expired card error = %v, want ErrCardExpired", err)
	}
}

func TestLookupChargeReturnsStoredOutcomeWithoutChargingAgain(t *testing.T) {
	service, _ := newTestService(t)
	method := bindActiveMethod(t, service, "setup:lookup", "customer-lookup", "4242424242424242")
	request := ChargeRequest{
		PaymentID:       "payment-lookup",
		OrderID:         "order-lookup",
		CustomerID:      "customer-lookup",
		PaymentMethodID: method.PaymentMethodID,
		MandateID:       method.MandateID,
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: method.NetworkTransactionID,
		},
	}
	first, err := service.Charge("payment:lookup", request)
	if err != nil {
		t.Fatalf("Charge: %v", err)
	}

	found, ok := service.LookupCharge("payment:lookup")
	if !ok {
		t.Fatal("expected charge lookup to find the stored payment")
	}
	if found.Outcome != first {
		t.Fatalf("lookup outcome = %+v, want %+v", found.Outcome, first)
	}

	if _, ok := service.LookupCharge("payment:missing"); ok {
		t.Fatal("expected missing idempotency key not to be found")
	}
}

func TestChargeRequiresActiveMandateAndStoredCredential(t *testing.T) {
	service, _ := newTestService(t)
	record := bindActiveMethod(t, service, "setup:3", "customer-3", "4242424242424242")

	outcome, err := service.Charge("payment:1", ChargeRequest{
		PaymentID:       "payment-1",
		OrderID:         "order-1",
		CustomerID:      "customer-3",
		PaymentMethodID: record.PaymentMethodID,
		MandateID:       record.MandateID,
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: record.NetworkTransactionID,
		},
	})
	if err != nil {
		t.Fatalf("Charge: %v", err)
	}
	if outcome.Status != "APPROVED" {
		t.Fatalf("status = %s, want APPROVED", outcome.Status)
	}

	_, err = service.Charge("payment:2", ChargeRequest{
		PaymentID:       "payment-2",
		OrderID:         "order-2",
		CustomerID:      "customer-3",
		PaymentMethodID: record.PaymentMethodID,
		MandateID:       "wrong",
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: record.NetworkTransactionID,
		},
	})
	if !errors.Is(err, ErrInvalidMandate) {
		t.Fatalf("expected ErrInvalidMandate, got %v", err)
	}

	_, err = service.Charge("payment:wrong-customer", ChargeRequest{
		PaymentID:       "payment-3",
		OrderID:         "order-3",
		CustomerID:      "another-customer",
		PaymentMethodID: record.PaymentMethodID,
		MandateID:       record.MandateID,
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: record.NetworkTransactionID,
		},
	})
	if !errors.Is(err, ErrPaymentMethodCustomer) {
		t.Fatalf("expected customer mismatch, got %v", err)
	}
}

func TestDeclinedTestCard(t *testing.T) {
	service, _ := newTestService(t)
	record := bindActiveMethod(t, service, "setup:4", "customer-4", "4000000000000002")

	outcome, err := service.Charge("payment:4", ChargeRequest{
		PaymentID:       "payment-4",
		OrderID:         "order-4",
		CustomerID:      "customer-4",
		PaymentMethodID: record.PaymentMethodID,
		MandateID:       record.MandateID,
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: record.NetworkTransactionID,
		},
	})
	if err != nil {
		t.Fatalf("Charge: %v", err)
	}
	if outcome.Status != "DECLINED" || outcome.DeclineReason != "insufficient_funds" {
		t.Fatalf("unexpected outcome: %+v", outcome)
	}
}

func TestIdempotencyConflict(t *testing.T) {
	service, _ := newTestService(t)
	record := bindActiveMethod(t, service, "setup:5", "customer-5", "4242424242424242")
	request := ChargeRequest{
		PaymentID:       "payment-5",
		OrderID:         "order-5",
		CustomerID:      "customer-5",
		PaymentMethodID: record.PaymentMethodID,
		MandateID:       record.MandateID,
		Amount:          json.Number("42.50"),
		Currency:        "USD",
		Capture:         true,
		Initiator:       "MERCHANT",
		StoredCredential: StoredCredentialRequest{
			Reason:                "UNSCHEDULED",
			Usage:                 "SUBSEQUENT",
			PreviousTransactionID: record.NetworkTransactionID,
		},
	}
	if _, err := service.Charge("payment:5", request); err != nil {
		t.Fatalf("first charge: %v", err)
	}
	request.Amount = json.Number("43.00")
	if _, err := service.Charge("payment:5", request); !errors.Is(err, ErrIdempotencyConflict) {
		t.Fatalf("expected ErrIdempotencyConflict, got %v", err)
	}
}

func bindActiveMethod(t *testing.T, service *Service, key, customerID, number string) PaymentMethodRecord {
	t.Helper()
	record, err := service.CreatePaymentMethod(key, PaymentMethodRequest{
		CustomerID: customerID,
		Card: CardRequest{
			Number:   number,
			ExpMonth: 12,
			ExpYear:  2030,
			CVV:      "123",
			Holder:   "JOHN DOE",
		},
		Mandate: MandateRequest{Type: "UNSCHEDULED", TermsVersion: "2026-12"},
	})
	if err != nil {
		t.Fatalf("CreatePaymentMethod: %v", err)
	}
	if record.Status != "REQUIRES_ACTION" || record.Challenge == nil {
		t.Fatalf("status = %s, want REQUIRES_ACTION challenge", record.Status)
	}
	confirmed, err := service.ConfirmPaymentMethod(record.PaymentMethodID, record.Challenge.ChallengeID)
	if err != nil {
		t.Fatalf("ConfirmPaymentMethod: %v", err)
	}
	if confirmed.Status != "ACTIVE" {
		t.Fatalf("status = %s, want ACTIVE", confirmed.Status)
	}
	return confirmed
}

func newTestService(t *testing.T) (*Service, string) {
	t.Helper()
	path := filepath.Join(t.TempDir(), "payment-gateway.json")
	store, err := NewStore(path)
	if err != nil {
		t.Fatalf("NewStore: %v", err)
	}
	return NewService(store, 0, 0), path
}
