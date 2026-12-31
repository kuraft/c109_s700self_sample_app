package cash

import (
	"context"
	"errors"
	"fmt"
	"sync"
	"time"
)

type Status struct {
	Online      bool             `json:"online"`
	Counts      map[string]int64 `json:"counts"`
	TotalYen    int64            `json:"total_yen"`
	Discrepancy bool             `json:"discrepancy"`
	ControlLost bool             `json:"control_lost"`
}

type Progress struct {
	Active      bool             `json:"active"`
	Phase       string           `json:"phase"`
	Counts      map[string]int64 `json:"counts"`
	InsertedYen int64            `json:"inserted_yen"`
	Fault       string           `json:"fault,omitempty"`
	// Rejecting means notes or coins wait at the return slot; it is not a fault.
	Rejecting bool `json:"rejecting,omitempty"`
}

type DispenseResult struct {
	Outcome     string           `json:"outcome"`
	Actual      map[string]int64 `json:"actual"`
	ActualYen   int64            `json:"actual_yen"`
	Discrepancy bool             `json:"discrepancy"`
}

type Counts struct {
	Counts   map[string]int64 `json:"counts"`
	TotalYen int64            `json:"total_yen"`
}

type Machine interface {
	Status(ctx context.Context) (Status, error)
	BeginDeposit(ctx context.Context) error
	DepositProgress(ctx context.Context) (Progress, error)
	PauseDeposit(ctx context.Context) error
	RestartDeposit(ctx context.Context) error
	FixDeposit(ctx context.Context) (int64, error)
	EndDeposit(ctx context.Context, idempotencyKey string) (int64, error)
	RepayDeposit(ctx context.Context, idempotencyKey string) (Repayment, error)
	Dispense(ctx context.Context, amountYen int64, idempotencyKey string) (DispenseResult, error)
	BeginSupply(ctx context.Context) error
	SupplyCounts(ctx context.Context, end bool) (Counts, error)
	Collect(ctx context.Context, target CollectTarget, idempotencyKey string) (DispenseResult, error)
	OutsideDispense(ctx context.Context, amountYen int64, idempotencyKey string) (DispenseResult, error)
	Reset(ctx context.Context) error
	TakeControl(ctx context.Context) error
}

type CollectTarget string

const (
	CollectAll       CollectTarget = "all"
	CollectRemainder CollectTarget = "remainder"
)

func (t CollectTarget) Valid() bool { return t == CollectAll || t == CollectRemainder }

type Settlement struct {
	ReceivedYen int64 `json:"received_yen"`
	ChangeYen   int64 `json:"change_yen"`
}

type Repayment struct {
	ReceivedYen int64
	Repaid      *DispenseResult
}

type Cancellation struct {
	ReceivedYen int64            `json:"received_yen"`
	ReturnedYen int64            `json:"returned_yen"`
	Dispenses   []DispenseResult `json:"dispenses,omitempty"`
}

type Stage string

const (
	StagePause    Stage = "pause"
	StageFix      Stage = "fix"
	StageEnd      Stage = "end"
	StageDispense Stage = "dispense"
)

type SettleError struct {
	Stage       Stage
	ReceivedYen int64
	Err         error
}

func (e *SettleError) Error() string { return fmt.Sprintf("settle %s: %v", e.Stage, e.Err) }
func (e *SettleError) Unwrap() error { return e.Err }

type InsufficientError struct {
	ReceivedYen int64
}

func (e *InsufficientError) Error() string {
	return fmt.Sprintf("received %d yen is less than total", e.ReceivedYen)
}

type ResetKind string

const (
	ResetDeposit ResetKind = "deposit"
	ResetSupply  ResetKind = "supply"
	ResetMachine ResetKind = "machine"
	ResetIdle    ResetKind = "idle"
)

type ResetResult struct {
	Kind        ResetKind `json:"kind"`
	ReceivedYen int64     `json:"received_yen"`
	ReturnedYen int64     `json:"returned_yen"`
	SuppliedYen int64     `json:"supplied_yen"`
}

var (
	// ErrSupplyOpen and ErrDepositOpen mean the machine refused a reset because that session is still open.
	ErrSupplyOpen  = errors.New("supply session is open")
	ErrDepositOpen = errors.New("deposit session is open")
	// ErrNothingToReset means the machine refused the reset command because there was nothing to reset.
	ErrNothingToReset = errors.New("nothing to reset")
	ErrStopTimeout    = errors.New("deposit did not stop in time")
	ErrShortAfterFix  = errors.New("fixed amount is less than total")
	ErrShortAfterEnd  = errors.New("confirmed amount is less than total")
	ErrDepositFault   = errors.New("deposit fault while stopping")
	// ErrRefused means the cash machine service answered the request under its key without the machine acting on it.
	ErrRefused = errors.New("cash machine refused the request")
)

