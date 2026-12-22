package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sync"
)

type Store struct {
	mu      sync.Mutex
	path    string
	records map[string]chargeRecord
	methods map[string]PaymentMethodRecord
	keys    map[string]string
}

type storeFile struct {
	Charges        map[string]chargeRecord        `json:"charges"`
	PaymentMethods map[string]PaymentMethodRecord `json:"paymentMethods"`
	PaymentKeys    map[string]string              `json:"paymentKeys"`
}

func NewStore(path string) (*Store, error) {
	store := &Store{
		path:    path,
		records: make(map[string]chargeRecord),
		methods: make(map[string]PaymentMethodRecord),
		keys:    make(map[string]string),
	}

	data, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return store, nil
	}
	if err != nil {
		return nil, fmt.Errorf("read %s: %w", path, err)
	}

	var file storeFile
	if err := json.Unmarshal(data, &file); err != nil {
		return nil, fmt.Errorf("decode %s: %w", path, err)
	}
	if file.Charges != nil {
		store.records = file.Charges
	}
	if file.PaymentMethods != nil {
		store.methods = file.PaymentMethods
	}
	if file.PaymentKeys != nil {
		store.keys = file.PaymentKeys
	}
	return store, nil
}

func (s *Store) Get(key string) (chargeRecord, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	record, ok := s.records[key]
	return record, ok
}

func (s *Store) Put(key string, record chargeRecord) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.records[key] = record
	return s.saveLocked()
}

func (s *Store) GetPaymentMethodByKey(key string) (PaymentMethodRecord, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	paymentMethodID, ok := s.keys[key]
	if !ok {
		return PaymentMethodRecord{}, false
	}
	record, ok := s.methods[paymentMethodID]
	return record, ok
}

func (s *Store) GetPaymentMethod(id string) (PaymentMethodRecord, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	record, ok := s.methods[id]
	return record, ok
}

func (s *Store) PutPaymentMethod(key string, record PaymentMethodRecord) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.methods[record.PaymentMethodID] = record
	s.keys[key] = record.PaymentMethodID
	return s.saveLocked()
}

func (s *Store) PutPaymentMethodByID(record PaymentMethodRecord) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.methods[record.PaymentMethodID] = record
	return s.saveLocked()
}

func (s *Store) saveLocked() error {
	if dir := filepath.Dir(s.path); dir != "." && dir != "" {
		if err := os.MkdirAll(dir, 0o755); err != nil {
			return fmt.Errorf("create data directory: %w", err)
		}
	}

	data, err := json.MarshalIndent(storeFile{
		Charges:        s.records,
		PaymentMethods: s.methods,
		PaymentKeys:    s.keys,
	}, "", "  ")
	if err != nil {
		return fmt.Errorf("encode store: %w", err)
	}
	if err := os.WriteFile(s.path, data, 0o644); err != nil {
		return fmt.Errorf("write %s: %w", s.path, err)
	}
	return nil
}
