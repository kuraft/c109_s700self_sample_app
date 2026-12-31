package httpapi

import (
	"context"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/kuraft/s700self/server/internal/exports"
	"github.com/kuraft/s700self/server/internal/printers"
)

type fakePrinters struct {
	selected printers.Selection
	found    []printers.Found
	printed  [][]byte
}

func (f *fakePrinters) Print(_ context.Context, data []byte) error {
	f.printed = append(f.printed, data)
	return nil
}
func (f *fakePrinters) Selected() printers.Selection { return f.selected }
func (f *fakePrinters) Update(c printers.Change) (printers.Selection, error) {
	if c.Addr != nil && *c.Addr == "bad" {
		return printers.Selection{}, printers.ErrInvalidAddr
	}
	if c.PaperWidthMM != nil && *c.PaperWidthMM != 58 && *c.PaperWidthMM != 80 {
		return printers.Selection{}, printers.ErrInvalidPaperWidth
	}
	if c.Addr != nil {
		f.selected.Addr = *c.Addr
	}
	if c.PaperWidthMM != nil {
		f.selected.PaperWidthMM = *c.PaperWidthMM
	}
	return f.selected, nil
}
func (f *fakePrinters) Discover(context.Context) ([]printers.Found, error) { return f.found, nil }

func printerServer(t *testing.T, p *fakePrinters) *httptest.Server {
	t.Helper()
	s := httptest.NewServer(NewHandler("test", fakeIssuer{}, &fakeCash{}, p, &exports.Store{Dir: t.TempDir()}, slog.New(slog.NewTextHandler(io.Discard, nil))))
	t.Cleanup(s.Close)
	return s
}

func TestDiscoverPrinters(t *testing.T) {
	s := printerServer(t, &fakePrinters{found: []printers.Found{{Addr: "192.168.1.20:9100", Name: "TM-m30III"}}})
	code, body := call(t, s, http.MethodGet, "/v1/printers", "")
	list, _ := body["printers"].([]any)
	if code != http.StatusOK || len(list) != 1 || list[0].(map[string]any)["addr"] != "192.168.1.20:9100" {
		t.Fatalf("code %d body %v", code, body)
	}

	code, body = call(t, printerServer(t, &fakePrinters{}), http.MethodGet, "/v1/printers", "")
	if list, ok := body["printers"].([]any); code != http.StatusOK || !ok || len(list) != 0 {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestSelectPrinter(t *testing.T) {
	p := &fakePrinters{}
	s := printerServer(t, p)
	if code, _ := call(t, s, http.MethodPut, "/v1/printer", `{"addr":"bad"}`); code != http.StatusBadRequest {
		t.Fatalf("code %d", code)
	}
	code, body := call(t, s, http.MethodPut, "/v1/printer", `{"addr":"192.168.1.20:9100"}`)
	if code != http.StatusOK || body["addr"] != "192.168.1.20:9100" {
		t.Fatalf("code %d body %v", code, body)
	}
	if code, body := call(t, s, http.MethodGet, "/v1/printer", ""); code != http.StatusOK || body["addr"] != "192.168.1.20:9100" {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestSelectPaperWidth(t *testing.T) {
	p := &fakePrinters{selected: printers.Selection{Addr: "192.168.1.20:9100", PaperWidthMM: 58}}
	s := printerServer(t, p)
	for _, body := range []string{`{}`, `{"paper_width_mm":76}`} {
		if code, _ := call(t, s, http.MethodPut, "/v1/printer", body); code != http.StatusBadRequest {
			t.Fatalf("%s: code %d", body, code)
		}
	}
	code, body := call(t, s, http.MethodPut, "/v1/printer", `{"paper_width_mm":80}`)
	if code != http.StatusOK || body["paper_width_mm"] != float64(80) || body["addr"] != "192.168.1.20:9100" {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestReceiptFollowsPaperWidth(t *testing.T) {
	const rc = `{"store_name":"店","time":"2026-12-26 10:00","transaction_id":"t1","lines":[{"name":"コーヒー","quantity":1,"amount_yen":500,"rate_percent":10}],"total_yen":500,"taxes":[{"rate_percent":10,"taxable_yen":500,"tax_yen":45}],"payment":{"method":"cash","received_yen":500}}`
	for mm, cols := range map[int]int{58: 32, 80: 42} {
		p := &fakePrinters{selected: printers.Selection{Addr: "192.168.1.20:9100", PaperWidthMM: mm}}
		if code, body := call(t, printerServer(t, p), http.MethodPost, "/v1/receipts", rc); code != http.StatusOK {
			t.Fatalf("%dmm: code %d body %v", mm, code, body)
		}
		rule := "\x1bJ\x0c" + strings.Repeat("-", cols) + "\n"
		if len(p.printed) != 1 || !strings.Contains(string(p.printed[0]), rule) {
			t.Fatalf("%dmm: rule of %d columns not found", mm, cols)
		}
	}
}
