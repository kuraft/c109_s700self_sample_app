package config

import (
	"errors"
	"net"
	"os"
	"strconv"
)

type Config struct {
	Listen          string
	StripeSecretKey string
	GloryAPIURL     string
	GloryDeviceID   string
	PrinterDevice   string
	ExportDir       string
	DataDir         string
	AnnounceName    string
}

func (c Config) Port() int {
	_, p, err := net.SplitHostPort(c.Listen)
	if err != nil {
		return 0
	}
	n, _ := strconv.Atoi(p)
	return n
}

func FromEnv() (Config, error) {
	c := Config{
		Listen:          os.Getenv("LISTEN_ADDR"),
		StripeSecretKey: os.Getenv("STRIPE_SECRET_KEY"),
		GloryAPIURL:     os.Getenv("GLORY_API_URL"),
		GloryDeviceID:   os.Getenv("GLORY_DEVICE_ID"),
		PrinterDevice:   os.Getenv("PRINTER_DEVICE"),
		ExportDir:       os.Getenv("EXPORT_DIR"),
		DataDir:         os.Getenv("DATA_DIR"),
		AnnounceName:    os.Getenv("MDNS_NAME"),
	}
	if c.DataDir == "" {
		c.DataDir = "/data"
	}
	if c.AnnounceName == "" {
		c.AnnounceName, _ = os.Hostname()
	}
	if c.AnnounceName == "" {
		c.AnnounceName = "s700self"
	}
	if c.GloryAPIURL == "" {
		c.GloryAPIURL = "http://glory-api:8080"
	}
	if c.GloryDeviceID == "" {
		c.GloryDeviceID = "main"
	}
	if c.ExportDir == "" {
		c.ExportDir = "/data/exports"
	}
	if c.Listen == "" {
		c.Listen = ":8000"
	}
	if c.Port() == 0 {
		return c, errors.New("LISTEN_ADDR must include a port")
	}
	if c.StripeSecretKey == "" {
		return c, errors.New("STRIPE_SECRET_KEY is required")
	}
	return c, nil
}
