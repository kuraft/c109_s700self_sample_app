package httpapi

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"

	"github.com/kuraft/s700self/server/internal/exports"
)

const maxExportBytes = 32 << 20

type ExportStore interface {
	Save(kind string, data []byte) (string, error)
	Latest(kind string) ([]byte, error)
}

func (h *Handler) saveExport(w http.ResponseWriter, r *http.Request) {
	kind := r.PathValue("kind")
	if !exports.ValidKind(kind) {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "unknown_kind"})
		return
	}
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxExportBytes))
	if tooLarge := (*http.MaxBytesError)(nil); errors.As(err, &tooLarge) {
		writeJSON(w, http.StatusRequestEntityTooLarge, map[string]string{"error": "too_large"})
		return
	}
	if err != nil || !json.Valid(data) {
		badRequest(w)
		return
	}
	name, err := h.exports.Save(kind, data)
	if err != nil {
		h.log.Error("save export", "kind", kind, "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "save_failed"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"file": name})
}

func (h *Handler) latestExport(w http.ResponseWriter, r *http.Request) {
	kind := r.PathValue("kind")
	if !exports.ValidKind(kind) {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "unknown_kind"})
		return
	}
	data, err := h.exports.Latest(kind)
	switch {
	case errors.Is(err, exports.ErrNotFound):
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "not_found"})
	case err != nil:
		h.log.Error("read export", "kind", kind, "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "read_failed"})
	default:
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write(data)
	}
}
