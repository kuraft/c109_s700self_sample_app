package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"

	"github.com/kuraft/s700self/server/internal/cash"
)

type CashService interface {
	Status(ctx context.Context) (cash.Status, error)
	TakeControl(ctx context.Context) error
	BeginDeposit(ctx context.Context) error
	DepositProgress(ctx context.Context) (cash.Progress, error)
	Settle(ctx context.Context, totalYen int64, key string) (cash.Settlement, error)
	PayChange(ctx context.Context, amountYen int64, key string) (cash.DispenseResult, error)
	Commit(ctx context.Context, key string) (int64, error)
	Cancel(ctx context.Context, key string) (cash.Cancellation, error)
	BeginSupply(ctx context.Context) error
	SupplyCounts(ctx context.Context) (cash.Counts, error)
	EndSupply(ctx context.Context) (cash.Counts, error)
	Collect(ctx context.Context, target cash.CollectTarget, key string) (cash.DispenseResult, error)
	Withdraw(ctx context.Context, amountYen int64, key string) (cash.DispenseResult, error)
	Reset(ctx context.Context, key string) (cash.ResetResult, error)
}

func (h *Handler) cashStatus(w http.ResponseWriter, r *http.Request) {
	s, err := h.cash.Status(r.Context())
	if err != nil {
		h.cashError(w, "cash status", err)
		return
	}
	writeJSON(w, http.StatusOK, s)
}

func (h *Handler) takeControl(w http.ResponseWriter, r *http.Request) {
	if err := h.cash.TakeControl(r.Context()); err != nil {
		h.cashError(w, "take control", err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]bool{"control": true})
}

func (h *Handler) beginDeposit(w http.ResponseWriter, r *http.Request) {
	if err := h.cash.BeginDeposit(r.Context()); err != nil {
		h.cashError(w, "begin deposit", err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]bool{"active": true})
}

func (h *Handler) depositProgress(w http.ResponseWriter, r *http.Request) {
	p, err := h.cash.DepositProgress(r.Context())
	if err != nil {
		h.cashError(w, "deposit progress", err)
		return
	}
	writeJSON(w, http.StatusOK, p)
}

type settleRequest struct {
	TotalYen       int64  `json:"total_yen"`
	IdempotencyKey string `json:"idempotency_key"`
}

func (h *Handler) settleDeposit(w http.ResponseWriter, r *http.Request) {
	var req settleRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.TotalYen <= 0 || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	result, err := h.cash.Settle(r.Context(), req.TotalYen, req.IdempotencyKey)
	var insufficient *cash.InsufficientError
	var settleErr *cash.SettleError
	switch {
	case err == nil:
		writeJSON(w, http.StatusOK, result)
	case errors.As(err, &insufficient):
		writeJSON(w, http.StatusConflict, map[string]any{"error": "insufficient", "received_yen": insufficient.ReceivedYen})
	case errors.As(err, &settleErr):
		h.log.Error("settle deposit", "stage", settleErr.Stage, "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]any{
			"error":        "settle_failed",
			"stage":        settleErr.Stage,
			"received_yen": settleErr.ReceivedYen,
		})
	default:
		h.cashError(w, "settle deposit", err)
	}
}

func (h *Handler) payChange(w http.ResponseWriter, r *http.Request) {
	var req struct {
		AmountYen      int64  `json:"amount_yen"`
		IdempotencyKey string `json:"idempotency_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.AmountYen <= 0 || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	d, err := h.cash.PayChange(r.Context(), req.AmountYen, req.IdempotencyKey)
	if err != nil {
		h.cashError(w, "pay change", err)
		return
	}
	writeJSON(w, http.StatusOK, d)
}

func (h *Handler) cashError(w http.ResponseWriter, op string, err error) {
	h.log.Error(op, "err", err)
	writeJSON(w, http.StatusBadGateway, map[string]string{"error": "cash_machine_unavailable"})
}

func (h *Handler) commitDeposit(w http.ResponseWriter, r *http.Request) {
	var req struct {
		IdempotencyKey string `json:"idempotency_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	received, err := h.cash.Commit(r.Context(), req.IdempotencyKey)
	var settleErr *cash.SettleError
	switch {
	case err == nil:
		writeJSON(w, http.StatusOK, map[string]int64{"received_yen": received})
	case errors.As(err, &settleErr):
		h.log.Error("commit deposit", "stage", settleErr.Stage, "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]any{
			"error":        "settle_failed",
			"stage":        settleErr.Stage,
			"received_yen": settleErr.ReceivedYen,
		})
	default:
		h.cashError(w, "commit deposit", err)
	}
}

