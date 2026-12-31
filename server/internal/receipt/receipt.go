package receipt

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"strings"
	"unicode/utf8"

	"golang.org/x/text/encoding"
	"golang.org/x/text/encoding/japanese"
	"golang.org/x/text/width"
)

type Line struct {
	Name         string `json:"name"`
	UnitPriceYen int64  `json:"unit_price_yen"`
	Quantity     int    `json:"quantity"`
	AmountYen    int64  `json:"amount_yen"`
	RatePercent  int    `json:"rate_percent"`
}

func (l Line) unitPrice() int64 {
	if l.UnitPriceYen == 0 && l.Quantity > 0 {
		return l.AmountYen / int64(l.Quantity)
	}
	return l.UnitPriceYen
}

type Tax struct {
	RatePercent int   `json:"rate_percent"`
	TaxableYen  int64 `json:"taxable_yen"`
	TaxYen      int64 `json:"tax_yen"`
}

type Payment struct {
	Method                    string `json:"method"`
	Brand                     string `json:"brand,omitempty"`
	Last4                     string `json:"last4,omitempty"`
	AccountType               string `json:"account_type,omitempty"`
	ApplicationName           string `json:"application_name,omitempty"`
	AID                       string `json:"aid,omitempty"`
	AuthorizationCode         string `json:"authorization_code,omitempty"`
	AuthorizationResponseCode string `json:"authorization_response_code,omitempty"`
	ReceivedYen               int64  `json:"received_yen,omitempty"`
	ChangeYen                 int64  `json:"change_yen,omitempty"`
}

type Receipt struct {
	StoreName          string  `json:"store_name"`
	RegistrationNumber string  `json:"registration_number,omitempty"`
	Time               string  `json:"time"`
	TransactionID      string  `json:"transaction_id"`
	Lines              []Line  `json:"lines"`
	TotalYen           int64   `json:"total_yen"`
	Taxes              []Tax   `json:"taxes"`
	Payment            Payment `json:"payment"`
	Reprint            bool    `json:"reprint,omitempty"`
}

func (r Receipt) Validate() error {
	if r.StoreName == "" || r.TransactionID == "" || len(r.Lines) == 0 {
		return errors.New("store_name, transaction_id and lines are required")
	}
	if r.Payment.Method != "card" && r.Payment.Method != "cash" {
		return fmt.Errorf("unknown payment method %q", r.Payment.Method)
	}
	return nil
}

type Printer interface {
	Print(ctx context.Context, data []byte) error
}

// TM-m30III column emulation widens Font A to 13 dots and Kanji Font A to 26 in 42/32 mode,
// so these counts fit 420 dots (58mm) and 546 dots (80mm) in either mode.
func Columns(paperMM int) (int, bool) {
	switch paperMM {
	case 58:
		return 32, true
	case 80:
		return 42, true
	}
	return 0, false
}

var (
	cmdInit       = []byte{0x1b, '@'}
	cmdShiftJIS   = []byte{0x1c, 'C', 1}
	cmdKanjiOn    = []byte{0x1c, '&'}
	cmdJapan      = []byte{0x1b, 'R', 8}
	cmdAlignLeft  = []byte{0x1b, 'a', 0}
	cmdAlignCtr   = []byte{0x1b, 'a', 1}
	cmdDoubleSize = []byte{0x1d, '!', 0x11}
	cmdNormalSize = []byte{0x1d, '!', 0x00}
	cmdMotionUnit = []byte{0x1d, 'P', 0, 203}
	cmdLineSpace  = []byte{0x1b, '3', 36}
	cmdFeedGap    = []byte{0x1b, 'J', 16}
	cmdRuleGap    = []byte{0x1b, 'J', 12}
	cmdFeedCut    = []byte{0x1d, 'V', 66, 3}
)

func Render(r Receipt, columns int) ([]byte, error) {
	var b bytes.Buffer
	b.Write(cmdInit)
	b.Write(cmdShiftJIS)
	b.Write(cmdKanjiOn)
	b.Write(cmdJapan)
	b.Write(cmdMotionUnit)
	b.Write(cmdLineSpace)
	w := &writer{buf: &b, columns: columns}

	b.Write(cmdAlignCtr)
	b.Write(cmdDoubleSize)
	w.wrap(r.StoreName, columns/2)
	b.Write(cmdFeedGap)
	b.Write(cmdNormalSize)
	if r.RegistrationNumber != "" {
		w.line("登録番号 " + r.RegistrationNumber)
	}
	if r.Reprint {
		w.line("【再発行】")
	}
	w.line(r.Time)
	b.Write(cmdAlignLeft)
	w.rule()

	reduced := false
	for _, l := range r.Lines {
		reduced = reduced || l.RatePercent == 8
	}
	pad, padDouble := "", ""
	if reduced {
		pad, padDouble = "  ", " "
	}
	for _, l := range r.Lines {
		w.wrap(l.Name, columns)
		amount := yen(l.AmountYen)
		if l.RatePercent == 8 {
			amount += "※"
		} else {
			amount += pad
		}
		w.pair(fmt.Sprintf("  @%s × %d", number(l.unitPrice()), l.Quantity), amount)
	}
	w.rule()
	b.Write(cmdDoubleSize)
	w.pairWidth("合計", yen(r.TotalYen)+padDouble, columns/2)
	b.Write(cmdFeedGap)
	b.Write(cmdNormalSize)
	for _, t := range r.Taxes {
		w.pair(fmt.Sprintf("(%d%%対象 %s", t.RatePercent, yen(t.TaxableYen)), fmt.Sprintf("内消費税 %s)", yen(t.TaxYen)))
	}
	if reduced {
		w.line("※は軽減税率対象")
	}
	w.rule()
	switch r.Payment.Method {
	case "card":
		w.pair("カード", yen(r.TotalYen)+pad)
		if r.Payment.Last4 != "" || r.Payment.AuthorizationCode != "" || r.Payment.AID != "" {
			w.cardSlip(r.Payment, r.TotalYen)
		}
	case "cash":
		w.pair("お預かり", yen(r.Payment.ReceivedYen)+pad)
		w.pair("おつり", yen(r.Payment.ChangeYen)+pad)
	}
	w.line("")
	w.wrap(r.TransactionID, columns)
	b.Write(cmdFeedCut)
	return b.Bytes(), w.err
}

