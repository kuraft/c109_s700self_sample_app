package glory

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"sync"
	"testing"
	"time"

	"github.com/kuraft/s700self/server/internal/cash"
)

type fakeGlory struct {
	resetProblem string
	progress     string
	mu           sync.Mutex
	held         bool
	forced       int
	requests     []string
	keys         []string
	revokeNow    chan struct{}
	dropNow      chan struct{}
}

func (f *fakeGlory) setHeld(held bool) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.held = held
}

func (f *fakeGlory) forcedCount() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.forced
}

func (f *fakeGlory) handler(t *testing.T) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /v1/devices/main/events", func(w http.ResponseWriter, r *http.Request) {
		f.mu.Lock()
		if f.held && r.URL.Query().Get("force") != "true" {
			f.mu.Unlock()
			w.WriteHeader(http.StatusConflict)
			return
		}
		if r.URL.Query().Get("force") == "true" {
			f.forced++
			f.held = false
		}
		f.mu.Unlock()
		w.Header().Set("Content-Type", "text/event-stream")
		fmt.Fprint(w, "event: control\ndata: {\"token\":\"tok\",\"grace_secs\":10}\n\n")
		w.(http.Flusher).Flush()
		select {
		case <-r.Context().Done():
		case <-f.revokeNow:
			f.setHeld(true)
			fmt.Fprint(w, "event: control_revoked\ndata: {}\n\n")
			w.(http.Flusher).Flush()
		case <-f.dropNow:
			f.setHeld(true)
		}
	})
	mux.HandleFunc("POST /v1/devices/main/", func(w http.ResponseWriter, r *http.Request) {
		f.mu.Lock()
		f.requests = append(f.requests, r.URL.Path)
		f.keys = append(f.keys, r.Header.Get("Idempotency-Key"))
		f.mu.Unlock()
		if r.Header.Get("X-Control-Token") != "tok" {
			w.WriteHeader(http.StatusForbidden)
			return
		}
		body, _ := io.ReadAll(r.Body)
		switch r.URL.Path {
		case "/v1/devices/main/dispense":
			var req map[string]any
			_ = json.Unmarshal(body, &req)
			if req["amount_yen"] != float64(240) || req["exit"] != "payout" {
				t.Errorf("dispense body %s", body)
			}
			fmt.Fprint(w, `{"outcome":"ok","actual":{"100":2,"10":4},"actual_total_yen":240,"discrepancy":false}`)
		case "/v1/devices/main/deposit/end":
			switch string(body) {
			case `{"how":"no_change"}`:
				fmt.Fprint(w, `{"confirmed":{"counts":{"1000":1},"total_yen":1000},"repaid":null}`)
			case `{"how":"repay"}`:
				fmt.Fprint(w, `{"confirmed":{"counts":{"1000":3},"total_yen":3000},"repaid":{"outcome":"ok","actual":{"1000":1},"actual_total_yen":1000,"discrepancy":false}}`)
			default:
				t.Errorf("end body %s", body)
			}
		case "/v1/devices/main/deposit/fix":
			fmt.Fprint(w, `{"counts":{"1000":1},"total_yen":1000}`)
		case "/v1/devices/main/reset":
			if f.resetProblem != "" {
				w.Header().Set("Content-Type", "application/problem+json")
				w.WriteHeader(http.StatusConflict)
				fmt.Fprint(w, f.resetProblem)
				return
			}
			fmt.Fprint(w, `{"accepted":true}`)
		case "/v1/devices/main/deposit/begin":
			w.Header().Set("Content-Type", "application/problem+json")
			w.WriteHeader(http.StatusConflict)
			fmt.Fprint(w, `{"type":"https://glory-api.example/errors/session-conflict","detail":"busy"}`)
		default:
			fmt.Fprint(w, `{}`)
		}
	})
	mux.HandleFunc("GET /v1/devices/main/deposit/progress", func(w http.ResponseWriter, r *http.Request) {
		if f.progress != "" {
			fmt.Fprint(w, f.progress)
			return
		}
		fmt.Fprint(w, `{"active":true,"phase":"counting","realtime_counts":{"1000":1,"100":2},"fault":null}`)
	})
	mux.HandleFunc("GET /v1/devices/main", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprint(w, `{"id":"main","status":"online"}`)
	})
	mux.HandleFunc("GET /v1/devices/main/cash-counts", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprint(w, `{"counts":{"1000":5,"100":10},"total_yen":6000,"discrepancy":false}`)
	})
	return mux
}

