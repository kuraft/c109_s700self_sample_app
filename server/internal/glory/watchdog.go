package glory

import (
	"context"
	"log/slog"
	"net/http"
	"time"
)

// watchdog asks glory_api to reconnect when it reports the cash machine as cut off.
// glory_api gives up on a link that stays down and does not reopen the serial port on
// its own, so without this the register stays without a cash machine until someone restarts it.
//
// A reconnect reopens the serial port, so it is only sent after the machine has looked cut off
// on [confirmChecks] checks in a row, and failed attempts back off up to [maxBackoff].
type watchdog struct {
	client   *Client
	log      *slog.Logger
	interval time.Duration

	bad      int
	failures int
	nextTry  time.Time
}

const (
	confirmChecks = 2
	checkTimeout  = 15 * time.Second
	maxBackoff    = 10 * time.Minute
)

func (w *watchdog) run(ctx context.Context) {
	t := time.NewTicker(w.interval)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case now := <-t.C:
			w.check(ctx, now)
		}
	}
}

func (w *watchdog) check(ctx context.Context, now time.Time) {
	ctx, cancel := context.WithTimeout(ctx, checkTimeout)
	defer cancel()
	var detail struct {
		Status string `json:"status"`
	}
	if err := w.client.do(ctx, http.MethodGet, "", nil, "", &detail); err != nil {
		w.log.Debug("glory status check failed", "err", err)
		return
	}
	if !needsReconnect(detail.Status) {
		w.bad, w.failures, w.nextTry = 0, 0, time.Time{}
		return
	}
	w.bad++
	if w.bad < confirmChecks || now.Before(w.nextTry) || w.client.lease.isLost() {
		return
	}
	w.log.Warn("cash machine cut off; asking glory_api to reconnect", "status", detail.Status)
	var result struct {
		Reconnected bool   `json:"reconnected"`
		Reason      string `json:"reason"`
	}
	if err := w.client.control(ctx, "/reconnect", nil, "", &result); err != nil {
		w.failures++
		w.nextTry = now.Add(backoff(w.interval, w.failures))
		w.log.Warn("glory reconnect failed", "err", err, "next_try", w.nextTry)
		return
	}
	w.log.Info("glory reconnect", "reconnected", result.Reconnected, "reason", result.Reason)
}

// needsReconnect is true only for a link glory_api has given up on. "online" (even while a poll is
// slow), "unavailable" (glory_api is still retrying to open by itself) and "faulted" (a person has
// to look) are left alone, so a reconnect never lands in the middle of a payment.
func needsReconnect(status string) bool {
	return status == "disconnected"
}

func backoff(base time.Duration, failures int) time.Duration {
	d := base
	for i := 0; i < failures && d < maxBackoff; i++ {
		d *= 2
	}
	return min(d, maxBackoff)
}
