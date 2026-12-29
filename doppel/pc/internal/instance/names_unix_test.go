//go:build unix

package instance

// En Linux y macOS el lugar es un archivo de la carpeta: nada que cambiar.
func setTestNames(string) {}

// useOldNames hace que este proceso use el archivo de bloqueo de «Dopler».
func useOldNames() { lockName = oldLockName }
