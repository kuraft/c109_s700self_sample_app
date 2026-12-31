package config

import "testing"

func TestFromEnvDefaults(t *testing.T) {
	t.Setenv("LISTEN_ADDR", "")
	t.Setenv("STRIPE_SECRET_KEY", "sk_test_x")
	c, err := FromEnv()
	if err != nil {
		t.Fatal(err)
	}
	if c.Listen != ":8000" {
		t.Fatalf("listen %q", c.Listen)
	}
}

func TestFromEnvRequiresKey(t *testing.T) {
	t.Setenv("STRIPE_SECRET_KEY", "")
	if _, err := FromEnv(); err == nil {
		t.Fatal("expected error")
	}
}

func TestFromEnvPort(t *testing.T) {
	t.Setenv("STRIPE_SECRET_KEY", "sk_test_x")
	t.Setenv("LISTEN_ADDR", "0.0.0.0:8123")
	c, err := FromEnv()
	if err != nil || c.Port() != 8123 {
		t.Fatalf("port %d err %v", c.Port(), err)
	}
	t.Setenv("LISTEN_ADDR", "localhost")
	if _, err := FromEnv(); err == nil {
		t.Fatal("expected error")
	}
}