func (h *Handler) cancelDeposit(w http.ResponseWriter, r *http.Request) {
	var req struct {
		IdempotencyKey string `json:"idempotency_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	result, err := h.cash.Cancel(r.Context(), req.IdempotencyKey)
	var settleErr *cash.SettleError
	switch {
	case err == nil:
		writeJSON(w, http.StatusOK, result)
	case errors.As(err, &settleErr):
		h.log.Error("cancel deposit", "stage", settleErr.Stage, "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]any{
			"error":        "cancel_failed",
			"stage":        settleErr.Stage,
			"received_yen": settleErr.ReceivedYen,
			"returned_yen": result.ReturnedYen,
		})
	default:
		h.cashError(w, "cancel deposit", err)
	}
}

func (h *Handler) beginSupply(w http.ResponseWriter, r *http.Request) {
	if err := h.cash.BeginSupply(r.Context()); err != nil {
		h.cashError(w, "begin supply", err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]bool{"active": true})
}

func (h *Handler) supplyCounts(w http.ResponseWriter, r *http.Request) {
	c, err := h.cash.SupplyCounts(r.Context())
	if err != nil {
		h.cashError(w, "supply counts", err)
		return
	}
	writeJSON(w, http.StatusOK, c)
}

func (h *Handler) endSupply(w http.ResponseWriter, r *http.Request) {
	c, err := h.cash.EndSupply(r.Context())
	if err != nil {
		h.cashError(w, "end supply", err)
		return
	}
	writeJSON(w, http.StatusOK, c)
}

func (h *Handler) collect(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Target         cash.CollectTarget `json:"target"`
		IdempotencyKey string             `json:"idempotency_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || !req.Target.Valid() || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	d, err := h.cash.Collect(r.Context(), req.Target, req.IdempotencyKey)
	if err != nil {
		h.cashError(w, "collect", err)
		return
	}
	writeJSON(w, http.StatusOK, d)
}

func (h *Handler) withdraw(w http.ResponseWriter, r *http.Request) {
	var req struct {
		AmountYen      int64  `json:"amount_yen"`
		IdempotencyKey string `json:"idempotency_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.AmountYen <= 0 || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	d, err := h.cash.Withdraw(r.Context(), req.AmountYen, req.IdempotencyKey)
	if errors.Is(err, cash.ErrRefused) {
		h.log.Error("withdraw", "err", err)
		writeJSON(w, http.StatusConflict, map[string]string{"error": "cash_machine_refused"})
		return
	}
	if err != nil {
		h.cashError(w, "withdraw", err)
		return
	}
	writeJSON(w, http.StatusOK, d)
}

func (h *Handler) resetCash(w http.ResponseWriter, r *http.Request) {
	var req struct {
		IdempotencyKey string `json:"idempotency_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.IdempotencyKey == "" {
		badRequest(w)
		return
	}
	result, err := h.cash.Reset(r.Context(), req.IdempotencyKey)
	var settleErr *cash.SettleError
	switch {
	case err == nil:
		writeJSON(w, http.StatusOK, result)
	case errors.As(err, &settleErr):
		h.log.Error("reset cash machine", "stage", settleErr.Stage, "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]any{
			"error":        "reset_failed",
			"kind":         result.Kind,
			"stage":        settleErr.Stage,
			"received_yen": settleErr.ReceivedYen,
			"returned_yen": result.ReturnedYen,
		})
	case errors.Is(err, cash.ErrDepositOpen):
		h.log.Error("reset cash machine", "err", err)
		writeJSON(w, http.StatusConflict, map[string]string{"error": "deposit_session_stuck"})
	default:
		h.cashError(w, "reset cash machine", err)
	}
}

func badRequest(w http.ResponseWriter) {
	writeJSON(w, http.StatusBadRequest, map[string]string{"error": "bad_request"})
}
