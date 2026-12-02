package mdns

import (
	"net"
	"os"
	"testing"
	"time"
)

// Prueba de validez del paquete en la misma máquina: mDNSResponder ignora lo que sale del puerto 5353 de su
// propia dirección, así que aquí se envía desde otro puerto. En una red real se responde desde el 5353.
func TestAnnounceFromEphemeralPort(t *testing.T) {
	if os.Getenv("NCIDOCK_MDNS_DEBUG") == "" {
		t.Skip()
	}
	s := Service{Instance: "NCIDockGoTest", Service: "_ncidock._tcp", Port: 47431, Host: "ncidock-gotest", IPs: func() []net.IP { return []net.IP{net.ParseIP(os.Getenv("NCIDOCK_MDNS_IP"))} }}
	c, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.ParseIP(os.Getenv("NCIDOCK_MDNS_IP"))})
	if err != nil {
		t.Fatal(err)
	}
	end := time.Now().Add(8 * time.Second)
	for time.Now().Before(end) {
		c.WriteToUDP(s.BuildResponse(), group)
		time.Sleep(700 * time.Millisecond)
	}
}
