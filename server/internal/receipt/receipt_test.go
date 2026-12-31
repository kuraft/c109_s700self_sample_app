package receipt

import (
	"bytes"
	"context"
	"net"
	"regexp"
	"strings"
	"testing"

	"golang.org/x/text/encoding/japanese"
)

func sample() Receipt {
	return Receipt{
		StoreName:          "テスト店",
		RegistrationNumber: "T1234567890123",
		Time:               "2026/12/11 14:03",
		TransactionID:      "t-1",
		Lines: []Line{
			{Name: "コーヒー", UnitPriceYen: 300, Quantity: 2, AmountYen: 600, RatePercent: 8},
			{Name: "Tシャツ", UnitPriceYen: 2200, Quantity: 1, AmountYen: 2200, RatePercent: 10},
		},
		TotalYen: 2800,
		Taxes:    []Tax{{RatePercent: 10, TaxableYen: 2200, TaxYen: 200}, {RatePercent: 8, TaxableYen: 600, TaxYen: 44}},
		Payment:  Payment{Method: "cash", ReceivedYen: 3000, ChangeYen: 200},
	}
}

func decode(t *testing.T, b []byte) string {
	t.Helper()
	s, err := japanese.ShiftJIS.NewDecoder().Bytes(b)
	if err != nil {
		t.Fatal(err)
	}
	return strings.ReplaceAll(string(s), `\`, "¥")
}

func TestRenderContainsInvoiceItems(t *testing.T) {
	b, err := Render(sample(), 42)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.HasPrefix(b, []byte{0x1b, '@', 0x1c, 'C', 1}) || !bytes.HasSuffix(b, []byte{0x1d, 'V', 66, 3}) {
		t.Fatalf("missing init or cut: % x", b[:8])
	}
	text := decode(t, b)
	for _, want := range []string{"登録番号 T1234567890123", "コーヒー\n", "@300 × 2", "@2,200 × 1", "(8%対象 ¥600", "内消費税 ¥44)", "※は軽減税率対象", "おつり", "¥200"} {
		if !strings.Contains(text, want) {
			t.Errorf("receipt lacks %q", want)
		}
	}
}

func TestReducedMarkFollowsAmount(t *testing.T) {
	b, err := Render(sample(), 32)
	if err != nil {
		t.Fatal(err)
	}
	text := decode(t, b)
	for _, want := range []string{
		"コーヒー\n  @300 × 2" + strings.Repeat(" ", 15) + "¥600※\n",
		"\nTシャツ\n  @2,200 × 1" + strings.Repeat(" ", 11) + "¥2,200  \n",
		"合計     ¥2,800 \n",
		"お預かり" + strings.Repeat(" ", 16) + "¥3,000  \n",
		"おつり" + strings.Repeat(" ", 20) + "¥200  \n",
	} {
		if !strings.Contains(text, want) {
			t.Errorf("receipt lacks %q in\n%s", want, text)
		}
	}
}

func TestNoMarkColumnWithoutReducedItems(t *testing.T) {
	r := sample()
	r.Lines = r.Lines[1:]
	b, err := Render(r, 32)
	if err != nil {
		t.Fatal(err)
	}
	text := decode(t, b)
	if strings.Contains(text, "※") || !strings.Contains(text, "¥2,200\n") {
		t.Fatalf("unexpected mark column:\n%s", text)
	}
}

func TestTimeIsCentered(t *testing.T) {
	b, err := Render(sample(), 32)
	if err != nil {
		t.Fatal(err)
	}
	at := bytes.Index(b, []byte("2026/12/11 14:03"))
	if at < 0 {
		t.Fatal("receipt lacks time")
	}
	if c, l := bytes.LastIndex(b[:at], cmdAlignCtr), bytes.LastIndex(b[:at], cmdAlignLeft); c < 0 || l > c {
		t.Fatalf("time is not centered (center at %d, left at %d)", c, l)
	}
}

func TestPairAlignsToColumns(t *testing.T) {
	var buf bytes.Buffer
	w := &writer{buf: &buf, columns: 32}
	w.pair("コーヒー", "¥300")
	line := strings.TrimSuffix(decode(t, buf.Bytes()), "\n")
	if textWidth(line) != 32 {
		t.Fatalf("width %d: %q", textWidth(line), line)
	}
}

func TestEveryLineFitsPaper(t *testing.T) {
	r := sample()
	r.Payment = cardPayment()
	r.Payment.ApplicationName = "Mastercard Credit International Edition"
	r.Lines = append(r.Lines, Line{Name: "季節のフルーツタルト", UnitPriceYen: 102880, Quantity: 12, AmountYen: 1234560, RatePercent: 8})
	r.Lines = append(r.Lines, Line{Name: "北海道産生クリームたっぷり季節のフルーツタルト", Quantity: 1, AmountYen: 0, RatePercent: 10})
	r.TotalYen = 1237360
	r.StoreName = "ベーカリー&カフェ テスト店"
	r.TransactionID = "0b6f3c1e-8a2d-4f7b-9c3e-5d1a2b3c4d5e"
	r.Taxes = []Tax{{RatePercent: 10, TaxableYen: 2200, TaxYen: 200}, {RatePercent: 8, TaxableYen: 1235160, TaxYen: 91493}}
	// Printable dots for Font A of 12 dots (48/35 column mode) and 13 dots (42/32 column mode).
	printable := map[int]map[int]int{58: {12: 420, 13: 420}, 80: {12: 576, 13: 546}}
	for paper, modes := range printable {
		cols, ok := Columns(paper)
		if !ok {
			t.Fatalf("no columns for %dmm", paper)
		}
		b, err := Render(r, cols)
		if err != nil {
			t.Fatal(err)
		}
		double := false
		for _, part := range bytes.Split(b, []byte{'\n'}) {
			if m := sizeCmd.FindAllSubmatch(part, -1); m != nil {
				double = m[len(m)-1][1][0] != 0
			}
			line := decode(t, commands.ReplaceAll(part, nil))
			scale := 1
			if double {
				scale = 2
			}
			for dots, limit := range modes {
				if w := textWidth(line) * dots * scale; w > limit {
					t.Errorf("%dmm, %d-dot Font A: %d dots > %d: %q", paper, dots, w, limit, line)
				}
			}
		}
	}
}

var (
	sizeCmd  = regexp.MustCompile(`\x1d!([\x00-\xff])`)
	commands = regexp.MustCompile(`\x1b@|\x1c&|\x1cC[\x00-\xff]|\x1bR[\x00-\xff]|\x1ba[\x00-\xff]|\x1d![\x00-\xff]|\x1bJ[\x00-\xff]|\x1b3[\x00-\xff]|\x1dP(?s:.){2}|\x1dV[\x00-\xff]{2}`)
)

func TestDoubleSizeLinesAreFollowedByGap(t *testing.T) {
	b, err := Render(sample(), 32)
	if err != nil {
		t.Fatal(err)
	}
	if n := bytes.Count(b, append([]byte("\n"), append(cmdFeedGap, cmdNormalSize...)...)); n != 2 {
		t.Fatalf("gap after double-size lines: %d, want 2", n)
	}
}

func cardPayment() Payment {
	return Payment{
		Method:                    "card",
		Brand:                     "jcb",
		Last4:                     "4814",
		AccountType:               "credit",
		ApplicationName:           "JCB Credit",
		AID:                       "A0000000651010",
		AuthorizationCode:         "127460",
		AuthorizationResponseCode: "00",
	}
}

func TestCardSlip(t *testing.T) {
	r := sample()
	r.Payment = cardPayment()
	b, err := Render(r, 32)
	if err != nil {
		t.Fatal(err)
	}
	text := decode(t, b)
	for _, want := range []string{"カード売上票", "カード会社", "JCB", "XXXXXXXXXXXX4814", "クレジット", "承認番号", "127460", "JCB Credit", "AID A0000000651010", "ARC 00"} {
		if !strings.Contains(text, want) {
			t.Errorf("receipt lacks %q", want)
		}
	}
}

func TestCardSlipNeedsCardData(t *testing.T) {
	r := sample()
	r.Payment = Payment{Method: "card", Brand: "visa"}
	b, err := Render(r, 32)
	if err != nil {
		t.Fatal(err)
	}
	if text := decode(t, b); strings.Contains(text, "カード売上票") {
		t.Errorf("slip printed without card data:\n%s", text)
	}
}

func TestCardSlipSkipsMissingFields(t *testing.T) {
	r := sample()
	r.Payment = Payment{Method: "card", Last4: "4242"}
	b, err := Render(r, 32)
	if err != nil {
		t.Fatal(err)
	}
	text := decode(t, b)
	for _, absent := range []string{"カード会社", "カード種別", "承認番号", "AID", "ARC"} {
		if strings.Contains(text, absent) {
			t.Errorf("receipt has %q without data", absent)
		}
	}
}

func TestUnitPriceFallsBackForOldClients(t *testing.T) {
	r := sample()
	r.Lines = []Line{{Name: "コーヒー", Quantity: 3, AmountYen: 900, RatePercent: 10}}
	b, err := Render(r, 32)
	if err != nil {
		t.Fatal(err)
	}
	if text := decode(t, b); !strings.Contains(text, "@300 × 3") {
		t.Errorf("unit price not derived:\n%s", text)
	}
}

func TestValidate(t *testing.T) {
	r := sample()
	r.Payment.Method = "qr"
	if r.Validate() == nil {
		t.Fatal("want error")
	}
}

func TestNetworkPrinterSendsBytes(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	got := make(chan []byte, 1)
	go func() {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		defer c.Close()
		var b bytes.Buffer
		_, _ = b.ReadFrom(c)
		got <- b.Bytes()
	}()
	p := &NetworkPrinter{Addr: ln.Addr().String()}
	if err := p.Print(context.Background(), []byte("hi")); err != nil {
		t.Fatal(err)
	}
	if b := <-got; string(b) != "hi" {
		t.Fatalf("got %q", b)
	}
}

func TestUnsupportedRunesAreReplaced(t *testing.T) {
	r := sample()
	r.Lines[0].Name = "ケーキ🍰"
	if _, err := Render(r, 32); err != nil {
		t.Fatalf("emoji in name should not fail the receipt: %v", err)
	}
}
