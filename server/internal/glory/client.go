package glory

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/url"
	"strings"
	"time"

	"github.com/kuraft/s700self/server/internal/cash"
)

type Client struct {
	base     string
	http     *http.Client
	lease    *lease
	watchdog *watchdog
}

type Error struct {
	Status int
	Type   string
	Detail string
}

func (e *Error) Error() string {
	return fmt.Sprintf("glory_api HTTP %d %s: %s", e.Status, e.Type, e.Detail)
}

// Is reports a 4xx as a refusal: glory_api answered for this idempotency key without the machine acting.
func (e *Error) Is(target error) bool {
	return target == cash.ErrRefused && e.Status < 500
}

func NewClient(baseURL, deviceID string, log *slog.Logger) *Client {
	base := baseURL + "/v1/devices/" + url.PathEscape(deviceID)
	hc := &http.Client{}
	c := &Client{base: base, http: hc, lease: newLease(hc, base+"/events", log)}
	c.watchdog = &watchdog{client: c, log: log, interval: reconnectCheckInterval}
	return c
}

const reconnectCheckInterval = 30 * time.Second

// Run holds the control lease and reconnects the cash machine when glory_api has given up on it.
func (c *Client) Run(ctx context.Context) {
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	go c.watchdog.run(ctx)
	c.lease.run(ctx)
}

func (c *Client) Status(ctx context.Context) (cash.Status, error) {
	var detail struct {
		Status string `json:"status"`
	}
	if err := c.do(ctx, http.MethodGet, "", nil, "", &detail); err != nil {
		return cash.Status{}, err
	}
	var counts struct {
		Counts      map[string]int64 `json:"counts"`
		TotalYen    int64            `json:"total_yen"`
		Discrepancy bool             `json:"discrepancy"`
	}
	if err := c.do(ctx, http.MethodGet, "/cash-counts", nil, "", &counts); err != nil {
		return cash.Status{}, err
	}
	return cash.Status{
		Online:      detail.Status == "online",
		Counts:      counts.Counts,
		TotalYen:    counts.TotalYen,
		Discrepancy: counts.Discrepancy,
		ControlLost: c.lease.isLost(),
	}, nil
}

func (c *Client) TakeControl(ctx context.Context) error {
	return c.lease.reclaim(ctx, 5*time.Second)
}

// BeginDeposit reports a refusal because a session other than supply is open as cash.ErrDepositOpen.
func (c *Client) BeginDeposit(ctx context.Context) error {
	err := c.control(ctx, "/deposit/begin", nil, "", nil)
	var e *Error
	if errors.As(err, &e) && e.Status == http.StatusConflict &&
		strings.HasSuffix(e.Type, "/session-conflict") && !strings.Contains(e.Detail, `"supply"`) {
		return fmt.Errorf("%w: %w", cash.ErrDepositOpen, err)
	}
	return err
}

func (c *Client) DepositProgress(ctx context.Context) (cash.Progress, error) {
	var p struct {
		Active         bool             `json:"active"`
		Phase          string           `json:"phase"`
		RealtimeCounts map[string]int64 `json:"realtime_counts"`
		Fault          *string          `json:"fault"`
		FaultDetail    *string          `json:"fault_detail"`
	}
	if err := c.do(ctx, http.MethodGet, "/deposit/progress", nil, "", &p); err != nil {
		return cash.Progress{}, err
	}
	out := cash.Progress{Active: p.Active, Phase: p.Phase, Counts: p.RealtimeCounts, InsertedYen: totalYen(p.RealtimeCounts)}
	switch {
	case p.FaultDetail != nil && *p.FaultDetail == "rejecting":
		out.Rejecting = true
	case p.Fault != nil:
		out.Fault = *p.Fault
	}
	return out, nil
}

func (c *Client) PauseDeposit(ctx context.Context) error {
	return c.control(ctx, "/deposit/pause", nil, "", nil)
}

func (c *Client) RestartDeposit(ctx context.Context) error {
	return c.control(ctx, "/deposit/restart", nil, "", nil)
}

func (c *Client) FixDeposit(ctx context.Context) (int64, error) {
	var m struct {
		TotalYen int64 `json:"total_yen"`
	}
	err := c.control(ctx, "/deposit/fix", nil, "", &m)
	return m.TotalYen, err
}

func (c *Client) EndDeposit(ctx context.Context, key string) (int64, error) {
	var s struct {
		Confirmed struct {
			TotalYen int64 `json:"total_yen"`
		} `json:"confirmed"`
	}
	err := c.control(ctx, "/deposit/end", map[string]string{"how": "no_change"}, key, &s)
	return s.Confirmed.TotalYen, err
}

