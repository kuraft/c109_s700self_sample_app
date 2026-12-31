package printers

import (
	"context"
	"encoding/asn1"
	"errors"
	"math/rand/v2"
	"net"
	"slices"
	"strconv"
	"strings"
	"time"
)

var (
	oidSysDescr     = asn1.ObjectIdentifier{1, 3, 6, 1, 2, 1, 1, 1, 0}
	oidSysObjectID  = asn1.ObjectIdentifier{1, 3, 6, 1, 2, 1, 1, 2, 0}
	epsonEnterprise = asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 1248}
)

const (
	snmpPort         = 161
	rawPrintPort     = 9100
	tagGetRequest    = 0xa0
	tagGetResponse   = 0xa2
	defaultCommunity = "public"
)

type SNMPFinder struct {
	Targets   func() []string
	Community string
	Wait      time.Duration
}

func (f *SNMPFinder) Find(ctx context.Context) ([]Found, error) {
	conn, err := net.ListenUDP("udp4", nil)
	if err != nil {
		return nil, err
	}
	defer conn.Close()

	community := f.Community
	if community == "" {
		community = defaultCommunity
	}
	reqID := rand.Int32N(1 << 30)
	req, err := encodeGetRequest(community, reqID, oidSysDescr, oidSysObjectID)
	if err != nil {
		return nil, err
	}
	targets := broadcastTargets
	if f.Targets != nil {
		targets = f.Targets
	}
	sent := false
	for _, t := range targets() {
		addr, err := net.ResolveUDPAddr("udp4", t)
		if err != nil {
			continue
		}
		if _, err := conn.WriteToUDP(req, addr); err == nil {
			sent = true
		}
	}
	if !sent {
		return nil, errors.New("snmp: no target reachable")
	}

	wait := f.Wait
	if wait == 0 {
		wait = 2 * time.Second
	}
	deadline := time.Now().Add(wait)
	if d, ok := ctx.Deadline(); ok && d.Before(deadline) {
		deadline = d
	}
	_ = conn.SetReadDeadline(deadline)
	stop := context.AfterFunc(ctx, func() { _ = conn.SetReadDeadline(time.Now()) })
	defer stop()

	seen := map[string]bool{}
	var found []Found
	buf := make([]byte, 2048)
	for {
		n, from, err := conn.ReadFromUDP(buf)
		if err != nil {
			break
		}
		r, err := decodeGetResponse(buf[:n], reqID)
		if err != nil || !hasPrefix(r.objectID, epsonEnterprise) {
			continue
		}
		addr := net.JoinHostPort(from.IP.String(), strconv.Itoa(rawPrintPort))
		if seen[addr] {
			continue
		}
		seen[addr] = true
		found = append(found, Found{Addr: addr, Name: strings.TrimSpace(r.descr)})
	}
	slices.SortFunc(found, func(a, b Found) int { return strings.Compare(a.Addr, b.Addr) })
	return found, ctx.Err()
}

func broadcastTargets() []string {
	targets := []string{net.JoinHostPort("255.255.255.255", strconv.Itoa(snmpPort))}
	ifaces, err := net.Interfaces()
	if err != nil {
		return targets
	}
	for _, ifc := range ifaces {
		if ifc.Flags&net.FlagUp == 0 || ifc.Flags&net.FlagBroadcast == 0 || ifc.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, _ := ifc.Addrs()
		for _, a := range addrs {
			ipnet, ok := a.(*net.IPNet)
			if !ok {
				continue
			}
			ip4 := ipnet.IP.To4()
			if ip4 == nil || len(ipnet.Mask) != net.IPv4len {
				continue
			}
			bc := make(net.IP, net.IPv4len)
			for i := range bc {
				bc[i] = ip4[i] | ^ipnet.Mask[i]
			}
			targets = append(targets, net.JoinHostPort(bc.String(), strconv.Itoa(snmpPort)))
		}
	}
	return targets
}

type varBind struct {
	Name  asn1.ObjectIdentifier
	Value asn1.RawValue
}

type pdu struct {
	RequestID   int32
	ErrorStatus int
	ErrorIndex  int
	Bindings    []varBind
}

type message struct {
	Version   int
	Community []byte
	PDU       asn1.RawValue
}

var asn1Null = asn1.RawValue{Tag: asn1.TagNull}

func encodeGetRequest(community string, reqID int32, oids ...asn1.ObjectIdentifier) ([]byte, error) {
	p := pdu{RequestID: reqID}
	for _, o := range oids {
		p.Bindings = append(p.Bindings, varBind{Name: o, Value: asn1Null})
	}
	body, err := asn1.Marshal(p)
	if err != nil {
		return nil, err
	}
	body[0] = tagGetRequest
	return asn1.Marshal(message{Community: []byte(community), PDU: asn1.RawValue{FullBytes: body}})
}

type response struct {
	descr    string
	objectID asn1.ObjectIdentifier
}

func decodeGetResponse(b []byte, reqID int32) (response, error) {
	var m message
	if _, err := asn1.Unmarshal(b, &m); err != nil {
		return response{}, err
	}
	if len(m.PDU.FullBytes) == 0 || m.PDU.FullBytes[0] != tagGetResponse {
		return response{}, errors.New("snmp: not a response")
	}
	raw := slices.Clone(m.PDU.FullBytes)
	raw[0] = 0x30
	var p pdu
	if _, err := asn1.Unmarshal(raw, &p); err != nil {
		return response{}, err
	}
	if p.RequestID != reqID || p.ErrorStatus != 0 {
		return response{}, errors.New("snmp: unexpected response")
	}
	var r response
	for _, vb := range p.Bindings {
		switch {
		case vb.Name.Equal(oidSysDescr) && vb.Value.Tag == asn1.TagOctetString:
			r.descr = string(vb.Value.Bytes)
		case vb.Name.Equal(oidSysObjectID) && vb.Value.Tag == asn1.TagOID:
			_, _ = asn1.Unmarshal(vb.Value.FullBytes, &r.objectID)
		}
	}
	return r, nil
}

func hasPrefix(oid, prefix asn1.ObjectIdentifier) bool {
	return len(oid) >= len(prefix) && prefix.Equal(oid[:len(prefix)])
}