func start(t *testing.T, f *fakeGlory) *Client {
	t.Helper()
	srv := httptest.NewServer(f.handler(t))
	t.Cleanup(srv.Close)
	c := NewClient(srv.URL, "main", slog.New(slog.NewTextHandler(io.Discard, nil)))
	c.lease.retry = 10 * time.Millisecond
	c.lease.lostRetry = 10 * time.Millisecond
	ctx, cancel := context.WithCancel(context.Background())
	t.Cleanup(cancel)
	go c.Run(ctx)
	return c
}

func TestControlCallsCarryTokenAndKey(t *testing.T) {
	f := &fakeGlory{revokeNow: make(chan struct{})}
	c := start(t, f)
	ctx := context.Background()

	got, err := c.Dispense(ctx, 240, "k:dispense")
	if err != nil {
		t.Fatal(err)
	}
	if got.Outcome != "ok" || got.ActualYen != 240 || got.Actual["100"] != 2 {
		t.Fatalf("got %+v", got)
	}
	total, err := c.EndDeposit(ctx, "k:end")
	if err != nil || total != 1000 {
		t.Fatalf("end %d %v", total, err)
	}
	if f.keys[0] != "k:dispense" || f.keys[1] != "k:end" {
		t.Fatalf("keys %v", f.keys)
	}
}

func TestRepayDeposit(t *testing.T) {
	c := start(t, &fakeGlory{revokeNow: make(chan struct{})})
	r, err := c.RepayDeposit(context.Background(), "k:repay")
	if err != nil || r.ReceivedYen != 3000 || r.Repaid == nil || r.Repaid.ActualYen != 1000 {
		t.Fatalf("repay %+v %v", r, err)
	}
}

func TestReadsProgressAndStatus(t *testing.T) {
	c := start(t, &fakeGlory{revokeNow: make(chan struct{})})
	p, err := c.DepositProgress(context.Background())
	if err != nil || p.InsertedYen != 1200 || p.Phase != "counting" {
		t.Fatalf("progress %+v %v", p, err)
	}
	s, err := c.Status(context.Background())
	if err != nil || !s.Online || s.TotalYen != 6000 {
		t.Fatalf("status %+v %v", s, err)
	}
}

func TestProgressTellsRejectingFromFault(t *testing.T) {
	for name, tc := range map[string]struct {
		body      string
		fault     string
		rejecting bool
	}{
		"rejecting": {`{"active":true,"phase":"counting","fault":"DepositFault { unit: Coin, detail: Rejecting }","fault_unit":"coin","fault_detail":"rejecting"}`, "", true},
		"error":     {`{"active":true,"phase":"counting","fault":"DepositFault { unit: Bill, detail: Error }","fault_unit":"bill","fault_detail":"error"}`, "DepositFault { unit: Bill, detail: Error }", false},
		"older api": {`{"active":true,"phase":"counting","fault":"DepositFault { unit: Coin, detail: Rejecting }"}`, "DepositFault { unit: Coin, detail: Rejecting }", false},
	} {
		t.Run(name, func(t *testing.T) {
			c := start(t, &fakeGlory{revokeNow: make(chan struct{}), progress: tc.body})
			p, err := c.DepositProgress(context.Background())
			if err != nil || p.Fault != tc.fault || p.Rejecting != tc.rejecting {
				t.Fatalf("progress %+v %v", p, err)
			}
		})
	}
}

func TestProblemIsReturnedAsError(t *testing.T) {
	c := start(t, &fakeGlory{revokeNow: make(chan struct{})})
	err := c.BeginDeposit(context.Background())
	var ge *Error
	if !errors.As(err, &ge) || ge.Status != http.StatusConflict || ge.Detail != "busy" {
		t.Fatalf("err %v", err)
	}
	if !errors.Is(err, cash.ErrDepositOpen) {
		t.Fatalf("session conflict not mapped: %v", err)
	}
}

func TestErrorsBeforeTheMachineAreRefusals(t *testing.T) {
	for status, refused := range map[int]bool{409: true, 422: true, 503: false, 502: false, 504: false, 500: false} {
		if got := errors.Is(&Error{Status: status}, cash.ErrRefused); got != refused {
			t.Errorf("status %d: refused %v", status, got)
		}
	}
}

func waitControl(t *testing.T, c *Client) {
	t.Helper()
	deadline := time.Now().Add(time.Second)
	for time.Now().Before(deadline) {
		if _, err := c.lease.wait(context.Background(), 10*time.Millisecond); err == nil {
			return
		}
	}
	t.Fatal("lease not taken")
}

