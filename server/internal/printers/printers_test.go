package printers

import (
	"context"
	"encoding/asn1"
	"errors"
	"net"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func ptr[T any](v T) *T { return &v }

func TestUpdatePersistsAndFallsBack(t *testing.T) {
	path := filepath.Join(t.TempDir(), "printer.json")
	fallback := Selection{Device: "/dev/usb/lp0", PaperWidthMM: 58}
	s, err := Open(path, fallback, nil)
	if err != nil {
		t.Fatal(err)
	}
	if s.Selected() != fallback {
		t.Fatalf("got %+v", s.Selected())
	}
	if _, err := s.Update(Change{Addr: ptr("192.168.1.20")}); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Update(Change{PaperWidthMM: ptr(80)}); err != nil {
		t.Fatal(err)
	}
	reopened, err := Open(path, fallback, nil)
	if err != nil {
		t.Fatal(err)
	}
	if got := reopened.Selected(); got != (Selection{Addr: "192.168.1.20:9100", PaperWidthMM: 80}) {
		t.Fatalf("got %+v", got)
	}
	got, err := reopened.Update(Change{Addr: ptr("")})
	if err != nil || got != (Selection{Device: "/dev/usb/lp0", PaperWidthMM: 80}) {
		t.Fatalf("got %+v err %v", got, err)
	}
	if _, err := reopened.Update(Change{PaperWidthMM: ptr(58)}); err != nil {
		t.Fatal(err)
	}
	if again, _ := Open(path, Selection{Device: "/dev/usb/lp0", PaperWidthMM: 80}, nil); again.Selected().PaperWidthMM != 58 {
		t.Fatalf("got %+v", again.Selected())
	}
}

func TestUpdateRejectsInvalid(t *testing.T) {
	path := filepath.Join(t.TempDir(), "p.json")
	s, _ := Open(path, Selection{PaperWidthMM: 58}, nil)
	for _, addr := range []string{":9100", "host:0", "host:abc"} {
		if _, err := s.Update(Change{Addr: ptr(addr)}); !errors.Is(err, ErrInvalidAddr) {
			t.Fatalf("%q: %v", addr, err)
		}
	}
	if _, err := s.Update(Change{Addr: ptr("192.168.1.20"), PaperWidthMM: ptr(76)}); !errors.Is(err, ErrInvalidPaperWidth) {
		t.Fatal(err)
	}
	if s.Selected() != (Selection{PaperWidthMM: 58}) {
		t.Fatalf("got %+v", s.Selected())
	}
	if err := s.Print(context.Background(), nil); !errors.Is(err, ErrNotConfigured) {
		t.Fatal(err)
	}
}

func TestOpenReadsAddressOnlyFile(t *testing.T) {
	path := filepath.Join(t.TempDir(), "printer.json")
	if err := os.WriteFile(path, []byte(`{"addr":"192.168.1.20:9100"}`), 0o644); err != nil {
		t.Fatal(err)
	}
	s, err := Open(path, Selection{PaperWidthMM: 58}, nil)
	if err != nil || s.Selected() != (Selection{Addr: "192.168.1.20:9100", PaperWidthMM: 58}) {
		t.Fatalf("got %+v err %v", s.Selected(), err)
	}
}

func TestSNMPFinderListsEpsonOnly(t *testing.T) {
	epson := fakeAgent(t, "EPSON TM-m30III", asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 1248, 1, 1})
	other := fakeAgent(t, "router", asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 9, 1})
	f := &SNMPFinder{Targets: func() []string { return []string{epson, other} }, Wait: 500 * time.Millisecond}
	found, err := f.Find(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(found) != 1 || found[0] != (Found{Addr: "127.0.0.1:9100", Name: "EPSON TM-m30III"}) {
		t.Fatalf("got %+v", found)
	}
}

func fakeAgent(t *testing.T, descr string, objectID asn1.ObjectIdentifier) string {
	t.Helper()
	conn, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { conn.Close() })
	go func() {
		buf := make([]byte, 2048)
		n, from, err := conn.ReadFromUDP(buf)
		if err != nil {
			return
		}
		var m message
		if _, err := asn1.Unmarshal(buf[:n], &m); err != nil {
			return
		}
		raw := append([]byte{0x30}, m.PDU.FullBytes[1:]...)
		var req pdu
		if _, err := asn1.Unmarshal(raw, &req); err != nil {
			return
		}
		d, _ := asn1.Marshal([]byte(descr))
		o, _ := asn1.Marshal(objectID)
		res := pdu{RequestID: req.RequestID, Bindings: []varBind{
			{Name: oidSysDescr, Value: asn1.RawValue{FullBytes: d}},
			{Name: oidSysObjectID, Value: asn1.RawValue{FullBytes: o}},
		}}
		body, _ := asn1.Marshal(res)
		body[0] = tagGetResponse
		out, _ := asn1.Marshal(message{Community: m.Community, PDU: asn1.RawValue{FullBytes: body}})
		_, _ = conn.WriteToUDP(out, from)
	}()
	return conn.LocalAddr().String()
}
