package httpapi

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/kuraft/s700self/server/internal/cash"
	"github.com/kuraft/s700self/server/internal/exports"
)

type fakeCash struct {
	settle      cash.Settlement
	settleErr   error
	gotTotal    int64
	gotKey      string
	cancelErr   error
	resetErr    error
	changeErr   error
	controlErr  error
	withdrawErr error
}

func (f *fakeCash) Status(context.Context) (cash.Status, error) {
	return cash.Status{Online: true, TotalYen: 5000}, nil
}
func (f *fakeCash) TakeControl(context.Context) error  { return f.controlErr }
func (f *fakeCash) BeginDeposit(context.Context) error { return nil }
func (f *fakeCash) DepositProgress(context.Context) (cash.Progress, error) {
	return cash.Progress{Active: true, Phase: "counting", InsertedYen: 1200}, nil
}
func (f *fakeCash) Settle(_ context.Context, total int64, key string) (cash.Settlement, error) {
	f.gotTotal, f.gotKey = total, key
	return f.settle, f.settleErr
}
func (f *fakeCash) PayChange(_ context.Context, amount int64, key string) (cash.DispenseResult, error) {
	f.gotTotal, f.gotKey = amount, key
	return cash.DispenseResult{Outcome: "ok", ActualYen: amount}, f.changeErr
}

func (f *fakeCash) Commit(_ context.Context, key string) (int64, error) {
	f.gotKey = key
	return 3000, nil
}
func (f *fakeCash) Cancel(_ context.Context, key string) (cash.Cancellation, error) {
	f.gotKey = key
	if f.cancelErr != nil {
		return cash.Cancellation{ReceivedYen: 3000, ReturnedYen: 1000}, f.cancelErr
	}
	return cash.Cancellation{ReceivedYen: 1000, ReturnedYen: 1000}, nil
}
func (f *fakeCash) BeginSupply(context.Context) error { return nil }
func (f *fakeCash) SupplyCounts(context.Context) (cash.Counts, error) {
	return cash.Counts{TotalYen: 2000}, nil
}
func (f *fakeCash) EndSupply(context.Context) (cash.Counts, error) {
	return cash.Counts{TotalYen: 2000}, nil
}
func (f *fakeCash) Collect(_ context.Context, target cash.CollectTarget, key string) (cash.DispenseResult, error) {
	f.gotKey = key
	return cash.DispenseResult{Outcome: "ok", ActualYen: 9000}, nil
}
func (f *fakeCash) Withdraw(_ context.Context, amount int64, key string) (cash.DispenseResult, error) {
	f.gotTotal, f.gotKey = amount, key
	if f.withdrawErr != nil {
		return cash.DispenseResult{}, f.withdrawErr
	}
	return cash.DispenseResult{Outcome: "ok", ActualYen: amount}, nil
}

func (f *fakeCash) Reset(_ context.Context, key string) (cash.ResetResult, error) {
	f.gotKey = key
	if f.resetErr != nil {
		return cash.ResetResult{Kind: cash.ResetDeposit, ReceivedYen: 3000, ReturnedYen: 1000}, f.resetErr
	}
	return cash.ResetResult{Kind: cash.ResetSupply, SuppliedYen: 5000}, nil
}

func cashServer(t *testing.T, c *fakeCash) *httptest.Server {
	t.Helper()
	s := httptest.NewServer(NewHandler("test", fakeIssuer{}, c, &fakePrinters{}, &exports.Store{Dir: t.TempDir()}, slog.New(slog.NewTextHandler(io.Discard, nil))))
	t.Cleanup(s.Close)
	return s
}

func call(t *testing.T, s *httptest.Server, method, path, body string) (int, map[string]any) {
	t.Helper()
	req, _ := http.NewRequest(method, s.URL+path, bytes.NewBufferString(body))
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer res.Body.Close()
	var out map[string]any
	_ = json.NewDecoder(res.Body).Decode(&out)
	return res.StatusCode, out
}

func TestDepositProgress(t *testing.T) {
	s := cashServer(t, &fakeCash{})
	code, body := call(t, s, http.MethodGet, "/v1/cash/deposit", "")
	if code != http.StatusOK || body["inserted_yen"] != float64(1200) {
		t.Fatalf("%d %v", code, body)
	}
}

