// Package qr genera códigos QR (modo bytes, corrección de errores M, versiones 1 a 10) sin dependencias.
// Basta para el enlace de emparejamiento. Se verifica descodificando las imágenes con un lector de QR real.
package qr

import (
	"bytes"
	"errors"
	"fmt"
	"image"
	"image/color"
	"image/png"
	"strings"
)

// Tablas del nivel M: bloques de datos (grupo 1 y 2) y palabras de corrección por bloque.
type spec struct{ eccPerBlock, g1n, g1d, g2n, g2d int }

var specs = []spec{
	{}, // 0 sin uso
	{10, 1, 16, 0, 0}, {16, 1, 28, 0, 0}, {26, 1, 44, 0, 0}, {18, 2, 32, 0, 0}, {24, 2, 43, 0, 0},
	{16, 4, 27, 0, 0}, {18, 4, 31, 0, 0}, {22, 2, 38, 2, 39}, {22, 3, 36, 2, 37}, {26, 4, 43, 1, 44},
}

var alignment = [][]int{nil, nil, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}, {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}}

func (s spec) dataCodewords() int { return s.g1n*s.g1d + s.g2n*s.g2d }

func size(v int) int { return 17 + 4*v }

// ---- Reed-Solomon sobre GF(256), polinomio 0x11D ----

var expT [512]int
var logT [256]int

func init() {
	x := 1
	for i := 0; i < 255; i++ {
		expT[i], logT[x] = x, i
		x <<= 1
		if x&0x100 != 0 {
			x ^= 0x11D
		}
	}
	for i := 255; i < 512; i++ {
		expT[i] = expT[i-255]
	}
}

func gfMul(a, b int) int {
	if a == 0 || b == 0 {
		return 0
	}
	return expT[logT[a]+logT[b]]
}

func rsGenerator(degree int) []int {
	g := []int{1}
	for i := 0; i < degree; i++ {
		next := make([]int, len(g)+1)
		for j, c := range g {
			next[j] ^= c
			next[j+1] ^= gfMul(c, expT[i])
		}
		g = next
	}
	return g
}

func rsRemainder(data []int, degree int) []int {
	gen := rsGenerator(degree)
	rem := make([]int, degree)
	for _, d := range data {
		factor := d ^ rem[0]
		copy(rem, rem[1:])
		rem[degree-1] = 0
		for i := 0; i < degree; i++ {
			rem[i] ^= gfMul(gen[i+1], factor)
		}
	}
	return rem
}

// ---- codificación ----

func chooseVersion(n int) (int, error) {
	for v := 1; v <= 10; v++ {
		countBits := 8
		if v >= 10 {
			countBits = 16
		}
		if 4+countBits+8*n <= specs[v].dataCodewords()*8 {
			return v, nil
		}
	}
	return 0, errors.New("texto demasiado largo para el QR (máximo ≈ 210 bytes)")
}

type bitBuf struct{ bits []bool }

func (b *bitBuf) add(val, n int) {
	for i := n - 1; i >= 0; i-- {
		b.bits = append(b.bits, (val>>i)&1 == 1)
	}
}

func dataCodewords(text []byte, v int) []int {
	sp := specs[v]
	var b bitBuf
	b.add(0b0100, 4)
	if v >= 10 {
		b.add(len(text), 16)
	} else {
		b.add(len(text), 8)
	}
	for _, c := range text {
		b.add(int(c), 8)
	}
	capBits := sp.dataCodewords() * 8
	term := capBits - len(b.bits)
	if term > 4 {
		term = 4
	}
	b.add(0, term)
	for len(b.bits)%8 != 0 {
		b.bits = append(b.bits, false)
	}
	var cw []int
	for i := 0; i < len(b.bits); i += 8 {
		v := 0
		for j := 0; j < 8; j++ {
			v <<= 1
			if b.bits[i+j] {
				v |= 1
			}
		}
		cw = append(cw, v)
	}
	for pad := []int{0xEC, 0x11}; len(cw) < sp.dataCodewords(); {
		cw = append(cw, pad[0])
		pad[0], pad[1] = pad[1], pad[0]
	}
	return cw
}

// interleave divide en bloques, calcula la corrección de cada uno y los entrelaza.
func interleave(data []int, v int) []int {
	sp := specs[v]
	var blocks, eccs [][]int
	pos := 0
	for i := 0; i < sp.g1n+sp.g2n; i++ {
		n := sp.g1d
		if i >= sp.g1n {
			n = sp.g2d
		}
		blk := data[pos : pos+n]
		pos += n
		blocks = append(blocks, blk)
		eccs = append(eccs, rsRemainder(blk, sp.eccPerBlock))
	}
	var out []int
	maxLen := sp.g1d
	if sp.g2n > 0 {
		maxLen = sp.g2d
	}
	for i := 0; i < maxLen; i++ {
		for _, b := range blocks {
			if i < len(b) {
				out = append(out, b[i])
			}
		}
	}
	for i := 0; i < sp.eccPerBlock; i++ {
		for _, e := range eccs {
			out = append(out, e[i])
		}
	}
	return out
}

