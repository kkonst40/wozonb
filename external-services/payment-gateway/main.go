package main

import (
	"errors"
	"log"
	"net/http"
	"os"
	"strconv"
	"time"
)

func main() {
	port := getenv("PORT", "8080")
	dataFile := getenv("DATA_FILE", "data/payment-gateway.json")
	authToken := getenv("AUTH_TOKEN", "local-dev-token")

	store, err := NewStore(dataFile)
	if err != nil {
		log.Fatalf("load store: %v", err)
	}

	service := NewService(
		store,
		getenvRate("INSUFFICIENT_BALANCE_RATE", 0),
		getenvRate("GATEWAY_FAILURE_RATE", 0),
	)
	handler := NewHandler(service, authToken)

	mux := http.NewServeMux()
	mux.HandleFunc("POST /v1/payment_methods", handler.CreatePaymentMethod)
	mux.HandleFunc("GET /v1/payment_methods/{id}", handler.GetPaymentMethod)
	mux.HandleFunc("POST /v1/payment_methods/{id}/confirm", handler.ConfirmPaymentMethod)
	mux.HandleFunc("POST /v1/charges", handler.Charge)
	mux.HandleFunc("GET /v1/charges/lookup", handler.LookupCharge)
	mux.HandleFunc("GET /hosted", handler.HostedPage)
	mux.HandleFunc("GET /hosted/", handler.HostedPage)
	mux.HandleFunc("POST /hosted/api/payment_methods", handler.HostedCreatePaymentMethod)
	mux.HandleFunc("POST /hosted/api/payment_methods/{id}/confirm", handler.HostedConfirmPaymentMethod)
	mux.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "/hosted", http.StatusFound)
	})
	mux.HandleFunc("GET /healthz", handler.Health)

	server := &http.Server{
		Addr:              ":" + port,
		Handler:           mux,
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       10 * time.Second,
		WriteTimeout:      10 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	log.Printf("payment gateway listening on :%s (data=%s)", port, dataFile)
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

func getenvRate(name string, fallback float64) float64 {
	raw := os.Getenv(name)
	if raw == "" {
		return fallback
	}
	value, err := strconv.ParseFloat(raw, 64)
	if err != nil || value < 0 || value > 1 {
		log.Fatalf("%s must be a number between 0 and 1, got %q", name, raw)
	}
	return value
}
