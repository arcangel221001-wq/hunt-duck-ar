//go:build windows

package instance

import (
	"crypto/sha256"
	"fmt"
)

// setTestNames usa nombres propios de cada prueba para no chocar con un
// Dopler de verdad.
func setTestNames(dir string) {
	sum := sha256.Sum256([]byte(dir))
	tag := fmt.Sprintf("%x", sum[:6])
	mutexName = `Local\Dopler-PC-prueba-` + tag
	quitName = mutexName + "-cerrar"
	showName = mutexName + "-mostrar"
}
