package printers

import (
	"context"
	"encoding/json"
	"errors"
	"io/fs"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"

	"github.com/kuraft/s700self/server/internal/receipt"
)

var (
	ErrNotConfigured     = errors.New("printer not configured")
	ErrInvalidAddr       = errors.New("invalid printer address")
	ErrInvalidPaperWidth = errors.New("invalid paper width")
)

type Found struct {
	Addr string `json:"addr"`
	Name string `json:"name"`
}

type Selection struct {
	Addr         string `json:"addr,omitempty"`
	Device       string `json:"device,omitempty"`
	PaperWidthMM int    `json:"paper_width_mm"`
}

func (s Selection) Configured() bool { return s.Addr != "" || s.Device != "" }

type Change struct {
	Addr         *string
	PaperWidthMM *int
}

type saved struct {
	Addr         string `json:"addr,omitempty"`
	PaperWidthMM int    `json:"paper_width_mm,omitempty"`
}

type Finder interface {
	Find(ctx context.Context) ([]Found, error)
}

type Service struct {
	path     string
	fallback Selection
	finder   Finder

	mu      sync.Mutex
	saved   saved
	printMu sync.Mutex
}

func Open(path string, fallback Selection, finder Finder) (*Service, error) {
	s := &Service{path: path, fallback: fallback, finder: finder}
	b, err := os.ReadFile(path)
	switch {
	case errors.Is(err, fs.ErrNotExist):
		return s, nil
	case err != nil:
		return nil, err
	}
	var sv saved
	if err := json.Unmarshal(b, &sv); err != nil {
		return s, nil
	}
	if _, ok := receipt.Columns(sv.PaperWidthMM); !ok {
		sv.PaperWidthMM = 0
	}
	s.saved = sv
	return s, nil
}

func (s *Service) Selected() Selection {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.selectedLocked()
}

func (s *Service) selectedLocked() Selection {
	sel := s.fallback
	if s.saved.Addr != "" {
		sel.Addr, sel.Device = s.saved.Addr, ""
	}
	if s.saved.PaperWidthMM != 0 {
		sel.PaperWidthMM = s.saved.PaperWidthMM
	}
	return sel
}

// Update applies only the fields that are set. An empty Addr goes back to the fallback printer.
func (s *Service) Update(c Change) (Selection, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	next := s.saved
	if c.Addr != nil {
		next.Addr = ""
		if *c.Addr != "" {
			normalized, err := normalizeAddr(*c.Addr)
			if err != nil {
				return Selection{}, err
			}
			next.Addr = normalized
		}
	}
	if c.PaperWidthMM != nil {
		if _, ok := receipt.Columns(*c.PaperWidthMM); !ok {
			return Selection{}, ErrInvalidPaperWidth
		}
		next.PaperWidthMM = *c.PaperWidthMM
	}
	if err := persist(s.path, next); err != nil {
		return Selection{}, err
	}
	s.saved = next
	return s.selectedLocked(), nil
}

func (s *Service) Discover(ctx context.Context) ([]Found, error) {
	return s.finder.Find(ctx)
}

func (s *Service) Print(ctx context.Context, data []byte) error {
	sel := s.Selected()
	var p receipt.Printer
	switch {
	case sel.Addr != "":
		p = &receipt.NetworkPrinter{Addr: sel.Addr}
	case sel.Device != "":
		p = &receipt.DevicePrinter{Path: sel.Device}
	default:
		return ErrNotConfigured
	}
	s.printMu.Lock()
	defer s.printMu.Unlock()
	return p.Print(ctx, data)
}

func normalizeAddr(addr string) (string, error) {
	host, port, err := net.SplitHostPort(addr)
	if err != nil {
		host, port = strings.TrimSuffix(strings.TrimPrefix(addr, "["), "]"), strconv.Itoa(rawPrintPort)
	}
	if host == "" {
		return "", ErrInvalidAddr
	}
	if n, err := strconv.Atoi(port); err != nil || n < 1 || n > 65535 {
		return "", ErrInvalidAddr
	}
	return net.JoinHostPort(host, port), nil
}

func persist(path string, sv saved) error {
	if sv == (saved{}) {
		if err := os.Remove(path); err != nil && !errors.Is(err, fs.ErrNotExist) {
			return err
		}
		return nil
	}
	b, err := json.Marshal(sv)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	tmp, err := os.CreateTemp(filepath.Dir(path), ".printer-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	if _, err := tmp.Write(b); err != nil {
		tmp.Close()
		return err
	}
	if err := tmp.Sync(); err != nil {
		tmp.Close()
		return err
	}
	if err := tmp.Close(); err != nil {
		return err
	}
	return os.Rename(tmp.Name(), path)
}
