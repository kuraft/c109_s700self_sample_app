package glory

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"sync"
	"testing"
	"time"
)

func TestNeedsReconnect(t *testing.T) {
	for status, want := range map[string]bool{"disconnected": true, "online": false, "unavailable": false, "faulted": false} {
		if got := needsReconnect(status); got != want {
			t.Errorf("%s: got %v", status, got)
		}
	}
}

func TestBackoff(t *testing.T) {
	if got := backoff(30*time.Second, 1); got != time.Minute {
		t.Fatalf("1: %v", got)
	}
	if got := backoff(30*time.Second, 10); got != maxBackoff {
		t.Fatalf("10: %v", got)
	}
}

func TestWatchdogReconnectsDisconnectedMachine(t *testing.T) {
	var mu sync.Mutex
	status := `{"status":"disconnected","responsive":false}`
	var reconnects []string
	mux := http.NewServeMux()
	mux.HandleFunc("GET /v1/devices/main/events", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/event-stream")
		fmt.Fprint(w, "event: control\ndata: {\"token\":\"tok\"}\n\n")
		w.(http.Flusher).Flush()
		<-r.Context().Done()
	})
	mux.HandleFunc("GET /v1/devices/main", func(w http.ResponseWriter, _ *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		fmt.Fprint(w, status)
	})
	mux.HandleFunc("POST /v1/devices/main/reconnect", func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		reconnects = append(reconnects, r.Header.Get("X-Control-Token"))
		status = `{"status":"online","responsive":true}`
		fmt.Fprint(w, `{"reconnected":true,"reason":"recovered"}`)
	})
	s := httptest.NewServer(mux)
	defer s.Close()

	c := NewClient(s.URL, "main", slog.New(slog.NewTextHandler(io.Discard, nil)))
	c.watchdog.interval = 20 * time.Millisecond
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	go c.Run(ctx)

	deadline := time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) {
		time.Sleep(50 * time.Millisecond)
		mu.Lock()
		n := len(reconnects)
		mu.Unlock()
		if n > 0 {
			break
		}
	}
	time.Sleep(100 * time.Millisecond)
	mu.Lock()
	defer mu.Unlock()
	if len(reconnects) != 1 || reconnects[0] != "tok" {
		t.Fatalf("reconnects %v", reconnects)
	}
}
