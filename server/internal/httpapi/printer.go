package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"time"

	"github.com/kuraft/s700self/server/internal/printers"
)

type Printers interface {
	Print(ctx context.Context, data []byte) error
	Selected() printers.Selection
	Update(c printers.Change) (printers.Selection, error)
	Discover(ctx context.Context) ([]printers.Found, error)
}

func (h *Handler) selectedPrinter(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, h.printers.Selected())
}

func (h *Handler) selectPrinter(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Addr         *string `json:"addr"`
		PaperWidthMM *int    `json:"paper_width_mm"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || (req.Addr == nil && req.PaperWidthMM == nil) {
		badRequest(w)
		return
	}
	sel, err := h.printers.Update(printers.Change{Addr: req.Addr, PaperWidthMM: req.PaperWidthMM})
	if err != nil {
		if errors.Is(err, printers.ErrInvalidAddr) || errors.Is(err, printers.ErrInvalidPaperWidth) {
			badRequest(w)
			return
		}
		h.log.Error("select printer", "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "printer_not_saved"})
		return
	}
	writeJSON(w, http.StatusOK, sel)
}

func (h *Handler) discoverPrinters(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), discoverTimeout)
	defer cancel()
	found, err := h.printers.Discover(ctx)
	if err != nil && !errors.Is(err, context.DeadlineExceeded) && !errors.Is(err, context.Canceled) {
		h.log.Error("discover printers", "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]string{"error": "discovery_failed"})
		return
	}
	if found == nil {
		found = []printers.Found{}
	}
	writeJSON(w, http.StatusOK, map[string]any{"printers": found})
}

const discoverTimeout = 5 * time.Second
