package main

import (
	"errors"
	"log"
	"net/http"
	"os"
	"time"
)

func main() {
	port := getenv("PORT", "8080")
	dataFile := getenv("DATA_FILE", "data/notification-provider.json")
	authToken := getenv("AUTH_TOKEN", "local-dev-token")

	store, err := NewStore(dataFile)
	if err != nil {
		log.Fatalf("load store: %v", err)
	}

	service := NewService(store)
	handler := NewHandler(service, authToken)

	mux := http.NewServeMux()
	mux.HandleFunc("POST /v1/notifications", handler.Send)
	mux.HandleFunc("GET /healthz", handler.Health)

	server := &http.Server{
		Addr:              ":" + port,
		Handler:           mux,
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       10 * time.Second,
		WriteTimeout:      10 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	log.Printf("notification provider listening on :%s (data=%s)", port, dataFile)
	if err := server.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
}

func getenv(name, fallback string) string {
	if value := os.Getenv(name); value != "" {
		return value
	}
	return fallback
}