type Service struct {
	mu          sync.Mutex
	machine     Machine
	pollEvery   time.Duration
	stopTimeout time.Duration

	// A retried cancel must not find the deposit ended and report nothing returned.
	cancelKey    string
	cancelResult Cancellation
	cancelErr    error

	// A retried settle must not find the deposit ended and fail: the change is paid only after it succeeds.
	settleKey    string
	settleResult Settlement
}

func NewService(m Machine) *Service {
	return &Service{machine: m, pollEvery: 200 * time.Millisecond, stopTimeout: 30 * time.Second}
}

func (s *Service) Status(ctx context.Context) (Status, error) { return s.machine.Status(ctx) }

func (s *Service) TakeControl(ctx context.Context) error { return s.machine.TakeControl(ctx) }

// BeginDeposit starts a deposit. If the machine refuses because a deposit is already
// counting with nothing inserted (one the app lost, for example when it was restarted in the
// middle of a cash payment), that deposit is taken over instead of blocking every later payment.
// Any other failure (no control lease, network error, ...) is returned as is.
func (s *Service) BeginDeposit(ctx context.Context) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	err := s.machine.BeginDeposit(ctx)
	if err == nil || !errors.Is(err, ErrDepositOpen) {
		return err
	}
	p, perr := s.machine.DepositProgress(ctx)
	if perr == nil && p.Active && p.Phase == "counting" && p.InsertedYen == 0 && p.Fault == "" && !p.Rejecting {
		return nil
	}
	return err
}

func (s *Service) DepositProgress(ctx context.Context) (Progress, error) {
	return s.machine.DepositProgress(ctx)
}

// Settle ends the deposit without paying the change: PayChange returns only once the
// customer has taken it, and the caller must not have to wait for that.
func (s *Service) Settle(ctx context.Context, totalYen int64, key string) (Settlement, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if key == s.settleKey {
		return s.settleResult, nil
	}
	result, err := s.settle(ctx, totalYen, key)
	if err == nil {
		s.settleKey, s.settleResult = key, result
	}
	return result, err
}

func (s *Service) PayChange(ctx context.Context, amountYen int64, key string) (DispenseResult, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.machine.Dispense(context.WithoutCancel(ctx), amountYen, key+":dispense")
}

func (s *Service) Commit(ctx context.Context, key string) (int64, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	r, err := s.settle(ctx, 0, key)
	return r.ReceivedYen, err
}

// Cancel stops the deposit and gives back what was inserted. Whatever the repayment did not
// cover is paid out separately.
func (s *Service) Cancel(ctx context.Context, key string) (Cancellation, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.cancelOnce(ctx, key, false)
}

func (s *Service) cancelOnce(ctx context.Context, key string, waitOutFault bool) (Cancellation, error) {
	if key == s.cancelKey {
		return s.cancelResult, s.cancelErr
	}
	result, err := s.cancel(ctx, key, waitOutFault)
	var se *SettleError
	if err == nil || (errors.As(err, &se) && (se.Stage == StageEnd || se.Stage == StageDispense)) {
		s.cancelKey, s.cancelResult, s.cancelErr = key, result, err
	}
	return result, err
}

func (s *Service) cancel(ctx context.Context, key string, waitOutFault bool) (Cancellation, error) {
	p, err := s.machine.DepositProgress(ctx)
	if err != nil {
		return Cancellation{}, &SettleError{Stage: StagePause, Err: err}
	}
	if !p.Active {
		return Cancellation{}, nil
	}
	if err := s.pause(ctx); err != nil {
		return Cancellation{}, &SettleError{Stage: StagePause, Err: err}
	}
	stopped, err := s.waitStopped(ctx, waitOutFault)
	if err != nil {
		return Cancellation{}, &SettleError{Stage: StagePause, Err: err}
	}
	ctx = context.WithoutCancel(ctx)
	fixed, err := s.machine.FixDeposit(ctx)
	if err != nil {
		return Cancellation{}, &SettleError{Stage: StageFix, ReceivedYen: stopped.InsertedYen, Err: err}
	}
	r, err := s.machine.RepayDeposit(ctx, key+":repay")
	if err != nil {
		return Cancellation{}, &SettleError{Stage: StageEnd, ReceivedYen: fixed, Err: err}
	}
	result := Cancellation{ReceivedYen: r.ReceivedYen}
	if r.Repaid != nil {
		result.ReturnedYen = r.Repaid.ActualYen
		result.Dispenses = append(result.Dispenses, *r.Repaid)
	}
	short := result.ReceivedYen - result.ReturnedYen
	if short <= 0 || (r.Repaid != nil && r.Repaid.Discrepancy) {
		return result, nil
	}
	d, err := s.machine.Dispense(ctx, short, key+":dispense")
	if err != nil {
		return result, &SettleError{Stage: StageDispense, ReceivedYen: result.ReceivedYen, Err: err}
	}
	result.ReturnedYen += d.ActualYen
	result.Dispenses = append(result.Dispenses, d)
	return result, nil
}