func (w *writer) cardSlip(p Payment, total int64) {
	w.rule()
	w.buf.Write(cmdAlignCtr)
	w.line("カード売上票")
	w.buf.Write(cmdAlignLeft)
	if p.Brand != "" {
		w.pair("カード会社", strings.ToUpper(p.Brand))
	}
	if p.Last4 != "" {
		w.pair("カード番号", "XXXXXXXXXXXX"+p.Last4)
	}
	if t, ok := accountTypes[p.AccountType]; ok {
		w.pair("カード種別", t)
	} else if p.AccountType != "" {
		w.pair("カード種別", p.AccountType)
	}
	w.pair("取引内容", "売上")
	if p.AuthorizationCode != "" {
		w.pair("承認番号", p.AuthorizationCode)
	}
	w.pair("金額", yen(total))
	if p.ApplicationName != "" {
		w.wrap(p.ApplicationName, w.columns)
	}
	if p.AID != "" {
		w.wrap("AID "+p.AID, w.columns)
	}
	if p.AuthorizationResponseCode != "" {
		w.wrap("ARC "+p.AuthorizationResponseCode, w.columns)
	}
}

var accountTypes = map[string]string{"credit": "クレジット", "debit": "デビット", "prepaid": "プリペイド"}

type writer struct {
	buf     *bytes.Buffer
	columns int
	err     error
}

func (w *writer) line(s string) {
	if w.err != nil {
		return
	}
	enc, err := encoding.ReplaceUnsupported(japanese.ShiftJIS.NewEncoder()).String(strings.ReplaceAll(s, "¥", `\`))
	if err != nil {
		w.err = fmt.Errorf("encode %q: %w", s, err)
		return
	}
	w.buf.WriteString(enc)
	w.buf.WriteByte('\n')
}

func (w *writer) rule() {
	w.buf.Write(cmdRuleGap)
	w.line(strings.Repeat("-", w.columns))
	w.buf.Write(cmdRuleGap)
}

func (w *writer) pair(left, right string) { w.pairWidth(left, right, w.columns) }

func (w *writer) pairWidth(left, right string, cols int) {
	parts := split(left, cols)
	for _, p := range parts[:len(parts)-1] {
		w.line(p)
	}
	left = parts[len(parts)-1]
	gap := cols - textWidth(left) - textWidth(right)
	if gap < 1 {
		w.line(left)
		gap = cols - textWidth(right)
		left = ""
	}
	w.line(left + strings.Repeat(" ", max(gap, 0)) + right)
}

func (w *writer) wrap(s string, cols int) {
	for _, p := range split(s, cols) {
		w.line(p)
	}
}

func split(s string, cols int) []string {
	var parts []string
	var cur strings.Builder
	n := 0
	for _, r := range s {
		rw := textWidth(string(r))
		if n+rw > cols && n > 0 {
			parts = append(parts, cur.String())
			cur.Reset()
			n = 0
		}
		cur.WriteRune(r)
		n += rw
	}
	return append(parts, cur.String())
}

func textWidth(s string) int {
	n := 0
	for len(s) > 0 {
		r, size := utf8.DecodeRuneInString(s)
		s = s[size:]
		switch width.LookupRune(r).Kind() {
		case width.EastAsianWide, width.EastAsianFullwidth, width.EastAsianAmbiguous:
			n += 2
		default:
			n++
		}
	}
	return n
}

func yen(v int64) string {
	sign := ""
	if v < 0 {
		sign = "-"
	}
	return sign + "¥" + number(abs(v))
}

func number(v int64) string {
	s := fmt.Sprintf("%d", abs(v))
	var out []byte
	for i := range s {
		if i > 0 && (len(s)-i)%3 == 0 {
			out = append(out, ',')
		}
		out = append(out, s[i])
	}
	if v < 0 {
		return "-" + string(out)
	}
	return string(out)
}

func abs(v int64) int64 {
	if v < 0 {
		return -v
	}
	return v
}
