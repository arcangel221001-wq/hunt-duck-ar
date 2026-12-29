//go:build !windows

package inject

// raiseThreadPriority no hace nada fuera de Windows: en Linux y macOS la
// latencia del hilo del motor ya es baja sin privilegios especiales.
func raiseThreadPriority() {}
