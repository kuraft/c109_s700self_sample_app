package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"

	"github.com/stripe/stripe-go/v87"

	"github.com/kuraft/s700self/server/internal/announce"
	"github.com/kuraft/s700self/server/internal/cash"
	"github.com/kuraft/s700self/server/internal/config"
	"github.com/kuraft/s700self/server/internal/exports"
	"github.com/kuraft/s700self/server/internal/glory"
	"github.com/kuraft/s700self/server/internal/httpapi"
	"github.com/kuraft/s700self/server/internal/printers"
	"github.com/kuraft/s700self/server/internal/stripeterminal"
)

func main() {
	log := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	if err := run(log); err != nil {
		log.Error("exit", "err", err)
		os.Exit(1)
	}
}

func run(log *slog.Logger) error {
	cfg, err := config.FromEnv()
	if err != nil {
		return err
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	issuer := stripeterminal.NewIssuer(stripe.NewClient(cfg.StripeSecretKey))
	machine := glory.NewClient(cfg.GloryAPIURL, cfg.GloryDeviceID, log)
	go machine.Run(ctx)
	fallback := printers.Selection{Device: cfg.PrinterDevice, PaperWidthMM: defaultPaperWidthMM}
	printerService, err := printers.Open(filepath.Join(cfg.DataDir, "printer.json"), fallback, &printers.SNMPFinder{})
	if err != nil {
		return err
	}
	go func() {
		for {
			err := announce.Run(ctx, cfg.AnnounceName, cfg.Port())
			if ctx.Err() != nil {
				return
			}
			log.Warn("mdns announce stopped; retrying", "err", err)
			select {
			case <-ctx.Done():
				return
			case <-time.After(announceRetry):
			}
		}
	}()
	srv := &http.Server{
		Addr:              cfg.Listen,
		Handler:           httpapi.NewHandler(cfg.AnnounceName, issuer, cash.NewService(machine), printerService, &exports.Store{Dir: cfg.ExportDir}, log),
		ReadHeaderTimeout: 10 * time.Second,
	}

	errCh := make(chan error, 1)
	go func() {
		log.Info("listening", "addr", cfg.Listen)
		errCh <- srv.ListenAndServe()
	}()

	select {
	case err := <-errCh:
		if errors.Is(err, http.ErrServerClosed) {
			return nil
		}
		return err
	case <-ctx.Done():
	}

	shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return srv.Shutdown(shutdownCtx)
}

const announceRetry = 30 * time.Second

// defaultPaperWidthMM is used until a paper width is chosen in the app.
const defaultPaperWidthMM = 58
