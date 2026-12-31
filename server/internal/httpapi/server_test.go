package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/kuraft/s700self/server/internal/exports"
)

func postToken(t *testing.T, s *httptest.Server) *http.Response {
	t.Helper()
	req, err := http.NewRequest(http.MethodPost, s.URL+"/v1/terminal/connection-token", nil)
	if err != nil {
		t.Fatal(err)
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	return res
}

type fakeIssuer struct {
	secret string
	err    error
}

func (f fakeIssuer) IssueConnectionToken(context.Context) (string, error) {
	return f.secret, f.err
}

func newServer(t *testing.T, issuer fakeIssuer) *httptest.Server {
	t.Helper()
	s := httptest.NewServer(NewHandler("test", issuer, &fakeCash{}, &fakePrinters{}, &exports.Store{Dir: t.TempDir()}, slog.New(slog.NewTextHandler(io.Discard, nil))))
	t.Cleanup(s.Close)
	return s
}

func decode(t *testing.T, res *http.Response) map[string]string {
	t.Helper()
	defer res.Body.Close()
	var body map[string]string
	if err := json.NewDecoder(res.Body).Decode(&body); err != nil {
		t.Fatal(err)
	}
	return body
}

func TestHealthz(t *testing.T) {
	s := newServer(t, fakeIssuer{})
	res, err := http.Get(s.URL + "/v1/healthz")
	if err != nil {
		t.Fatal(err)
	}
	if res.StatusCode != http.StatusOK {
		t.Fatalf("status %d", res.StatusCode)
	}
	body := decode(t, res)
	if body["status"] != "ok" || body["service"] != "s700self" || body["name"] != "test" {
		t.Fatalf("body %v", body)
	}
}

func TestConnectionToken(t *testing.T) {
	s := newServer(t, fakeIssuer{secret: "pst_test_123"})
	res := postToken(t, s)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("status %d", res.StatusCode)
	}
	if got := decode(t, res)["secret"]; got != "pst_test_123" {
		t.Fatalf("secret %q", got)
	}
}

func TestConnectionTokenFailure(t *testing.T) {
	s := newServer(t, fakeIssuer{err: errors.New("stripe down")})
	res := postToken(t, s)
	if res.StatusCode != http.StatusBadGateway {
		t.Fatalf("status %d", res.StatusCode)
	}
	if body := decode(t, res); body["secret"] != "" {
		t.Fatalf("unexpected secret in %v", body)
	}
}

func TestConnectionTokenRejectsGet(t *testing.T) {
	s := newServer(t, fakeIssuer{secret: "x"})
	res, err := http.Get(s.URL + "/v1/terminal/connection-token")
	if err != nil {
		t.Fatal(err)
	}
	res.Body.Close()
	if res.StatusCode != http.StatusMethodNotAllowed {
		t.Fatalf("status %d", res.StatusCode)
	}
}
