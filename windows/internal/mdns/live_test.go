package mdns

import (
	"net"
	"os"
	"testing"
	"time"
)

// Con NCIDOCK_MDNS_LIVE=segundos anuncia un servicio de prueba para comprobarlo desde fuera (dns-sd en macOS).
func TestLiveAdvertisement(t *testing.T) {
	v := os.Getenv("NCIDOCK_MDNS_LIVE")
	if v == "" {
		t.Skip("sin NCIDOCK_MDNS_LIVE")
	}
	d, _ := time.ParseDuration(v + "s")
	ips := func() []net.IP { return []net.IP{net.ParseIP(os.Getenv("NCIDOCK_MDNS_IP"))} }
	s := Service{Instance: "NCIDockGoTest", Service: "_ncidock._tcp", Port: 47431, Host: "ncidock-gotest", IPs: ips}
	stop := make(chan struct{})
	time.AfterFunc(d, func() { close(stop) })
	if err := s.Run(stop); err != nil {
		t.Fatal(err)
	}
}