// ---- matriz ----

type matrix struct {
	n        int
	dark     [][]bool
	function [][]bool
}

func newMatrix(v int) *matrix {
	n := size(v)
	m := &matrix{n: n, dark: make([][]bool, n), function: make([][]bool, n)}
	for i := range m.dark {
		m.dark[i], m.function[i] = make([]bool, n), make([]bool, n)
	}
	return m
}

func (m *matrix) set(x, y int, dark bool) {
	if x >= 0 && y >= 0 && x < m.n && y < m.n {
		m.dark[y][x], m.function[y][x] = dark, true
	}
}

func (m *matrix) finder(cx, cy int) {
	for dy := -4; dy <= 4; dy++ {
		for dx := -4; dx <= 4; dx++ {
			d := max(abs(dx), abs(dy))
			m.set(cx+dx, cy+dy, d != 2 && d != 4)
		}
	}
}

func (m *matrix) alignmentPattern(cx, cy int) {
	for dy := -2; dy <= 2; dy++ {
		for dx := -2; dx <= 2; dx++ {
			m.set(cx+dx, cy+dy, max(abs(dx), abs(dy)) != 1)
		}
	}
}

func abs(a int) int {
	if a < 0 {
		return -a
	}
	return a
}

func bchFormat(data int) int {
	rem := data
	for i := 0; i < 10; i++ {
		rem = (rem << 1) ^ ((rem >> 9) * 0x537)
	}
	return (data<<10 | rem) ^ 0x5412
}

func bchVersion(v int) int {
	rem := v
	for i := 0; i < 12; i++ {
		rem = (rem << 1) ^ ((rem >> 11) * 0x1F25)
	}
	return v<<12 | rem
}

func (m *matrix) drawFunctionPatterns(v int) {
	n := m.n
	for i := 0; i < n; i++ { // sincronización
		m.set(6, i, i%2 == 0)
		m.set(i, 6, i%2 == 0)
	}
	m.finder(3, 3)
	m.finder(n-4, 3)
	m.finder(3, n-4)
	al := alignment[v]
	for i, cy := range al {
		for j, cx := range al {
			if (i == 0 && j == 0) || (i == 0 && j == len(al)-1) || (i == len(al)-1 && j == 0) {
				continue
			}
			m.alignmentPattern(cx, cy)
		}
	}
	m.drawFormat(0) // reserva el sitio; se vuelve a dibujar con la máscara elegida
	if v >= 7 {
		bits := bchVersion(v)
		for i := 0; i < 18; i++ {
			bit := (bits>>i)&1 == 1
			a, b := n-11+i%3, i/3
			m.set(a, b, bit)
			m.set(b, a, bit)
		}
	}
}

// drawFormat: nivel M (00) y máscara; también el módulo oscuro fijo.
func (m *matrix) drawFormat(mask int) {
	bits := bchFormat(0<<3 | mask)
	n := m.n
	get := func(i int) bool { return (bits>>i)&1 == 1 }
	for i := 0; i <= 5; i++ {
		m.set(8, i, get(i))
	}
	m.set(8, 7, get(6))
	m.set(8, 8, get(7))
	m.set(7, 8, get(8))
	for i := 9; i < 15; i++ {
		m.set(14-i, 8, get(i))
	}
	for i := 0; i < 8; i++ {
		m.set(n-1-i, 8, get(i))
	}
	for i := 8; i < 15; i++ {
		m.set(8, n-15+i, get(i))
	}
	m.set(8, n-8, true)
}

func (m *matrix) placeData(codewords []int) {
	var bits []bool
	for _, c := range codewords {
		for i := 7; i >= 0; i-- {
			bits = append(bits, (c>>i)&1 == 1)
		}
	}
	k := 0
	for right := m.n - 1; right >= 1; right -= 2 {
		if right == 6 {
			right = 5
		}
		for vert := 0; vert < m.n; vert++ {
			for j := 0; j < 2; j++ {
				x := right - j
				up := ((right + 1) & 2) == 0
				y := vert
				if up {
					y = m.n - 1 - vert
				}
				if !m.function[y][x] && k < len(bits) {
					m.dark[y][x] = bits[k]
					k++
				}
			}
		}
	}
}

