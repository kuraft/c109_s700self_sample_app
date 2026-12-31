package httpapi

import (
	"encoding/json"
	"log/slog"
	"net/http"

	"github.com/kuraft/s700self/server/internal/terminal"
)

// Service is what /v1/healthz reports, so the app can tell this server apart when it scans the LAN.
const Service = "s700self"

type Handler struct {
	name     string
	tokens   terminal.ConnectionTokenIssuer
	cash     CashService
	printers Printers
	exports  ExportStore
	log      *slog.Logger
}

func NewHandler(name string, tokens terminal.ConnectionTokenIssuer, cash CashService, printers Printers, exports ExportStore, log *slog.Logger) http.Handler {
	h := &Handler{name: name, tokens: tokens, cash: cash, printers: printers, exports: exports, log: log}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /v1/healthz", h.healthz)
	mux.HandleFunc("POST /v1/terminal/connection-token", h.connectionToken)
	mux.HandleFunc("GET /v1/cash/status", h.cashStatus)
	mux.HandleFunc("POST /v1/cash/control", h.takeControl)
	mux.HandleFunc("POST /v1/cash/deposit", h.beginDeposit)
	mux.HandleFunc("GET /v1/cash/deposit", h.depositProgress)
	mux.HandleFunc("POST /v1/cash/deposit/settle", h.settleDeposit)
	mux.HandleFunc("POST /v1/cash/change", h.payChange)
	mux.HandleFunc("POST /v1/cash/deposit/commit", h.commitDeposit)
	mux.HandleFunc("POST /v1/cash/deposit/cancel", h.cancelDeposit)
	mux.HandleFunc("POST /v1/cash/supply", h.beginSupply)
	mux.HandleFunc("GET /v1/cash/supply", h.supplyCounts)
	mux.HandleFunc("POST /v1/cash/supply/end", h.endSupply)
	mux.HandleFunc("POST /v1/cash/collect", h.collect)
	mux.HandleFunc("POST /v1/cash/withdraw", h.withdraw)
	mux.HandleFunc("POST /v1/cash/reset", h.resetCash)
	mux.HandleFunc("POST /v1/receipts", h.printReceipt)
	mux.HandleFunc("GET /v1/printer", h.selectedPrinter)
	mux.HandleFunc("PUT /v1/printer", h.selectPrinter)
	mux.HandleFunc("GET /v1/printers", h.discoverPrinters)
	mux.HandleFunc("PUT /v1/exports/{kind}", h.saveExport)
	mux.HandleFunc("GET /v1/exports/{kind}/latest", h.latestExport)
	return mux
}

func (h *Handler) healthz(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok", "service": Service, "name": h.name})
}

func (h *Handler) connectionToken(w http.ResponseWriter, r *http.Request) {
	secret, err := h.tokens.IssueConnectionToken(r.Context())
	if err != nil {
		h.log.Error("issue connection token", "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]string{"error": "connection_token_unavailable"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"secret": secret})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}