func TestSettle(t *testing.T) {
	c := &fakeCash{settle: cash.Settlement{ReceivedYen: 1000, ChangeYen: 240}}
	s := cashServer(t, c)
	code, body := call(t, s, http.MethodPost, "/v1/cash/deposit/settle", `{"total_yen":760,"idempotency_key":"k"}`)
	if code != http.StatusOK || body["change_yen"] != float64(240) || c.gotTotal != 760 || c.gotKey != "k" {
		t.Fatalf("%d %v", code, body)
	}
}

func TestSettleInsufficient(t *testing.T) {
	s := cashServer(t, &fakeCash{settleErr: &cash.InsufficientError{ReceivedYen: 500}})
	code, body := call(t, s, http.MethodPost, "/v1/cash/deposit/settle", `{"total_yen":760,"idempotency_key":"k"}`)
	if code != http.StatusConflict || body["error"] != "insufficient" || body["received_yen"] != float64(500) {
		t.Fatalf("%d %v", code, body)
	}
}

func TestSettleFailureReportsStage(t *testing.T) {
	c := &fakeCash{settleErr: &cash.SettleError{Stage: cash.StageEnd, ReceivedYen: 1000, Err: errors.New("jam")}}
	s := cashServer(t, c)
	code, body := call(t, s, http.MethodPost, "/v1/cash/deposit/settle", `{"total_yen":760,"idempotency_key":"k"}`)
	if code != http.StatusBadGateway || body["stage"] != "end" || body["received_yen"] != float64(1000) {
		t.Fatalf("%d %v", code, body)
	}
}

func TestPayChange(t *testing.T) {
	c := &fakeCash{}
	s := cashServer(t, c)
	code, body := call(t, s, http.MethodPost, "/v1/cash/change", `{"amount_yen":240,"idempotency_key":"k"}`)
	if code != http.StatusOK || body["actual_yen"] != float64(240) || c.gotTotal != 240 || c.gotKey != "k" {
		t.Fatalf("%d %v", code, body)
	}
	for _, b := range []string{`{}`, `{"amount_yen":240}`, `{"amount_yen":0,"idempotency_key":"k"}`} {
		if code, _ := call(t, s, http.MethodPost, "/v1/cash/change", b); code != http.StatusBadRequest {
			t.Fatalf("%s: %d", b, code)
		}
	}
}

func TestPayChangeFailure(t *testing.T) {
	s := cashServer(t, &fakeCash{changeErr: errors.New("jam")})
	code, body := call(t, s, http.MethodPost, "/v1/cash/change", `{"amount_yen":240,"idempotency_key":"k"}`)
	if code != http.StatusBadGateway || body["error"] != "cash_machine_unavailable" {
		t.Fatalf("%d %v", code, body)
	}
}

func TestSettleRejectsBadRequest(t *testing.T) {
	s := cashServer(t, &fakeCash{})
	for _, b := range []string{`{}`, `{"total_yen":760}`, `{"total_yen":0,"idempotency_key":"k"}`, `x`} {
		if code, _ := call(t, s, http.MethodPost, "/v1/cash/deposit/settle", b); code != http.StatusBadRequest {
			t.Fatalf("%s: %d", b, code)
		}
	}
}

func TestCommitDeposit(t *testing.T) {
	c := &fakeCash{}
	code, body := call(t, cashServer(t, c), http.MethodPost, "/v1/cash/deposit/commit", `{"idempotency_key":"k1"}`)
	if code != http.StatusOK || body["received_yen"] != float64(3000) || c.gotKey != "k1" {
		t.Fatalf("code %d body %v key %q", code, body, c.gotKey)
	}
}

func TestCancelDeposit(t *testing.T) {
	c := &fakeCash{}
	code, body := call(t, cashServer(t, c), http.MethodPost, "/v1/cash/deposit/cancel", `{"idempotency_key":"k1"}`)
	if code != http.StatusOK || body["returned_yen"] != float64(1000) || c.gotKey != "k1" {
		t.Fatalf("code %d body %v key %q", code, body, c.gotKey)
	}
}

