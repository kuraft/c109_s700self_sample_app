package announce

import (
	"context"

	"github.com/brutella/dnssd"
)

const ServiceType = "_s700self._tcp"

func Run(ctx context.Context, name string, port int) error {
	sv, err := dnssd.NewService(dnssd.Config{Name: name, Type: ServiceType, Port: port})
	if err != nil {
		return err
	}
	rp, err := dnssd.NewResponder()
	if err != nil {
		return err
	}
	if _, err := rp.Add(sv); err != nil {
		return err
	}
	return rp.Respond(ctx)
}
