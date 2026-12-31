package glory

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
)

var (
	ErrNoControl = errors.New("glory control lease is not held")
	ErrRevoked   = errors.New("glory control lease was taken by another client")
)

var errHeld = errors.New("glory control lease is held by another client")

type lease struct {
	http      *http.Client
	eventsURL string
	log       *slog.Logger
	retry     time.Duration
	lostRetry time.Duration
	wake      chan struct{}

	mu    sync.Mutex
	token string
	// force is set by reclaim until the lease is taken from the other client.
	force bool
	// lost means another client holds the lease; it is taken back once that client lets go.
	lost    bool
	changed chan struct{}
}

func newLease(c *http.Client, eventsURL string, log *slog.Logger) *lease {
	return &lease{
		http: c, eventsURL: eventsURL, log: log,
		retry: time.Second, lostRetry: 5 * time.Second,
		wake: make(chan struct{}, 1), changed: make(chan struct{}),
	}
}

func (l *lease) run(ctx context.Context) {
	for ctx.Err() == nil {
		err := l.stream(ctx)
		if ctx.Err() != nil {
			return
		}
		delay := l.retry
		if errors.Is(err, ErrRevoked) || errors.Is(err, errHeld) {
			delay = l.lostRetry
		} else {
			l.log.Warn("glory event stream ended", "err", err)
		}
		select {
		case <-ctx.Done():
			return
		case <-l.wake:
		case <-time.After(delay):
		}
	}
}

func (l *lease) stream(ctx context.Context) error {
	l.mu.Lock()
	token, force := l.token, l.force
	l.mu.Unlock()
	q := url.Values{"control": {"true"}}
	if token != "" {
		q.Set("token", token)
	}
	if force {
		q.Set("force", "true")
	}
	res, err := l.get(ctx, q)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	if res.StatusCode == http.StatusConflict || res.StatusCode == http.StatusForbidden {
		if token != "" && !force {
			// A stale token is refused too; only a refusal without one means another client holds it.
			l.mu.Lock()
			if l.token == token {
				l.token = ""
			}
			l.mu.Unlock()
			return fmt.Errorf("events: HTTP %d with a stored token", res.StatusCode)
		}
		l.lose()
		return errHeld
	}
	if res.StatusCode != http.StatusOK {
		return fmt.Errorf("events: HTTP %d", res.StatusCode)
	}

	var event, data string
	sc := bufio.NewScanner(res.Body)
	for sc.Scan() {
		line := sc.Text()
		switch {
		case line == "":
			if err := l.dispatch(event, data); err != nil {
				return err
			}
			event, data = "", ""
		case strings.HasPrefix(line, "event:"):
			event = strings.TrimSpace(strings.TrimPrefix(line, "event:"))
		case strings.HasPrefix(line, "data:"):
			if data != "" {
				data += "\n"
			}
			data += strings.TrimPrefix(strings.TrimPrefix(line, "data:"), " ")
		}
	}
	if err := sc.Err(); err != nil {
		return err
	}
	return errors.New("events: stream closed")
}

func (l *lease) get(ctx context.Context, q url.Values) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, l.eventsURL+"?"+q.Encode(), nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Accept", "text/event-stream")
	return l.http.Do(req)
}

func (l *lease) dispatch(event, data string) error {
	switch event {
	case "control":
		var c struct {
			Token string `json:"token"`
		}
		if err := json.Unmarshal([]byte(data), &c); err != nil || c.Token == "" {
			return fmt.Errorf("control event: %q", data)
		}
		l.grant(c.Token)
	case "control_revoked":
		l.lose()
		return ErrRevoked
	}
	return nil
}

func (l *lease) grant(token string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if l.lost {
		l.log.Info("glory control lease taken back")
	}
	l.token, l.force, l.lost = token, false, false
	l.notify()
}

func (l *lease) lose() {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.token = ""
	if !l.force && !l.lost {
		l.lost = true
		l.log.Warn("glory control lease is held by another client; waiting for it to be released")
	}
	l.notify()
}

func (l *lease) notify() {
	close(l.changed)
	l.changed = make(chan struct{})
}

func (l *lease) isLost() bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.lost
}

// reclaim takes the lease back at once, even when another client still holds it.
func (l *lease) reclaim(ctx context.Context, timeout time.Duration) error {
	l.mu.Lock()
	if l.token != "" {
		l.mu.Unlock()
		return nil
	}
	wasLost := l.lost
	l.force, l.lost = true, false
	l.mu.Unlock()
	select {
	case l.wake <- struct{}{}:
	default:
	}
	_, err := l.wait(ctx, timeout)
	if err != nil {
		l.mu.Lock()
		l.force = false
		if l.token == "" && wasLost && !l.lost {
			l.lost = true
			l.notify()
		}
		l.mu.Unlock()
	}
	return err
}

func (l *lease) wait(ctx context.Context, timeout time.Duration) (string, error) {
	deadline := time.NewTimer(timeout)
	defer deadline.Stop()
	for {
		l.mu.Lock()
		token, lost, changed := l.token, l.lost, l.changed
		l.mu.Unlock()
		if token != "" {
			return token, nil
		}
		if lost {
			return "", ErrRevoked
		}
		select {
		case <-ctx.Done():
			return "", ctx.Err()
		case <-deadline.C:
			return "", ErrNoControl
		case <-changed:
		}
	}
}