func TestCancelDepositFailureReportsStage(t *testing.T) {
	c := &fakeCash{cancelErr: &cash.SettleError{Stage: cash.StageDispense, ReceivedYen: 3000, Err: errors.New("jam")}}
	code, body := call(t, cashServer(t, c), http.MethodPost, "/v1/cash/deposit/cancel", `{"idempotency_key":"k1"}`)
	if code != http.StatusBadGateway || body["stage"] != "dispense" || body["received_yen"] != float64(3000) || body["returned_yen"] != float64(1000) {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestCollectValidatesTarget(t *testing.T) {
	s := cashServer(t, &fakeCash{})
	if code, _ := call(t, s, http.MethodPost, "/v1/cash/collect", `{"target":"x","idempotency_key":"k"}`); code != http.StatusBadRequest {
		t.Fatalf("code %d", code)
	}
	code, body := call(t, s, http.MethodPost, "/v1/cash/collect", `{"target":"remainder","idempotency_key":"k"}`)
	if code != http.StatusOK || body["actual_yen"] != float64(9000) {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestWithdraw(t *testing.T) {
	c := &fakeCash{}
	code, body := call(t, cashServer(t, c), http.MethodPost, "/v1/cash/withdraw", `{"amount_yen":5000,"idempotency_key":"w"}`)
	if code != http.StatusOK || body["actual_yen"] != float64(5000) || c.gotTotal != 5000 {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestWithdrawTellsRefusedFromUnknown(t *testing.T) {
	for err, want := range map[error]int{
		fmt.Errorf("%w: busy", cash.ErrRefused): http.StatusConflict,
		errors.New("timeout"):                   http.StatusBadGateway,
	} {
		code, _ := call(t, cashServer(t, &fakeCash{withdrawErr: err}), http.MethodPost, "/v1/cash/withdraw", `{"amount_yen":5000,"idempotency_key":"w"}`)
		if code != want {
			t.Fatalf("%v: code %d, want %d", err, code, want)
		}
	}
}

func TestReceiptWithoutPrinter(t *testing.T) {
	code, body := call(t, cashServer(t, &fakeCash{}), http.MethodPost, "/v1/receipts", `{}`)
	if code != http.StatusServiceUnavailable || body["error"] != "printer_not_configured" {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestExportRoundTrip(t *testing.T) {
	s := cashServer(t, &fakeCash{})
	if code, _ := call(t, s, http.MethodGet, "/v1/exports/products/latest", ""); code != http.StatusNotFound {
		t.Fatalf("code %d", code)
	}
	if code, _ := call(t, s, http.MethodPut, "/v1/exports/products", `not json`); code != http.StatusBadRequest {
		t.Fatalf("code %d", code)
	}
	if code, _ := call(t, s, http.MethodPut, "/v1/exports/products", `{"products":[]}`); code != http.StatusOK {
		t.Fatalf("code %d", code)
	}
	code, body := call(t, s, http.MethodGet, "/v1/exports/products/latest", "")
	if code != http.StatusOK || body["products"] == nil {
		t.Fatalf("code %d body %v", code, body)
	}
	if code, _ := call(t, s, http.MethodPut, "/v1/exports/secrets", `{}`); code != http.StatusNotFound {
		t.Fatalf("code %d", code)
	}
}

func TestResetCash(t *testing.T) {
	c := &fakeCash{}
	code, body := call(t, cashServer(t, c), http.MethodPost, "/v1/cash/reset", `{"idempotency_key":"k1"}`)
	if code != http.StatusOK || body["kind"] != "supply" || body["supplied_yen"] != float64(5000) || c.gotKey != "k1" {
		t.Fatalf("code %d body %v key %q", code, body, c.gotKey)
	}
}

func TestResetCashFailures(t *testing.T) {
	c := &fakeCash{resetErr: &cash.SettleError{Stage: cash.StageDispense, ReceivedYen: 3000, Err: errors.New("jam")}}
	code, body := call(t, cashServer(t, c), http.MethodPost, "/v1/cash/reset", `{"idempotency_key":"k1"}`)
	if code != http.StatusBadGateway || body["error"] != "reset_failed" || body["received_yen"] != float64(3000) || body["returned_yen"] != float64(1000) {
		t.Fatalf("code %d body %v", code, body)
	}
	c = &fakeCash{resetErr: fmt.Errorf("x: %w", cash.ErrDepositOpen)}
	code, body = call(t, cashServer(t, c), http.MethodPost, "/v1/cash/reset", `{"idempotency_key":"k1"}`)
	if code != http.StatusConflict || body["error"] != "deposit_session_stuck" {
		t.Fatalf("code %d body %v", code, body)
	}
}

func TestTakeControl(t *testing.T) {
	code, body := call(t, cashServer(t, &fakeCash{}), http.MethodPost, "/v1/cash/control", "{}")
	if code != http.StatusOK || body["control"] != true {
		t.Fatalf("%d %v", code, body)
	}
	code, body = call(t, cashServer(t, &fakeCash{controlErr: errors.New("down")}), http.MethodPost, "/v1/cash/control", "{}")
	if code != http.StatusBadGateway || body["error"] != "cash_machine_unavailable" {
		t.Fatalf("%d %v", code, body)
	}
}
