package main

import (
	"errors"
	"fmt"
	"strings"
	"sync"
	"time"
)

var (
	ErrValidation          = errors.New("validation failed")
	ErrIdempotencyConflict = errors.New("idempotency key was reused with a different request")
)

type NotificationRequest struct {
	NotificationID string `json:"notificationId"`
	OrderID        string `json:"orderId"`
	CustomerID     string `json:"customerId"`
	Channel        string `json:"channel"`
	Type           string `json:"type"`
	Recipient      string `json:"recipient"`
	Subject        string `json:"subject"`
	Body           string `json:"body"`
}

type notificationRecord struct {
	Request    NotificationRequest `json:"request"`
	ReceivedAt time.Time           `json:"receivedAt"`
}

type Service struct {
	mu    sync.Mutex
	store *Store
}

func NewService(store *Store) *Service {
	return &Service{store: store}
}

func (s *Service) Send(idempotencyKey string, request NotificationRequest) (NotificationRequest, error) {
	if err := request.validate(); err != nil {
		return NotificationRequest{}, fmt.Errorf("%w: %v", ErrValidation, err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	if record, ok := s.store.Get(idempotencyKey); ok {
		if record.Request != request {
			return NotificationRequest{}, ErrIdempotencyConflict
		}
		return record.Request, nil
	}

	record := notificationRecord{
		Request:    request,
		ReceivedAt: time.Now().UTC(),
	}
	if err := s.store.Put(idempotencyKey, record); err != nil {
		return NotificationRequest{}, fmt.Errorf("save notification: %w", err)
	}
	return record.Request, nil
}

func (r NotificationRequest) validate() error {
	if strings.TrimSpace(r.NotificationID) == "" {
		return errors.New("notificationId is required")
	}
	if strings.TrimSpace(r.OrderID) == "" {
		return errors.New("orderId is required")
	}
	if r.Channel != "EMAIL" {
		return errors.New("channel must be EMAIL")
	}
	switch r.Type {
	case "ORDER_CREATED", "PAYMENT_SUCCEEDED", "PAYMENT_FAILED", "PAYMENT_TIMED_OUT":
	default:
		return errors.New("unsupported notification type")
	}
	if strings.TrimSpace(r.Recipient) == "" {
		return errors.New("recipient is required")
	}
	if strings.TrimSpace(r.Subject) == "" {
		return errors.New("subject is required")
	}
	if strings.TrimSpace(r.Body) == "" {
		return errors.New("body is required")
	}
	return nil
}