func maskBit(mask, x, y int) bool {
	switch mask {
	case 0:
		return (x+y)%2 == 0
	case 1:
		return y%2 == 0
	case 2:
		return x%3 == 0
	case 3:
		return (x+y)%3 == 0
	case 4:
		return (x/3+y/2)%2 == 0
	case 5:
		return x*y%2+x*y%3 == 0
	case 6:
		return (x*y%2+x*y%3)%2 == 0
	}
	return ((x+y)%2+x*y%3)%2 == 0
}

func (m *matrix) applyMask(mask int) {
	for y := 0; y < m.n; y++ {
		for x := 0; x < m.n; x++ {
			if !m.function[y][x] && maskBit(mask, x, y) {
				m.dark[y][x] = !m.dark[y][x]
			}
		}
	}
}

func (m *matrix) penalty() int {
	n, score := m.n, 0
	for pass := 0; pass < 2; pass++ { // filas y columnas
		for a := 0; a < n; a++ {
			run, prev := 1, false
			var hist []bool
			for b := 0; b < n; b++ {
				c := m.dark[a][b]
				if pass == 1 {
					c = m.dark[b][a]
				}
				if b > 0 && c == prev {
					run++
				} else {
					if run >= 5 {
						score += 3 + run - 5
					}
					run = 1
				}
				prev = c
				hist = append(hist, c)
			}
			if run >= 5 {
				score += 3 + run - 5
			}
			pat := func(i int, p string) bool {
				if i+len(p) > len(hist) {
					return false
				}
				for k, ch := range p {
					if hist[i+k] != (ch == '1') {
						return false
					}
				}
				return true
			}
			for i := 0; i < len(hist); i++ {
				if pat(i, "10111010000") || pat(i, "00001011101") {
					score += 40
				}
			}
		}
	}
	for y := 0; y < n-1; y++ {
		for x := 0; x < n-1; x++ {
			c := m.dark[y][x]
			if c == m.dark[y][x+1] && c == m.dark[y+1][x] && c == m.dark[y+1][x+1] {
				score += 3
			}
		}
	}
	dark := 0
	for y := range m.dark {
		for _, d := range m.dark[y] {
			if d {
				dark++
			}
		}
	}
	k := abs(dark*20-n*n*10) / (n * n)
	return score + k*10
}

// Encode devuelve la matriz del QR (true = módulo oscuro), sin zona de silencio.
func Encode(text string) ([][]bool, error) {
	data := []byte(text)
	v, err := chooseVersion(len(data))
	if err != nil {
		return nil, err
	}
	codewords := interleave(dataCodewords(data, v), v)
	best, bestScore := -1, 0
	var bestM *matrix
	for mask := 0; mask < 8; mask++ {
		m := newMatrix(v)
		m.drawFunctionPatterns(v)
		m.placeData(codewords)
		m.applyMask(mask)
		m.drawFormat(mask)
		if s := m.penalty(); best < 0 || s < bestScore {
			best, bestScore, bestM = mask, s, m
		}
	}
	return bestM.dark, nil
}

// SVG dibuja el QR con zona de silencio, listo para incrustar en una página.
func SVG(m [][]bool, pixel int) string {
	const quiet = 4
	n := len(m) + 2*quiet
	var b strings.Builder
	fmt.Fprintf(&b, `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d" shape-rendering="crispEdges" role="img" aria-label="QR">`, n, n, n*pixel, n*pixel)
	fmt.Fprintf(&b, `<rect width="%d" height="%d" fill="#fff"/><path fill="#000" d="`, n, n)
	for y, row := range m {
		for x, d := range row {
			if d {
				fmt.Fprintf(&b, "M%d %dh1v1h-1z", x+quiet, y+quiet)
			}
		}
	}
	b.WriteString(`"/></svg>`)
	return b.String()
}

// PNG devuelve el QR como imagen (para pruebas y para guardar el código).
func PNG(m [][]bool, pixel int) []byte {
	const quiet = 4
	n := (len(m) + 2*quiet) * pixel
	img := image.NewGray(image.Rect(0, 0, n, n))
	for i := range img.Pix {
		img.Pix[i] = 255
	}
	for y, row := range m {
		for x, d := range row {
			if !d {
				continue
			}
			for dy := 0; dy < pixel; dy++ {
				for dx := 0; dx < pixel; dx++ {
					img.SetGray((x+quiet)*pixel+dx, (y+quiet)*pixel+dy, color.Gray{0})
				}
			}
		}
	}
	var buf bytes.Buffer
	_ = png.Encode(&buf, img)
	return buf.Bytes()
}
