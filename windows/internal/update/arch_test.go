package update

import "testing"

func TestChooseNativeArchive(t *testing.T) {
	x, a := &entry{URL: "x64"}, &entry{URL: "arm64"}
	if choose("arm64", x, a) != a {
		t.Fatal("en ARM64 debe usar el nativo")
	}
	if choose("amd64", x, a) != x {
		t.Fatal("en x64 debe usar el de x64")
	}
	if choose("arm64", x, nil) != x {
		t.Fatal("sin entrada ARM64 se usa x64 (Windows 11 lo emula)")
	}
	if choose("amd64", nil, a) != nil {
		t.Fatal("sin x64 no hay archivo")
	}
}
