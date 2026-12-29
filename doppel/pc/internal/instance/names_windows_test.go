//go:build windows

package instance

import (
	"crypto/sha256"
	"fmt"
)

// setTestNames usa nombres propios de cada prueba para no chocar con un
// Doppel de verdad.
func setTestNames(dir string) {
	sum := sha256.Sum256([]byte(dir))
	tag := fmt.Sprintf("%x", sum[:6])
	mutexName = `Local\Doppel-PC-prueba-` + tag
	quitName = mutexName + "-cerrar"
	showName = mutexName + "-mostrar"
	oldMutexName = `Local\Dopler-PC-prueba-` + tag
	oldQuitName = oldMutexName + "-cerrar"
	oldShowName = oldMutexName + "-mostrar"
}

// useOldNames hace que este proceso use los nombres de «Dopler».
func useOldNames() { mutexName, quitName, showName = oldMutexName, oldQuitName, oldShowName }
