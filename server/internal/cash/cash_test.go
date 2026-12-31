package cash

import (
	"context"
	"errors"
	"strings"
	"testing"
	"time"
)

type fakeMachine struct {
	calls       []string
	phases      []string
	inserted    int64
	fixed       int64
	ended       int64
	endErr      error
	dispenseErr error
	repaid      *DispenseResult
	inactive    bool
	fault       string
	rejecting   bool
	resetErr    error
	keys        []string
	beginErr    error
}

func (f *fakeMachine) Status(context.Context) (Status, error) { return Status{}, nil }
func (f *fakeMachine) BeginDeposit(context.Context) error {
	f.calls = append(f.calls, "begin")
	return f.beginErr
}
func (f *fakeMachine) DepositProgress(context.Context) (Progress, error) {
	if len(f.phases) == 0 {
		return Progress{Active: !f.inactive, Phase: "stopped", InsertedYen: f.inserted}, nil
	}
	p := f.phases[0]
	f.phases = f.phases[1:]
	return Progress{Active: true, Phase: p, InsertedYen: f.inserted, Fault: f.fault, Rejecting: f.rejecting}, nil
}
func (f *fakeMachine) PauseDeposit(context.Context) error {
	f.calls = append(f.calls, "pause")
	return nil
}
func (f *fakeMachine) RestartDeposit(context.Context) error {
	f.calls = append(f.calls, "restart")
	return nil
}
func (f *fakeMachine) FixDeposit(context.Context) (int64, error) {
	f.calls = append(f.calls, "fix")
	return f.fixed, nil
}
func (f *fakeMachine) EndDeposit(_ context.Context, key string) (int64, error) {
	f.calls = append(f.calls, "end")
	f.keys = append(f.keys, key)
	return f.ended, f.endErr
}
func (f *fakeMachine) RepayDeposit(_ context.Context, key string) (Repayment, error) {
	f.calls = append(f.calls, "repay")
	f.keys = append(f.keys, key)
	return Repayment{ReceivedYen: f.ended, Repaid: f.repaid}, f.endErr
}
func (f *fakeMachine) Dispense(_ context.Context, amount int64, key string) (DispenseResult, error) {
	f.calls = append(f.calls, "dispense")
	f.keys = append(f.keys, key)
	return DispenseResult{Outcome: "ok", ActualYen: amount}, f.dispenseErr
}

func (f *fakeMachine) BeginSupply(context.Context) error {
	f.calls = append(f.calls, "supply")
	return nil
}
func (f *fakeMachine) SupplyCounts(_ context.Context, end bool) (Counts, error) {
	if end {
		f.calls = append(f.calls, "supply_end")
	}
	return Counts{TotalYen: 3000}, nil
}
func (f *fakeMachine) Collect(_ context.Context, target CollectTarget, key string) (DispenseResult, error) {
	f.calls = append(f.calls, "collect:"+string(target))
	f.keys = append(f.keys, key)
	return DispenseResult{Outcome: "ok", ActualYen: 10000}, nil
}
func (f *fakeMachine) OutsideDispense(_ context.Context, amount int64, key string) (DispenseResult, error) {
	f.calls = append(f.calls, "outside_dispense")
	f.keys = append(f.keys, key)
	return DispenseResult{Outcome: "ok", ActualYen: amount}, nil
}

func (f *fakeMachine) TakeControl(context.Context) error { return nil }

func (f *fakeMachine) Reset(context.Context) error {
	f.calls = append(f.calls, "reset")
	return f.resetErr
}

func newService(m Machine) *Service {
	s := NewService(m)
	s.pollEvery = time.Millisecond
	s.stopTimeout = 50 * time.Millisecond
	return s
}

func TestSettleLeavesChangeUnpaid(t *testing.T) {
	m := &fakeMachine{phases: []string{"counting", "stop_requested", "stopped"}, inserted: 1000, fixed: 1000, ended: 1000}
	got, err := newService(m).Settle(context.Background(), 760, "k")
	if err != nil {
		t.Fatal(err)
	}
	if got.ReceivedYen != 1000 || got.ChangeYen != 240 {
		t.Fatalf("got %+v", got)
	}
	if want := "pause,fix,end"; strings.Join(m.calls, ",") != want {
		t.Fatalf("calls %v, want %s", m.calls, want)
	}
	if len(m.keys) != 1 || m.keys[0] != "k:end" {
		t.Fatalf("keys %v", m.keys)
	}
}

