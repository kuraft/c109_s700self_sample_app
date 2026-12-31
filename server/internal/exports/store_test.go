package exports

import (
	"errors"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestSaveKeepsHistoryAndLatest(t *testing.T) {
	dir := t.TempDir()
	s := &Store{Dir: dir, Now: func() time.Time { return time.Date(2026, 12, 11, 5, 0, 0, 0, time.UTC) }}
	if _, err := s.Latest("products"); !errors.Is(err, ErrNotFound) {
		t.Fatalf("got %v", err)
	}
	name, err := s.Save("products", []byte(`[1]`))
	if err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(filepath.Join(dir, name)); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Save("products", []byte(`[2]`)); err != nil {
		t.Fatal(err)
	}
	b, err := s.Latest("products")
	if err != nil || string(b) != `[2]` {
		t.Fatalf("latest %q, %v", b, err)
	}
}

func TestUnknownKind(t *testing.T) {
	s := &Store{Dir: t.TempDir()}
	if _, err := s.Save("../etc", []byte(`{}`)); err == nil {
		t.Fatal("want error")
	}
}

func TestOldExportsArePruned(t *testing.T) {
	dir := t.TempDir()
	at := time.Date(2026, 1, 1, 0, 0, 0, 0, time.UTC)
	s := &Store{Dir: dir, Now: func() time.Time { at = at.Add(time.Second); return at }}
	for range keep + 5 {
		if _, err := s.Save("transactions", []byte(`[]`)); err != nil {
			t.Fatal(err)
		}
	}
	files, _ := filepath.Glob(filepath.Join(dir, "transactions-2*.json"))
	if len(files) != keep {
		t.Fatalf("got %d files", len(files))
	}
}
