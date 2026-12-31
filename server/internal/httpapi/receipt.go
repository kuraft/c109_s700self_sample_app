package httpapi

import (
	"encoding/json"
	"errors"
	"net/http"

	"github.com/kuraft/s700self/server/internal/printers"
	"github.com/kuraft/s700self/server/internal/receipt"
)

func (h *Handler) printReceipt(w http.ResponseWriter, r *http.Request) {
	sel := h.printers.Selected()
	if !sel.Configured() {
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "printer_not_configured"})
		return
	}
	var rc receipt.Receipt
	if err := json.NewDecoder(r.Body).Decode(&rc); err != nil || rc.Validate() != nil {
		badRequest(w)
		return
	}
	columns, ok := receipt.Columns(sel.PaperWidthMM)
	if !ok {
		h.log.Error("render receipt", "paper_width_mm", sel.PaperWidthMM)
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "printer_not_configured"})
		return
	}
	data, err := receipt.Render(rc, columns)
	if err != nil {
		h.log.Error("render receipt", "err", err)
		badRequest(w)
		return
	}
	if err := h.printers.Print(r.Context(), data); err != nil {
		if errors.Is(err, printers.ErrNotConfigured) {
			writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "printer_not_configured"})
			return
		}
		h.log.Error("print receipt", "err", err)
		writeJSON(w, http.StatusBadGateway, map[string]string{"error": "printer_unavailable"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]bool{"printed": true})
}