func TestSettleRetryReturnsTheSameSettlement(t *testing.T) {
	m := &fakeMachine{inserted: 1000, fixed: 1000, ended: 1000}
	s := newService(m)
	first, err := s.Settle(context.Background(), 760, "k")
	if err != nil {
		t.Fatal(err)
	}
	m.inactive, m.inserted = true, 0
	again, err := s.Settle(context.Background(), 760, "k")
	if err != nil || again != first {
		t.Fatalf("got %+v %v, want %+v", again, err, first)
	}
	if len(m.keys) != 1 {
		t.Fatalf("keys %v", m.keys)
	}
}

func TestPayChangeDispenses(t *testing.T) {
	m := &fakeMachine{}
	got, err := newService(m).PayChange(context.Background(), 240, "k")
	if err != nil || got.ActualYen != 240 {
		t.Fatalf("got %+v %v", got, err)
	}
	if len(m.keys) != 1 || m.keys[0] != "k:dispense" {
		t.Fatalf("keys %v", m.keys)
	}
}

func TestPayChangeOutlivesTheRequest(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	m := &ctxMachine{}
	if _, err := newService(m).PayChange(ctx, 240, "k"); err != nil || m.dispenseCtxErr != nil {
		t.Fatalf("err %v, dispense ctx %v", err, m.dispenseCtxErr)
	}
}

type ctxMachine struct {
	fakeMachine
	dispenseCtxErr error
}

func (m *ctxMachine) Dispense(ctx context.Context, amount int64, key string) (DispenseResult, error) {
	m.dispenseCtxErr = ctx.Err()
	return m.fakeMachine.Dispense(ctx, amount, key)
}

func TestSettleInsufficientRestartsDeposit(t *testing.T) {
	m := &fakeMachine{inserted: 500}
	_, err := newService(m).Settle(context.Background(), 760, "k")
	var insufficient *InsufficientError
	if !errors.As(err, &insufficient) || insufficient.ReceivedYen != 500 {
		t.Fatalf("err %v", err)
	}
	if len(m.calls) != 1 || m.calls[0] != "restart" {
		t.Fatalf("calls %v", m.calls)
	}
}

func TestSettleShortAfterFixStops(t *testing.T) {
	m := &fakeMachine{inserted: 1000, fixed: 500}
	_, err := newService(m).Settle(context.Background(), 760, "k")
	var se *SettleError
	if !errors.As(err, &se) || se.Stage != StageFix || !errors.Is(err, ErrShortAfterFix) {
		t.Fatalf("err %v", err)
	}
}

func TestSettleReportsStage(t *testing.T) {
	m := &fakeMachine{inserted: 1000, fixed: 1000, endErr: errors.New("jam")}
	_, err := newService(m).Settle(context.Background(), 760, "k")
	var se *SettleError
	if !errors.As(err, &se) || se.Stage != StageEnd || se.ReceivedYen != 1000 {
		t.Fatalf("err %v", err)
	}
}

type stuckMachine struct{ fakeMachine }

func (stuckMachine) DepositProgress(context.Context) (Progress, error) {
	return Progress{Active: true, Phase: "stop_requested"}, nil
}

func TestSettleStopTimeout(t *testing.T) {
	_, err := newService(&stuckMachine{}).Settle(context.Background(), 760, "k")
	if !errors.Is(err, ErrStopTimeout) {
		t.Fatalf("err %v", err)
	}
}

func TestSettleSkipsPauseWhenAlreadyStopped(t *testing.T) {
	m := &fakeMachine{inserted: 760, fixed: 760, ended: 760}
	if _, err := newService(m).Settle(context.Background(), 760, "k"); err != nil {
		t.Fatal(err)
	}
	if m.calls[0] != "fix" {
		t.Fatalf("calls %v", m.calls)
	}
}

func TestSettlePausesWhileCounting(t *testing.T) {
	m := &fakeMachine{phases: []string{"counting", "stopped"}, inserted: 760, fixed: 760, ended: 760}
	if _, err := newService(m).Settle(context.Background(), 760, "k"); err != nil {
		t.Fatal(err)
	}
	if m.calls[0] != "pause" {
		t.Fatalf("calls %v", m.calls)
	}
}

