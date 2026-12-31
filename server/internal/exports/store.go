package exports

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"
)

var ErrNotFound = errors.New("no export yet")

const keep = 30

var kinds = map[string]bool{"products": true, "transactions": true}

func ValidKind(kind string) bool { return kinds[kind] }

type Store struct {
	Dir string
	Now func() time.Time
	mu  sync.Mutex
}

func (s *Store) Save(kind string, data []byte) (string, error) {
	if !ValidKind(kind) {
		return "", fmt.Errorf("unknown kind %q", kind)
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := os.MkdirAll(s.Dir, 0o755); err != nil {
		return "", err
	}
	name := fmt.Sprintf("%s-%s.json", kind, s.now().UTC().Format("20060102T150405.000Z"))
	if err := writeAtomic(filepath.Join(s.Dir, name), data); err != nil {
		return "", err
	}
	if err := writeAtomic(filepath.Join(s.Dir, kind+"-latest.json"), data); err != nil {
		return "", err
	}
	s.prune(kind)
	return name, nil
}

func (s *Store) prune(kind string) {
	files, err := filepath.Glob(filepath.Join(s.Dir, kind+"-2*.json"))
	if err != nil || len(files) <= keep {
		return
	}
	sort.Strings(files)
	for _, f := range files[:len(files)-keep] {
		_ = os.Remove(f)
	}
}

func (s *Store) Latest(kind string) ([]byte, error) {
	if !ValidKind(kind) {
		return nil, fmt.Errorf("unknown kind %q", kind)
	}
	b, err := os.ReadFile(filepath.Join(s.Dir, kind+"-latest.json"))
	if errors.Is(err, os.ErrNotExist) {
		return nil, ErrNotFound
	}
	return b, err
}

func (s *Store) now() time.Time {
	if s.Now != nil {
		return s.Now()
	}
	return time.Now()
}

func writeAtomic(path string, data []byte) error {
	tmp, err := os.CreateTemp(filepath.Dir(path), ".tmp-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	if _, err := tmp.Write(data); err != nil {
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