func TestWaitsForLeaseHeldAtStart(t *testing.T) {
	f := &fakeGlory{held: true}
	c := start(t, f)
	waitLost(t, c)
	f.setHeld(false)
	waitControl(t, c)
	if n := f.forcedCount(); n != 0 {
		t.Fatalf("forced %d", n)
	}
}

func waitLost(t *testing.T, c *Client) {
	t.Helper()
	deadline := time.Now().Add(time.Second)
	for time.Now().Before(deadline) {
		if _, err := c.lease.wait(context.Background(), 10*time.Millisecond); errors.Is(err, ErrRevoked) {
			return
		}
	}
	t.Fatal("lease not lost")
}

func TestRevokedLeaseIsTakenBackOnlyWhenFree(t *testing.T) {
	f := &fakeGlory{revokeNow: make(chan struct{})}
	c := start(t, f)
	ctx := context.Background()
	if _, err := c.lease.wait(ctx, time.Second); err != nil {
		t.Fatal(err)
	}
	f.revokeNow <- struct{}{}
	waitLost(t, c)
	if err := c.PauseDeposit(ctx); !errors.Is(err, ErrRevoked) {
		t.Fatalf("control while lost: %v", err)
	}
	if s, err := c.Status(ctx); err != nil || !s.ControlLost {
		t.Fatalf("status %+v %v", s, err)
	}
	time.Sleep(50 * time.Millisecond)
	if n := f.forcedCount(); n != 0 {
		t.Fatalf("forced %d while another client held the lease", n)
	}

	f.setHeld(false)
	waitControl(t, c)
	if s, err := c.Status(ctx); err != nil || s.ControlLost {
		t.Fatalf("status %+v %v", s, err)
	}
	if n := f.forcedCount(); n != 0 {
		t.Fatalf("forced %d", n)
	}
}

func TestLeaseTakenDuringDisconnectIsNotForced(t *testing.T) {
	f := &fakeGlory{dropNow: make(chan struct{})}
	c := start(t, f)
	if _, err := c.lease.wait(context.Background(), time.Second); err != nil {
		t.Fatal(err)
	}
	f.dropNow <- struct{}{}
	waitLost(t, c)
	time.Sleep(50 * time.Millisecond)
	if n := f.forcedCount(); n != 0 {
		t.Fatalf("forced %d", n)
	}
}

func TestTakeControlForcesLostLease(t *testing.T) {
	f := &fakeGlory{revokeNow: make(chan struct{})}
	c := start(t, f)
	ctx := context.Background()
	waitControl(t, c)
	f.revokeNow <- struct{}{}
	waitLost(t, c)

	if err := c.TakeControl(ctx); err != nil {
		t.Fatal(err)
	}
	if n := f.forcedCount(); n != 1 {
		t.Fatalf("forced %d", n)
	}
	if err := c.PauseDeposit(ctx); err != nil {
		t.Fatal(err)
	}
	if s, err := c.Status(ctx); err != nil || s.ControlLost {
		t.Fatalf("status %+v %v", s, err)
	}
}

func TestTakeControlFailsWithoutGloryAPI(t *testing.T) {
	srv := httptest.NewServer(http.NotFoundHandler())
	srv.Close()
	c := NewClient(srv.URL, "main", slog.New(slog.NewTextHandler(io.Discard, nil)))
	c.lease.retry = 10 * time.Millisecond
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	go c.Run(ctx)
	if err := c.lease.reclaim(ctx, 50*time.Millisecond); !errors.Is(err, ErrNoControl) {
		t.Fatalf("err %v", err)
	}
}

func TestResetMapsRefusals(t *testing.T) {
	cases := []struct {
		problem string
		want    error
	}{
		{"", nil},
		{`{"type":"https://glory-api.example/errors/session-conflict","detail":"論理セッション \"supply\" 中のため実行できない（要求: idle）"}`, cash.ErrSupplyOpen},
		{`{"type":"https://glory-api.example/errors/session-conflict","detail":"論理セッション \"deposit\" 中のため実行できない（要求: idle）"}`, cash.ErrDepositOpen},
		{`{"type":"https://glory-api.example/errors/impossible","detail":"refused"}`, cash.ErrNothingToReset},
	}
	for _, tc := range cases {
		c := start(t, &fakeGlory{revokeNow: make(chan struct{}), resetProblem: tc.problem})
		err := c.Reset(context.Background())
		if (tc.want == nil && err != nil) || (tc.want != nil && !errors.Is(err, tc.want)) {
			t.Fatalf("%s: err %v, want %v", tc.problem, err, tc.want)
		}
	}
}