func TestCommitEndsWithoutDispense(t *testing.T) {
	m := &fakeMachine{phases: []string{"counting"}, inserted: 5000, fixed: 5000, ended: 5000}
	got, err := newService(m).Commit(context.Background(), "k")
	if err != nil || got != 5000 {
		t.Fatalf("got %d, %v", got, err)
	}
	if want := "pause,fix,end"; strings.Join(m.calls, ",") != want {
		t.Fatalf("calls %v, want %s", m.calls, want)
	}
}

func TestCollectRejectsUnknownTarget(t *testing.T) {
	m := &fakeMachine{}
	if _, err := newService(m).Collect(context.Background(), "bogus", "k"); err == nil {
		t.Fatal("want error")
	}
	if len(m.calls) != 0 {
		t.Fatalf("calls %v", m.calls)
	}
}

func TestCancelRepaysDeposit(t *testing.T) {
	m := &fakeMachine{phases: []string{"counting", "counting", "stopped"}, inserted: 1500, fixed: 1500, ended: 1500,
		repaid: &DispenseResult{Outcome: "ok", ActualYen: 1500}}
	got, err := newService(m).Cancel(context.Background(), "k")
	if err != nil || got.ReceivedYen != 1500 || got.ReturnedYen != 1500 {
		t.Fatalf("got %+v %v", got, err)
	}
	if want := "pause,fix,repay"; strings.Join(m.calls, ",") != want {
		t.Fatalf("calls %v, want %s", m.calls, want)
	}
}

func TestCancelPaysOutWhatRepayLeaves(t *testing.T) {
	m := &fakeMachine{inserted: 3000, fixed: 3000, ended: 3000, repaid: &DispenseResult{Outcome: "ok", ActualYen: 1000}}
	got, err := newService(m).Cancel(context.Background(), "k")
	if err != nil || got.ReturnedYen != 3000 || len(got.Dispenses) != 2 {
		t.Fatalf("got %+v %v", got, err)
	}
	if want := "k:repay,k:dispense"; strings.Join(m.keys, ",") != want {
		t.Fatalf("keys %v", m.keys)
	}
}

func TestCancelWithoutDeposit(t *testing.T) {
	m := &fakeMachine{inactive: true}
	got, err := newService(m).Cancel(context.Background(), "k")
	if err != nil || got.ReceivedYen != 0 || len(m.calls) != 0 {
		t.Fatalf("got %+v %v calls %v", got, err, m.calls)
	}
}

func TestCancelReportsStage(t *testing.T) {
	m := &fakeMachine{inserted: 1000, fixed: 1000, endErr: errors.New("jam")}
	_, err := newService(m).Cancel(context.Background(), "k")
	var se *SettleError
	if !errors.As(err, &se) || se.Stage != StageEnd || se.ReceivedYen != 1000 {
		t.Fatalf("err %v", err)
	}
}

func TestCancelRetryWithSameKeyReplaysResult(t *testing.T) {
	m := &fakeMachine{inserted: 1500, fixed: 1500, ended: 1500, repaid: &DispenseResult{Outcome: "ok", ActualYen: 1500}}
	svc := newService(m)
	first, err := svc.Cancel(context.Background(), "k")
	if err != nil {
		t.Fatal(err)
	}
	m.inactive = true
	again, err := svc.Cancel(context.Background(), "k")
	if err != nil || again.ReceivedYen != first.ReceivedYen || again.ReturnedYen != first.ReturnedYen {
		t.Fatalf("retry %+v %v, first %+v", again, err, first)
	}
}

func TestResetRepaysOpenDeposit(t *testing.T) {
	m := &fakeMachine{phases: []string{"counting", "counting", "counting", "stopped"}, fault: "rejecting", inserted: 1500, fixed: 1500, ended: 1500,
		repaid: &DispenseResult{Outcome: "ok", ActualYen: 1500}}
	got, err := newService(m).Reset(context.Background(), "k")
	if err != nil || got.Kind != ResetDeposit || got.ReceivedYen != 1500 || got.ReturnedYen != 1500 {
		t.Fatalf("got %+v %v", got, err)
	}
	if want := "pause,fix,repay"; strings.Join(m.calls, ",") != want {
		t.Fatalf("calls %v, want %s", m.calls, want)
	}
}

func TestResetReportsFaultThatStaysUntilTimeout(t *testing.T) {
	phases := make([]string, 200)
	for i := range phases {
		phases[i] = "counting"
	}
	m := &fakeMachine{phases: phases, fault: "rejecting"}
	_, err := newService(m).Reset(context.Background(), "k")
	var se *SettleError
	if !errors.As(err, &se) || se.Stage != StagePause || !errors.Is(err, ErrDepositFault) {
		t.Fatalf("err %v", err)
	}
}