func (c *Client) RepayDeposit(ctx context.Context, key string) (cash.Repayment, error) {
	var s struct {
		Confirmed struct {
			TotalYen int64 `json:"total_yen"`
		} `json:"confirmed"`
		Repaid *dispenseBody `json:"repaid"`
	}
	if err := c.control(ctx, "/deposit/end", map[string]string{"how": "repay"}, key, &s); err != nil {
		return cash.Repayment{}, err
	}
	r := cash.Repayment{ReceivedYen: s.Confirmed.TotalYen}
	if s.Repaid != nil {
		d := s.Repaid.result()
		r.Repaid = &d
	}
	return r, nil
}

func (c *Client) Dispense(ctx context.Context, amountYen int64, key string) (cash.DispenseResult, error) {
	return c.dispense(ctx, "/dispense", map[string]any{"amount_yen": amountYen, "exit": "payout"}, key)
}

func (c *Client) BeginSupply(ctx context.Context) error {
	return c.control(ctx, "/supply/begin", nil, "", nil)
}

func (c *Client) SupplyCounts(ctx context.Context, end bool) (cash.Counts, error) {
	var counts cash.Counts
	err := c.control(ctx, "/supply/read", map[string]bool{"clear": end}, "", &counts)
	return counts, err
}

func (c *Client) Collect(ctx context.Context, target cash.CollectTarget, key string) (cash.DispenseResult, error) {
	return c.dispense(ctx, "/collect", map[string]string{"target": string(target)}, key)
}

func (c *Client) OutsideDispense(ctx context.Context, amountYen int64, key string) (cash.DispenseResult, error) {
	return c.dispense(ctx, "/outside/dispense", map[string]int64{"amount_yen": amountYen}, key)
}

func (c *Client) Reset(ctx context.Context) error {
	err := c.control(ctx, "/reset", nil, "", nil)
	var e *Error
	if !errors.As(err, &e) || e.Status != http.StatusConflict {
		return err
	}
	switch {
	case strings.HasSuffix(e.Type, "/session-conflict") && strings.Contains(e.Detail, `"supply"`):
		return fmt.Errorf("%w: %v", cash.ErrSupplyOpen, err)
	case strings.HasSuffix(e.Type, "/session-conflict") && strings.Contains(e.Detail, `"deposit"`):
		return fmt.Errorf("%w: %v", cash.ErrDepositOpen, err)
	case strings.HasSuffix(e.Type, "/impossible"):
		return fmt.Errorf("%w: %v", cash.ErrNothingToReset, err)
	}
	return err
}

func (c *Client) dispense(ctx context.Context, path string, body any, key string) (cash.DispenseResult, error) {
	var r dispenseBody
	if err := c.control(ctx, path, body, key, &r); err != nil {
		return cash.DispenseResult{}, err
	}
	return r.result(), nil
}

type dispenseBody struct {
	Outcome        string           `json:"outcome"`
	Actual         map[string]int64 `json:"actual"`
	ActualTotalYen int64            `json:"actual_total_yen"`
	Discrepancy    bool             `json:"discrepancy"`
}

func (b dispenseBody) result() cash.DispenseResult {
	return cash.DispenseResult{Outcome: b.Outcome, Actual: b.Actual, ActualYen: b.ActualTotalYen, Discrepancy: b.Discrepancy}
}

func (c *Client) control(ctx context.Context, path string, body any, key string, out any) error {
	token, err := c.lease.wait(ctx, 5*time.Second)
	if err != nil {
		return err
	}
	return c.do(ctx, http.MethodPost, path, body, key, out, header{"X-Control-Token", token})
}

type header struct{ name, value string }

func (c *Client) do(ctx context.Context, method, path string, body any, key string, out any, headers ...header) error {
	var r io.Reader
	if method == http.MethodPost {
		b, err := json.Marshal(body)
		if err != nil {
			return err
		}
		if body == nil {
			b = []byte("{}")
		}
		r = bytes.NewReader(b)
	}
	req, err := http.NewRequestWithContext(ctx, method, c.base+path, r)
	if err != nil {
		return err
	}
	if r != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if key != "" {
		req.Header.Set("Idempotency-Key", key)
	}
	for _, h := range headers {
		req.Header.Set(h.name, h.value)
	}
	res, err := c.http.Do(req)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	if res.StatusCode >= 300 {
		var p struct {
			Type   string `json:"type"`
			Detail string `json:"detail"`
		}
		_ = json.NewDecoder(res.Body).Decode(&p)
		return &Error{Status: res.StatusCode, Type: p.Type, Detail: p.Detail}
	}
	if out == nil {
		return nil
	}
	return json.NewDecoder(res.Body).Decode(out)
}

func totalYen(counts map[string]int64) int64 {
	var total int64
	for denom, n := range counts {
		var d int64
		if _, err := fmt.Sscan(denom, &d); err == nil {
			total += d * n
		}
	}
	return total
}
