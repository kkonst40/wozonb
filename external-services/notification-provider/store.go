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
	records map[string]notificationRecord
}

type storeFile struct {
	Notifications map[string]notificationRecord `json:"notifications"`
}

func NewStore(path string) (*Store, error) {
	store := &Store{path: path, records: make(map[string]notificationRecord)}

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
	if file.Notifications != nil {
		store.records = file.Notifications
	}
	return store, nil
}

func (s *Store) Get(key string) (notificationRecord, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	record, ok := s.records[key]
	return record, ok
}

func (s *Store) Put(key string, record notificationRecord) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.records[key] = record
	return s.saveLocked()
}

func (s *Store) saveLocked() error {
	if dir := filepath.Dir(s.path); dir != "." && dir != "" {
		if err := os.MkdirAll(dir, 0o755); err != nil {
			return fmt.Errorf("create data directory: %w", err)
		}
	}

	data, err := json.MarshalIndent(storeFile{Notifications: s.records}, "", "  ")
	if err != nil {
		return fmt.Errorf("encode store: %w", err)
	}
	if err := os.WriteFile(s.path, data, 0o644); err != nil {
		return fmt.Errorf("write %s: %w", s.path, err)
	}
	return nil
}