func TestResetIdleMachine(t *testing.T) {
	for resetErr, want := range map[error]ResetKind{nil: ResetMachine, ErrNothingToReset: ResetIdle} {
		m := &fakeMachine{inactive: true, resetErr: resetErr}
		got, err := newService(m).Reset(context.Background(), "k")
		if err != nil || got.Kind != want || strings.Join(m.calls, ",") != "reset" {
			t.Fatalf("got %+v %v calls %v", got, err, m.calls)
		}
	}
}

func TestResetEndsOpenSupply(t *testing.T) {
	m := &fakeMachine{inactive: true, resetErr: ErrSupplyOpen}
	got, err := newService(m).Reset(context.Background(), "k")
	if err != nil || got.Kind != ResetSupply || got.SuppliedYen != 3000 || strings.Join(m.calls, ",") != "reset,supply_end" {
		t.Fatalf("got %+v %v calls %v", got, err, m.calls)
	}
}

func TestResetStuckDepositSession(t *testing.T) {
	m := &fakeMachine{inactive: true, resetErr: ErrDepositOpen}
	if _, err := newService(m).Reset(context.Background(), "k"); !errors.Is(err, ErrDepositOpen) {
		t.Fatalf("err %v", err)
	}
}

func TestResetRetryReplaysRepayment(t *testing.T) {
	m := &fakeMachine{inserted: 1500, fixed: 1500, ended: 1500, repaid: &DispenseResult{Outcome: "ok", ActualYen: 1500}}
	svc := newService(m)
	if _, err := svc.Reset(context.Background(), "k"); err != nil {
		t.Fatal(err)
	}
	m.inactive = true
	again, err := svc.Reset(context.Background(), "k")
	if err != nil || again.Kind != ResetDeposit || again.ReturnedYen != 1500 {
		t.Fatalf("retry %+v %v", again, err)
	}
}

func TestBeginDepositTakesOverAnEmptyOpenDeposit(t *testing.T) {
	m := &fakeMachine{beginErr: ErrDepositOpen, phases: []string{"counting"}}
	if err := NewService(m).BeginDeposit(context.Background()); err != nil {
		t.Fatal(err)
	}
}

func TestBeginDepositKeepsTheErrorWhenMoneyIsInside(t *testing.T) {
	m := &fakeMachine{beginErr: ErrDepositOpen, phases: []string{"counting"}, inserted: 1000}
	if err := NewService(m).BeginDeposit(context.Background()); err == nil {
		t.Fatal("expected error")
	}
}

func TestBeginDepositKeepsTheErrorWhenStopped(t *testing.T) {
	m := &fakeMachine{beginErr: ErrDepositOpen}
	if err := NewService(m).BeginDeposit(context.Background()); err == nil {
		t.Fatal("expected error")
	}
}

func TestBeginDepositKeepsOtherErrors(t *testing.T) {
	m := &fakeMachine{beginErr: errors.New("control lease is not held"), phases: []string{"counting"}}
	if err := NewService(m).BeginDeposit(context.Background()); err == nil {
		t.Fatal("expected error")
	}
}

func TestBeginDepositKeepsTheErrorWhenFaulted(t *testing.T) {
	m := &fakeMachine{beginErr: ErrDepositOpen, phases: []string{"counting"}, fault: "jam"}
	if err := NewService(m).BeginDeposit(context.Background()); err == nil {
		t.Fatal("expected error")
	}
}

func TestSettleWaitsForRejectedMoneyToBeTaken(t *testing.T) {
	m := &fakeMachine{phases: []string{"counting", "stop_requested", "stop_requested"}, rejecting: true, inserted: 1000, fixed: 1000, ended: 1000}
	got, err := newService(m).Settle(context.Background(), 800, "k")
	if err != nil || got.ChangeYen != 200 {
		t.Fatalf("got %+v %v", got, err)
	}
}

func TestSettleGivesUpWhenRejectedMoneyStays(t *testing.T) {
	phases := make([]string, 200)
	for i := range phases {
		phases[i] = "stop_requested"
	}
	m := &fakeMachine{phases: phases, rejecting: true, inserted: 1000}
	_, err := newService(m).Settle(context.Background(), 800, "k")
	if !errors.Is(err, ErrDepositFault) {
		t.Fatalf("err %v", err)
	}
}