// Reset brings the machine back to idle: an open deposit is repaid, an open supply is
// confirmed (the notes stay in the machine), and otherwise the machine gets a reset command.
func (s *Service) Reset(ctx context.Context, key string) (ResetResult, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if key != s.cancelKey {
		p, err := s.machine.DepositProgress(ctx)
		if err != nil {
			return ResetResult{}, err
		}
		if !p.Active {
			return s.resetIdle(ctx)
		}
	}
	// A fault while counting does not block stopping, so wait for the staff to clear it.
	c, err := s.cancelOnce(ctx, key, true)
	return ResetResult{Kind: ResetDeposit, ReceivedYen: c.ReceivedYen, ReturnedYen: c.ReturnedYen}, err
}

func (s *Service) resetIdle(ctx context.Context) (ResetResult, error) {
	ctx = context.WithoutCancel(ctx)
	err := s.machine.Reset(ctx)
	switch {
	case err == nil:
		return ResetResult{Kind: ResetMachine}, nil
	case errors.Is(err, ErrNothingToReset):
		return ResetResult{Kind: ResetIdle}, nil
	case errors.Is(err, ErrSupplyOpen):
		c, err := s.machine.SupplyCounts(ctx, true)
		return ResetResult{Kind: ResetSupply, SuppliedYen: c.TotalYen}, err
	}
	return ResetResult{}, err
}

func (s *Service) BeginSupply(ctx context.Context) error { return s.machine.BeginSupply(ctx) }

func (s *Service) SupplyCounts(ctx context.Context) (Counts, error) {
	return s.machine.SupplyCounts(ctx, false)
}

func (s *Service) EndSupply(ctx context.Context) (Counts, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.machine.SupplyCounts(context.WithoutCancel(ctx), true)
}

func (s *Service) Collect(ctx context.Context, target CollectTarget, key string) (DispenseResult, error) {
	if !target.Valid() {
		return DispenseResult{}, fmt.Errorf("unknown collect target %q", target)
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.machine.Collect(context.WithoutCancel(ctx), target, key)
}

func (s *Service) Withdraw(ctx context.Context, amountYen int64, key string) (DispenseResult, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.machine.OutsideDispense(context.WithoutCancel(ctx), amountYen, key)
}

func (s *Service) settle(ctx context.Context, totalYen int64, key string) (Settlement, error) {
	if err := s.pause(ctx); err != nil {
		return Settlement{}, &SettleError{Stage: StagePause, Err: err}
	}
	stopped, err := s.waitStopped(ctx, false)
	if err != nil {
		return Settlement{}, &SettleError{Stage: StagePause, Err: err}
	}
	if stopped.InsertedYen < totalYen {
		if err := s.machine.RestartDeposit(ctx); err != nil {
			return Settlement{}, &SettleError{Stage: StagePause, ReceivedYen: stopped.InsertedYen, Err: err}
		}
		return Settlement{}, &InsufficientError{ReceivedYen: stopped.InsertedYen}
	}
	ctx = context.WithoutCancel(ctx)
	fixed, err := s.machine.FixDeposit(ctx)
	if err != nil {
		return Settlement{}, &SettleError{Stage: StageFix, ReceivedYen: stopped.InsertedYen, Err: err}
	}
	if fixed < totalYen {
		return Settlement{}, &SettleError{Stage: StageFix, ReceivedYen: fixed, Err: ErrShortAfterFix}
	}
	received, err := s.machine.EndDeposit(ctx, key+":end")
	if err != nil {
		return Settlement{}, &SettleError{Stage: StageEnd, ReceivedYen: fixed, Err: err}
	}
	if received < totalYen {
		return Settlement{}, &SettleError{Stage: StageEnd, ReceivedYen: received, Err: ErrShortAfterEnd}
	}
	return Settlement{ReceivedYen: received, ChangeYen: received - totalYen}, nil
}

func (s *Service) pause(ctx context.Context) error {
	p, err := s.machine.DepositProgress(ctx)
	if err != nil {
		return err
	}
	switch p.Phase {
	case "stop_requested", "stop_accepting", "stopped":
		return nil
	}
	return s.machine.PauseDeposit(ctx)
}

func (s *Service) waitStopped(ctx context.Context, waitOutFault bool) (Progress, error) {
	deadline := time.NewTimer(s.stopTimeout)
	defer deadline.Stop()
	tick := time.NewTicker(s.pollEvery)
	defer tick.Stop()
	for {
		p, err := s.machine.DepositProgress(ctx)
		if err != nil {
			return Progress{}, err
		}
		if p.Phase == "stopped" {
			return p, nil
		}
		if p.Fault != "" && !waitOutFault {
			return Progress{}, fmt.Errorf("%w: %s", ErrDepositFault, p.Fault)
		}
		select {
		case <-ctx.Done():
			return Progress{}, ctx.Err()
		case <-deadline.C:
			if p.Fault != "" {
				return Progress{}, fmt.Errorf("%w: %s", ErrDepositFault, p.Fault)
			}
			if p.Rejecting {
				return Progress{}, fmt.Errorf("%w: rejecting", ErrDepositFault)
			}
			return Progress{}, ErrStopTimeout
		case <-tick.C:
		}
	}
}
